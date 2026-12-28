package net.project.ranked.client;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.project.ranked.client.config.ClientConfig;
import net.project.ranked.client.config.ClientSettings;

/**
 * Lightweight append-only client log ({@code logs/duelranked.log}) for
 * authentication, HTTP/WebSocket and mod exceptions. Logging failures are
 * swallowed so they can never break the client.
 *
 * <p>When the user opts into telemetry, ERROR entries (and WARN entries with a
 * {@link Throwable}) are also reported asynchronously to
 * {@code POST /api/v1/telemetry/error}. Telemetry failures are swallowed and
 * can never re-enter the telemetry path.</p>
 */
public final class ClientLog {
	private static final DateTimeFormatter TIMESTAMP_FORMAT = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
	private static final Object WRITE_LOCK = new Object();
	private static final int MAX_FRAMES = 8;
	private static volatile Path logFile;

	private static final Gson GSON = new Gson();
	private static final Duration TELEMETRY_TIMEOUT = Duration.ofSeconds(3);
	private static final int MAX_TELEMETRY_MESSAGE = 1800;
	private static final int MAX_TELEMETRY_STACKTRACE = 7000;
	private static final long DEDUP_WINDOW_MS = 60_000L;
	private static final int MAX_SENDS_PER_WINDOW = 10;
	private static final long RATE_WINDOW_NANOS = Duration.ofSeconds(60).toNanos();
	private static final Pattern HOME_DIR_PATTERN = Pattern.compile(
			"(?i)(?:[a-z]:[\\\\/]+Users[\\\\/]+[^\\\\/\\s\"'<>]+|/(?:home|Users)/[^/\\s\"'<>]+)");
	private static final String HOME_DIR_REPLACEMENT = "~";
	private static final Object TELEMETRY_LOCK = new Object();
	private static final Map<String, Long> RECENT_REPORTS = new ConcurrentHashMap<>();
	private static final Deque<Long> SEND_TIMESTAMPS = new ArrayDeque<>();
	private static final HttpClient TELEMETRY_HTTP_CLIENT = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(TELEMETRY_TIMEOUT)
			.build();

	private ClientLog() {
	}

	public static void error(String category, String message) {
		write("ERROR", category, message, null);
	}

	public static void error(String category, String message, Throwable throwable) {
		write("ERROR", category, message, throwable);
	}

	public static void warn(String category, String message) {
		write("WARN", category, message, null);
	}

	public static void warn(String category, String message, Throwable throwable) {
		write("WARN", category, message, throwable);
	}

	public static void info(String category, String message) {
		write("INFO", category, message, null);
	}

	private static void write(String level, String category, String message, Throwable throwable) {
		// Local file logging always happens first and is independent of telemetry.
		writeLocal(level, category, message, throwable);
		if (shouldReport(level, throwable)) {
			try {
				maybeSendTelemetry(level, category, message, throwable);
			} catch (Throwable telemetryFailure) {
				// Telemetry must never affect logging or the client.
				logTelemetryInternally("Telemetry scheduling failed", telemetryFailure);
			}
		}
	}

	/**
	 * Local-only logger used by telemetry internals so that failures inside the
	 * telemetry path can never trigger another telemetry report.
	 */
	private static void logTelemetryInternally(String message, Throwable throwable) {
		writeLocal("WARN", "TELEMETRY", message, throwable);
	}

	private static void writeLocal(String level, String category, String message, Throwable throwable) {
		try {
			String line = formatLine(level, category, message, throwable);
			Path file = resolveLogFile();
			if (file == null) {
				return;
			}
			synchronized (WRITE_LOCK) {
				Path parent = file.getParent();
				if (parent != null) {
					Files.createDirectories(parent);
				}
				Files.writeString(file, line + System.lineSeparator(), StandardCharsets.UTF_8,
						StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
			}
		} catch (Throwable ignored) {
			// Logging must never crash or interrupt the client.
		}
	}

	private static boolean shouldReport(String level, Throwable throwable) {
		if ("ERROR".equals(level)) {
			return true;
		}
		return "WARN".equals(level) && throwable != null;
	}

	private static void maybeSendTelemetry(
			String level,
			String category,
			String message,
			Throwable throwable) {
		if (!isTelemetryEnabled()) {
			return;
		}

		String source = normalizeSource(category);
		String text = normalizeMessage(message);
		String stacktrace = formatStackTrace(throwable);
		long nowMs = System.currentTimeMillis();
		long nowNanos = System.nanoTime();
		String dedupKey = source + '\u0000' + text;
		if (!reserveTelemetrySlot(dedupKey, nowMs, nowNanos)) {
			return;
		}

		String apiBaseUrl = resolveApiBaseUrl();
		if (apiBaseUrl == null) {
			return;
		}
		String jwt = resolveJwt();
		String modVersion = resolveModVersion();
		String mcVersion = resolveMcVersion();
		String playerName = resolvePlayerName();

		JsonObject body = new JsonObject();
		body.addProperty("level", level);
		body.addProperty("source", source);
		body.addProperty("message", text);
		body.addProperty("stacktrace", stacktrace);
		body.addProperty("mod_version", modVersion);
		body.addProperty("mc_version", mcVersion);
		if (playerName != null && !playerName.isBlank()) {
			body.addProperty("player_name", playerName);
		}
		String payload = GSON.toJson(body);
		String endpoint = trimTrailingSlashes(apiBaseUrl) + "/api/v1/telemetry/error";

		Thread thread = new Thread(() -> sendTelemetry(endpoint, payload, jwt), "duelranked-telemetry");
		thread.setDaemon(true);
		thread.start();
	}

	private static boolean isTelemetryEnabled() {
		try {
			return ClientSettings.get().isTelemetryEnabled();
		} catch (Throwable ignored) {
			return false;
		}
	}

	private static boolean reserveTelemetrySlot(String dedupKey, long nowMs, long nowNanos) {
		synchronized (TELEMETRY_LOCK) {
			Long lastSentMs = RECENT_REPORTS.get(dedupKey);
			if (lastSentMs != null && nowMs - lastSentMs < DEDUP_WINDOW_MS) {
				return false;
			}
			if (RECENT_REPORTS.size() > 256) {
				Iterator<Map.Entry<String, Long>> iterator = RECENT_REPORTS.entrySet().iterator();
				while (iterator.hasNext()) {
					Map.Entry<String, Long> entry = iterator.next();
					if (nowMs - entry.getValue() >= DEDUP_WINDOW_MS) {
						iterator.remove();
					}
				}
			}
			while (!SEND_TIMESTAMPS.isEmpty()
					&& nowNanos - SEND_TIMESTAMPS.peekFirst() >= RATE_WINDOW_NANOS) {
				SEND_TIMESTAMPS.pollFirst();
			}
			if (SEND_TIMESTAMPS.size() >= MAX_SENDS_PER_WINDOW) {
				return false;
			}
			RECENT_REPORTS.put(dedupKey, nowMs);
			SEND_TIMESTAMPS.addLast(nowNanos);
			return true;
		}
	}

	private static void sendTelemetry(String endpoint, String payload, String jwt) {
		try {
			HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint))
					.timeout(TELEMETRY_TIMEOUT)
					.header("Accept", "application/json")
					.header("Content-Type", "application/json; charset=utf-8")
					.POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
			if (jwt != null && !jwt.isBlank()) {
				builder.header("Authorization", "Bearer " + jwt);
			}
			// Network errors, 429 and 5xx are intentionally swallowed silently.
			TELEMETRY_HTTP_CLIENT.send(builder.build(), HttpResponse.BodyHandlers.discarding());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		} catch (Throwable ignored) {
			// Never recurse into ClientLog.error from the telemetry path.
		}
	}

	private static String normalizeSource(String category) {
		String normalized = category == null || category.isBlank() ? "CLIENT" : category.trim();
		return truncate(normalized, 64);
	}

	private static String normalizeMessage(String message) {
		String text = message == null || message.isBlank() ? "(no message)" : message.trim();
		return truncate(sanitizePersonalPaths(text), MAX_TELEMETRY_MESSAGE);
	}

	/**
	 * Masks local OS home directories (for example {@code /home/user/...},
	 * {@code /Users/user/...} and {@code C:\\Users\\user\\...}) before any text
	 * leaves the client.
	 */
	private static String sanitizePersonalPaths(String value) {
		if (value == null || value.isEmpty()) {
			return "";
		}
		return HOME_DIR_PATTERN.matcher(value).replaceAll(HOME_DIR_REPLACEMENT);
	}

	private static String formatStackTrace(Throwable throwable) {
		if (throwable == null) {
			return "";
		}
		try {
			StringWriter writer = new StringWriter();
			throwable.printStackTrace(new PrintWriter(writer));
			return truncate(sanitizePersonalPaths(writer.toString()), MAX_TELEMETRY_STACKTRACE);
		} catch (Throwable ignored) {
			String fallback = throwable.getClass().getName();
			return truncate(sanitizePersonalPaths(fallback), MAX_TELEMETRY_STACKTRACE);
		}
	}

	private static String resolveApiBaseUrl() {
		try {
			var session = DuelRankedClient.getSession();
			if (session != null && session.getConfig() != null
					&& session.getConfig().apiBaseUrl() != null
					&& !session.getConfig().apiBaseUrl().isBlank()) {
				return session.getConfig().apiBaseUrl();
			}
		} catch (Throwable ignored) {
			// Fall back to config file below.
		}
		try {
			String baseUrl = ClientConfig.load().apiBaseUrl();
			return baseUrl == null || baseUrl.isBlank() ? null : baseUrl;
		} catch (Throwable ignored) {
			return null;
		}
	}

	private static String resolveJwt() {
		try {
			var session = DuelRankedClient.getSession();
			if (session == null) {
				return null;
			}
			String token = session.getJwt();
			return token == null || token.isBlank() ? null : token.trim();
		} catch (Throwable ignored) {
			return null;
		}
	}

	private static String resolveModVersion() {
		try {
			return FabricLoader.getInstance()
					.getModContainer(DuelRankedClient.MOD_ID)
					.map(container -> container.getMetadata().getVersion().getFriendlyString())
					.orElse("unknown");
		} catch (Throwable ignored) {
			return "unknown";
		}
	}

	private static String resolveMcVersion() {
		try {
			return FabricLoader.getInstance()
					.getModContainer("minecraft")
					.map(container -> container.getMetadata().getVersion().getFriendlyString())
					.orElse(null);
		} catch (Throwable ignored) {
			return null;
		}
	}

	/**
	 * Only attaches the player name when the user is authenticated and actually
	 * in a game world; otherwise telemetry stays anonymous.
	 */
	private static String resolvePlayerName() {
		try {
			var session = DuelRankedClient.getSession();
			if (session == null || !session.isAuthenticated()) {
				return null;
			}
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft == null || (minecraft.player == null && minecraft.level == null)) {
				return null;
			}
			User user = minecraft.getUser();
			return user == null ? null : user.getName();
		} catch (Throwable ignored) {
			return null;
		}
	}

	private static String truncate(String value, int maxLength) {
		if (value == null) {
			return "";
		}
		if (value.length() <= maxLength) {
			return value;
		}
		int end = maxLength;
		if (end > 0 && Character.isHighSurrogate(value.charAt(end - 1))) {
			end--;
		}
		return value.substring(0, end);
	}

	private static String trimTrailingSlashes(String value) {
		String result = value;
		while (result.endsWith("/") && result.length() > 1) {
			result = result.substring(0, result.length() - 1);
		}
		return result;
	}

	private static Path resolveLogFile() {
		Path cached = logFile;
		if (cached != null) {
			return cached;
		}
		Path gameDir;
		try {
			gameDir = FabricLoader.getInstance().getGameDir();
		} catch (Throwable ignored) {
			return null;
		}
		if (gameDir == null) {
			return null;
		}
		cached = gameDir.resolve("logs").resolve("duelranked.log");
		logFile = cached;
		return cached;
	}

	private static String formatLine(String level, String category, String message, Throwable throwable) {
		String timestamp = OffsetDateTime.now().format(TIMESTAMP_FORMAT);
		String normalizedCategory = category == null || category.isBlank() ? "CLIENT" : category.trim();
		String text = message == null || message.isBlank() ? "(no message)" : message.trim();
		StringBuilder builder = new StringBuilder();
		builder.append(timestamp)
				.append(" [").append(level).append("] [").append(normalizedCategory).append("] ")
				.append(text);
		if (throwable != null) {
			builder.append(" | ").append(throwable.getClass().getName());
			if (throwable.getMessage() != null && !throwable.getMessage().isBlank()) {
				builder.append(": ").append(throwable.getMessage());
			}
			StackTraceElement[] frames = throwable.getStackTrace();
			if (frames != null) {
				int count = Math.min(MAX_FRAMES, frames.length);
				for (int i = 0; i < count; i++) {
					builder.append(" <- ").append(frames[i]);
				}
			}
			Throwable cause = throwable.getCause();
			if (cause != null && cause != throwable) {
				builder.append(" | cause=").append(cause.getClass().getName());
				if (cause.getMessage() != null && !cause.getMessage().isBlank()) {
					builder.append(": ").append(cause.getMessage());
				}
			}
		}
		return builder.toString().replace('\r', ' ').replace('\n', ' ');
	}
}
