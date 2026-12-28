package net.project.ranked.client.config;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client configuration loaded from {@code config/duelranked.json} with
 * system-property overrides and local-development defaults.
 */
public record ClientConfig(String apiBaseUrl, String wsUrl, String authMode, String serverId) {
	private static final Logger LOGGER = LoggerFactory.getLogger("duel-ranked-config");

	private static final String FALLBACK_API_BASE_URL = "http://127.0.0.1:8080";
	private static final String FALLBACK_WS_URL = "ws://127.0.0.1:8080/ws";

	public static final String DEFAULT_API_BASE_URL;
	public static final String DEFAULT_WS_URL;
	public static final String DEFAULT_AUTH_MODE = "mojang";

	static {
		Properties buildProperties = new Properties();
		try (InputStream in = ClientConfig.class.getResourceAsStream("/duelranked-build.properties")) {
			if (in != null) {
				buildProperties.load(in);
			}
		} catch (IOException e) {
			LOGGER.warn("Could not read build properties: {}", e.getMessage());
		}

		String apiBaseUrl = buildProperties.getProperty("api_base_url", "").trim();
		String wsUrl = buildProperties.getProperty("ws_url", "").trim();
		DEFAULT_API_BASE_URL = apiBaseUrl.isEmpty() ? FALLBACK_API_BASE_URL : apiBaseUrl;
		DEFAULT_WS_URL = wsUrl.isEmpty() ? FALLBACK_WS_URL : wsUrl;
	}

	public static ClientConfig load() {
		JsonObject fileConfig = loadConfigFile();

		String apiBaseUrl = firstNonBlank(
				System.getProperty("duelranked.api.base_url"),
				System.getProperty("duelranked.apiBaseUrl"),
				System.getProperty("duelranked.apiUrl"),
				stringValue(fileConfig, "api_base_url"),
				stringValue(fileConfig, "apiBaseUrl"),
				stringValue(fileConfig, "api_url"),
				DEFAULT_API_BASE_URL);

		String wsUrl = firstNonBlank(
				System.getProperty("duelranked.ws.url"),
				System.getProperty("duelranked.wsUrl"),
				stringValue(fileConfig, "ws_url"),
				stringValue(fileConfig, "wsUrl"),
				deriveWsUrl(apiBaseUrl),
				DEFAULT_WS_URL);

		String authMode = firstNonBlank(
				System.getProperty("duelranked.authMode"),
				System.getProperty("duelranked.auth_mode"),
				System.getProperty("duelranked.auth.mode"),
				System.getProperty("AUTH_MODE"),
				System.getenv("AUTH_MODE"),
				stringValue(fileConfig, "auth_mode"),
				stringValue(fileConfig, "authMode"),
				DEFAULT_AUTH_MODE).toLowerCase();

		String serverId = firstNonBlank(
				System.getProperty("duelranked.serverId"),
				System.getProperty("duelranked.server_id"),
				System.getProperty("duelranked.server.id"),
				System.getProperty("SERVER_ID"),
				System.getenv("SERVER_ID"),
				stringValue(fileConfig, "server_id"),
				stringValue(fileConfig, "serverId"),
				"");

		return new ClientConfig(stripTrailingSlashes(apiBaseUrl), wsUrl, authMode, serverId);
	}

	private static JsonObject loadConfigFile() {
		Path path = FabricLoader.getInstance().getConfigDir().resolve("duelranked.json");

		if (!Files.exists(path)) {
			try {
				Files.createDirectories(path.getParent());
				String defaults = """
						{
						  "api_base_url": "%s",
						  "ws_url": "%s",
						  "auth_mode": "%s",
						  "server_id": ""
						}
						""".formatted(DEFAULT_API_BASE_URL, DEFAULT_WS_URL, DEFAULT_AUTH_MODE);
				Files.writeString(path, defaults, StandardCharsets.UTF_8);
			} catch (IOException e) {
				LOGGER.warn("Could not create default config at {}: {}", path, e.getMessage());
			}
			return new JsonObject();
		}

		try {
			String json = Files.readString(path, StandardCharsets.UTF_8);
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

	private static String stringValue(JsonObject object, String key) {
		if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
			return "";
		}
		JsonElement value = object.get(key);
		if (!value.isJsonPrimitive()) {
			return "";
		}
		return value.getAsString();
	}

	private static String deriveWsUrl(String apiBaseUrl) {
		String base = stripTrailingSlashes(apiBaseUrl);
		if (base.startsWith("https://")) {
			return "wss://" + base.substring("https://".length()) + "/ws";
		}
		if (base.startsWith("http://")) {
			return "ws://" + base.substring("http://".length()) + "/ws";
		}
		if (base.startsWith("ws://") || base.startsWith("wss://")) {
			return base.endsWith("/ws") ? base : base + "/ws";
		}
		return DEFAULT_WS_URL;
	}

	private static String stripTrailingSlashes(String value) {
		String result = value;
		while (result.endsWith("/") && result.length() > 1) {
			result = result.substring(0, result.length() - 1);
		}
		return result;
	}

	private static String firstNonBlank(String... values) {
		for (String value : values) {
			if (value != null && !value.isBlank()) {
				return value.trim();
			}
		}
		return "";
	}
}
