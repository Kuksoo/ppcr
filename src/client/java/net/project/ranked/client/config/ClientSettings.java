package net.project.ranked.client.config;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Locally persisted client preferences stored alongside the connection
 * config in {@code config/duelranked.json}. Unknown or broken files fall back
 * to safe defaults; every setter writes the file immediately while keeping
 * unrelated keys intact.
 */
public final class ClientSettings {
	private static final Logger LOGGER = LoggerFactory.getLogger("duel-ranked-settings");
	private static final Object IO_LOCK = new Object();

	public enum ToastsMode {
		ALL,
		NOT_IN_MATCH,
		OFF;

		public ToastsMode next() {
			ToastsMode[] values = values();
			return values[(ordinal() + 1) % values.length];
		}
	}

	public enum InvitePolicy {
		ALL,
		FRIENDS,
		NONE;

		public InvitePolicy next() {
			InvitePolicy[] values = values();
			return values[(ordinal() + 1) % values.length];
		}
	}

	private static final String KEY_TELEMETRY_SNAKE = "telemetry_enabled";
	private static final String KEY_TELEMETRY_CAMEL = "telemetryEnabled";
	private static final String KEY_TOASTS_SNAKE = "toasts_mode";
	private static final String KEY_TOASTS_CAMEL = "toastsMode";
	private static final String KEY_INVITE_SNAKE = "invite_policy";
	private static final String KEY_INVITE_CAMEL = "invitePolicy";
	private static final String KEY_SOUND_SNAKE = "sound_enabled";
	private static final String KEY_SOUND_CAMEL = "soundEnabled";
	private static final String KEY_PING_SNAKE = "show_node_ping";
	private static final String KEY_PING_CAMEL = "showNodePing";

	private static volatile ClientSettings instance;

	private volatile boolean telemetryEnabled = false;
	private volatile ToastsMode toastsMode = ToastsMode.ALL;
	private volatile InvitePolicy invitePolicy = InvitePolicy.ALL;
	private volatile boolean soundEnabled = true;
	private volatile boolean showNodePing = true;

	private ClientSettings() {
	}

	public static ClientSettings load() {
		synchronized (IO_LOCK) {
			ClientSettings loaded = new ClientSettings();
			JsonObject root = readConfigObject();
			loaded.telemetryEnabled = booleanValue(root, false,
					KEY_TELEMETRY_SNAKE, KEY_TELEMETRY_CAMEL);
			loaded.toastsMode = enumValue(root, ToastsMode.class, ToastsMode.ALL,
					KEY_TOASTS_SNAKE, KEY_TOASTS_CAMEL);
			loaded.invitePolicy = enumValue(root, InvitePolicy.class, InvitePolicy.ALL,
					KEY_INVITE_SNAKE, KEY_INVITE_CAMEL);
			loaded.soundEnabled = booleanValue(root, true,
					KEY_SOUND_SNAKE, KEY_SOUND_CAMEL);
			loaded.showNodePing = booleanValue(root, true,
					KEY_PING_SNAKE, KEY_PING_CAMEL);
			instance = loaded;
			loaded.saveLocked();
			return loaded;
		}
	}

	public static ClientSettings get() {
		ClientSettings current = instance;
		if (current == null) {
			return load();
		}
		return current;
	}

	public boolean isTelemetryEnabled() {
		return telemetryEnabled;
	}

	public ToastsMode getToastsMode() {
		return toastsMode;
	}

	public InvitePolicy getInvitePolicy() {
		return invitePolicy;
	}

	public boolean isSoundEnabled() {
		return soundEnabled;
	}

	public boolean isShowNodePing() {
		return showNodePing;
	}

	public void setTelemetryEnabled(boolean value) {
		if (telemetryEnabled == value) {
			return;
		}
		telemetryEnabled = value;
		save();
	}

	public void setToastsMode(ToastsMode value) {
		ToastsMode next = value == null ? ToastsMode.ALL : value;
		if (toastsMode == next) {
			return;
		}
		toastsMode = next;
		save();
	}

	public void setInvitePolicy(InvitePolicy value) {
		InvitePolicy next = value == null ? InvitePolicy.ALL : value;
		if (invitePolicy == next) {
			return;
		}
		invitePolicy = next;
		save();
	}

	public void setSoundEnabled(boolean value) {
		if (soundEnabled == value) {
			return;
		}
		soundEnabled = value;
		save();
	}

	public void setShowNodePing(boolean value) {
		if (showNodePing == value) {
			return;
		}
		showNodePing = value;
		save();
	}

	private void save() {
		synchronized (IO_LOCK) {
			saveLocked();
		}
	}

	private void saveLocked() {
		Path path = configPath();
		if (path == null) {
			return;
		}
		JsonObject root = readConfigObject();
		root.addProperty(KEY_TELEMETRY_SNAKE, telemetryEnabled);
		root.addProperty(KEY_TOASTS_SNAKE, toastsMode.name());
		root.addProperty(KEY_INVITE_SNAKE, invitePolicy.name());
		root.addProperty(KEY_SOUND_SNAKE, soundEnabled);
		root.addProperty(KEY_PING_SNAKE, showNodePing);
		String json = new GsonBuilder().setPrettyPrinting().create().toJson(root) + "\n";
		try {
			Path parent = path.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Path temp = path.resolveSibling(path.getFileName().toString() + ".tmp");
			Files.writeString(temp, json, StandardCharsets.UTF_8);
			try {
				Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING,
						StandardCopyOption.ATOMIC_MOVE);
			} catch (IOException atomicFailure) {
				Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not save client settings to {}: {}", path, e.getMessage());
		}
	}

	private static Path configPath() {
		try {
			return FabricLoader.getInstance().getConfigDir().resolve("duelranked.json");
		} catch (Throwable ignored) {
			return null;
		}
	}

	private static JsonObject readConfigObject() {
		Path path = configPath();
		if (path == null || !Files.exists(path)) {
			return new JsonObject();
		}
		try {
			String json = Files.readString(path, StandardCharsets.UTF_8);
			if (json == null || json.isBlank()) {
				return new JsonObject();
			}
			JsonElement root = JsonParser.parseString(json);
			if (root != null && root.isJsonObject()) {
				return root.getAsJsonObject();
			}
			LOGGER.warn("Config {} is not a JSON object; using defaults", path);
		} catch (IOException | RuntimeException e) {
			LOGGER.warn("Could not read config {}: {}", path, e.getMessage());
		}
		return new JsonObject();
	}

	private static boolean booleanValue(JsonObject object, boolean fallback, String... keys) {
		if (object == null) {
			return fallback;
		}
		for (String key : keys) {
			if (!object.has(key) || object.get(key).isJsonNull()) {
				continue;
			}
			JsonElement element = object.get(key);
			if (!element.isJsonPrimitive()) {
				continue;
			}
			JsonPrimitive primitive = element.getAsJsonPrimitive();
			if (primitive.isBoolean()) {
				return primitive.getAsBoolean();
			}
			if (primitive.isString()) {
				String raw = primitive.getAsString().trim();
				if ("true".equalsIgnoreCase(raw)) {
					return true;
				}
				if ("false".equalsIgnoreCase(raw)) {
					return false;
				}
			}
		}
		return fallback;
	}

	private static <E extends Enum<E>> E enumValue(JsonObject object, Class<E> type, E fallback,
			String... keys) {
		if (object == null) {
			return fallback;
		}
		for (String key : keys) {
			if (!object.has(key) || object.get(key).isJsonNull()) {
				continue;
			}
			JsonElement element = object.get(key);
			if (!element.isJsonPrimitive()) {
				return fallback;
			}
			String raw = element.getAsString().trim();
			if (raw.isEmpty()) {
				return fallback;
			}
			try {
				return Enum.valueOf(type, raw.toUpperCase(Locale.ROOT));
			} catch (IllegalArgumentException ignored) {
				return fallback;
			}
		}
		return fallback;
	}
}
