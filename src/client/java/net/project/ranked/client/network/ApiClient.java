package net.project.ranked.client.network;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import net.project.ranked.client.ClientLog;
import net.project.ranked.client.model.RestModels;

/**
 * Asynchronous REST client using only {@link java.net.http.HttpClient} and Gson.
 */
public final class ApiClient {
	private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

	private final HttpClient httpClient;
	private final Gson gson;
	private final Gson bodyGson = new GsonBuilder().serializeNulls().create();
	private final String apiBaseUrl;

	public ApiClient(HttpClient httpClient, Gson gson, String apiBaseUrl) {
		this.httpClient = httpClient;
		this.gson = gson;
		this.apiBaseUrl = apiBaseUrl;
	}

	public CompletableFuture<RestModels.AuthResponse> authenticate(
			String username,
			UUID uuid,
			String serverId,
			String authMode) {
		JsonObject body = new JsonObject();
		body.addProperty("username", username);
		if ("mojang".equalsIgnoreCase(authMode)) {
			body.addProperty("server_id", serverId == null ? "" : serverId);
		} else if (uuid != null) {
			body.addProperty("uuid", uuid.toString());
		}
		return requestJson("POST", "/api/v1/auth/minecraft", null, gson.toJson(body), RestModels.AuthResponse.class);
	}

	public CompletableFuture<RestModels.ProfileResponse> fetchProfile(String jwt) {
		return requestJson("GET", "/api/v1/profile/@me", jwt, null, RestModels.ProfileResponse.class);
	}

	public CompletableFuture<RestModels.ProfileResponse> getPlayerProfile(String jwt, String playerUuid) {
		return requestJson("GET", "/api/v1/profile/" + encodePathSegment(playerUuid), jwt, null,
				RestModels.ProfileResponse.class);
	}

	public CompletableFuture<RestModels.ProfileResponse> getPlayerProfile(String jwt, UUID playerUuid) {
		return getPlayerProfile(jwt, playerUuid == null ? "" : playerUuid.toString());
	}

	public CompletableFuture<RestModels.LeaderboardResponse> fetchLeaderboard(
			String jwt,
			String kitId,
			int page,
			int limit) {
		String path = "/api/v1/leaderboards/" + encodePathSegment(kitId)
				+ "?page=" + page + "&limit=" + limit;
		return requestJson("GET", path, jwt, null, RestModels.LeaderboardResponse.class);
	}

	public CompletableFuture<RestModels.LeaderboardResponse> fetchLeaderboard(String jwt, String kitId) {
		return fetchLeaderboard(jwt, kitId, 1, 50);
	}

	public CompletableFuture<RestModels.MatchHistoryResponse> fetchMatchHistory(
			String jwt,
			String kitId,
			Integer limit) {
		StringBuilder path = new StringBuilder("/api/v1/matches/history");
		char separator = '?';
		if (kitId != null && !kitId.isBlank()) {
			path.append(separator).append("kit_id=").append(encodePathSegment(kitId));
			separator = '&';
		}
		if (limit != null && limit > 0) {
			path.append(separator).append("limit=").append(limit);
		}
		return requestJson("GET", path.toString(), jwt, null, RestModels.MatchHistoryResponse.class);
	}

	public CompletableFuture<RestModels.MatchDetailsResponse> fetchMatchDetails(String jwt, String matchId) {
		return requestJson("GET", "/api/v1/matches/" + encodePathSegment(matchId), jwt, null,
				RestModels.MatchDetailsResponse.class);
	}

	public CompletableFuture<RestModels.LoadoutResponse> fetchLoadout(String jwt, String kitId) {
		return requestJson("GET", "/api/v1/loadouts/" + encodePathSegment(kitId), jwt, null,
				RestModels.LoadoutResponse.class);
	}

	public CompletableFuture<RestModels.LoadoutResponse> putLoadout(
			String jwt,
			String kitId,
			RestModels.LoadoutUpdate update) {
		JsonObject body = new JsonObject();
		if (update != null && update.armor != null) {
			JsonObject armor = new JsonObject();
			for (java.util.Map.Entry<String, RestModels.LoadoutSlot> entry : update.armor.entrySet()) {
				if (entry.getKey() == null) {
					continue;
				}
				armor.add(entry.getKey(), entry.getValue() == null
						? JsonNull.INSTANCE
						: gson.toJsonTree(entry.getValue()));
			}
			body.add("armor", armor);
		}
		body.add("hotbar", gson.toJsonTree(update == null ? null : update.hotbar));
		body.add("inventory", gson.toJsonTree(update == null ? null : update.inventory));
		body.add("offhand", update == null || update.offhand == null
				? JsonNull.INSTANCE
				: gson.toJsonTree(update.offhand));
		return requestJson("PUT", "/api/v1/loadouts/" + encodePathSegment(kitId), jwt,
				bodyGson.toJson(body), RestModels.LoadoutResponse.class);
	}

	public CompletableFuture<RestModels.LoadoutResponse> deleteLoadout(String jwt, String kitId) {
		return requestJson("DELETE", "/api/v1/loadouts/" + encodePathSegment(kitId), jwt, null,
				RestModels.LoadoutResponse.class);
	}

	public CompletableFuture<RestModels.PlayerSearchResponse> searchPlayers(String jwt, String query) {
		String path = "/api/v1/players/search?q=" + encodePathSegment(query == null ? "" : query.trim());
		return requestJson("GET", path, jwt, null, RestModels.PlayerSearchResponse.class);
	}

	public CompletableFuture<RestModels.FriendsResponse> getFriends(String jwt) {
		return requestJson("GET", "/api/v1/friends", jwt, null, RestModels.FriendsResponse.class);
	}

	public CompletableFuture<RestModels.OkResponse> addFriend(String jwt, String uuid) {
		return requestJson("POST", "/api/v1/friends/" + encodePathSegment(uuid), jwt, "{}",
				RestModels.OkResponse.class);
	}

	public CompletableFuture<RestModels.OkResponse> removeFriend(String jwt, String uuid) {
		return requestJson("DELETE", "/api/v1/friends/" + encodePathSegment(uuid), jwt, null,
				RestModels.OkResponse.class);
	}

	public CompletableFuture<RestModels.FriendRequestsResponse> getFriendRequests(String jwt) {
		return requestJson("GET", "/api/v1/friends/requests", jwt, null,
				RestModels.FriendRequestsResponse.class);
	}

	public CompletableFuture<RestModels.OkResponse> acceptFriendRequest(String jwt, String uuid) {
		return requestJson("POST", "/api/v1/friends/requests/" + encodePathSegment(uuid) + "/accept",
				jwt, "{}", RestModels.OkResponse.class);
	}

	public CompletableFuture<RestModels.OkResponse> declineFriendRequest(String jwt, String uuid) {
		return requestJson("POST", "/api/v1/friends/requests/" + encodePathSegment(uuid) + "/decline",
				jwt, "{}", RestModels.OkResponse.class);
	}

	public CompletableFuture<RestModels.BlocksResponse> getBlocks(String jwt) {
		return requestJson("GET", "/api/v1/blocks", jwt, null, RestModels.BlocksResponse.class);
	}

	public CompletableFuture<RestModels.OkResponse> blockPlayer(String jwt, String uuid) {
		return requestJson("POST", "/api/v1/blocks/" + encodePathSegment(uuid), jwt, "{}",
				RestModels.OkResponse.class);
	}

	/** Public (unauthenticated) list of active game nodes for latency probing. */
	public CompletableFuture<RestModels.NodesResponse> fetchNodes() {
		return requestJson("GET", "/api/v1/nodes", null, null, RestModels.NodesResponse.class);
	}

	public CompletableFuture<RestModels.OkResponse> unblockPlayer(String jwt, String uuid) {
		return requestJson("DELETE", "/api/v1/blocks/" + encodePathSegment(uuid), jwt, null,
				RestModels.OkResponse.class);
	}

	private static String encodePathSegment(String value) {
		if (value == null) {
			return "";
		}
		return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	private <T> CompletableFuture<T> requestJson(
			String method,
			String path,
			String bearerToken,
			String body,
			Class<T> responseType) {
		HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(apiBaseUrl + path))
				.timeout(REQUEST_TIMEOUT)
				.header("Accept", "application/json");
		if (bearerToken != null && !bearerToken.isBlank()) {
			builder.header("Authorization", "Bearer " + bearerToken);
		}
		if ("POST".equals(method)) {
			builder.header("Content-Type", "application/json; charset=utf-8")
					.POST(HttpRequest.BodyPublishers.ofString(body == null ? "{}" : body, StandardCharsets.UTF_8));
		} else if ("PUT".equals(method)) {
			builder.header("Content-Type", "application/json; charset=utf-8")
					.PUT(HttpRequest.BodyPublishers.ofString(body == null ? "{}" : body, StandardCharsets.UTF_8));
		} else if ("DELETE".equals(method)) {
			builder.DELETE();
		} else {
			builder.GET();
		}

		String requestLabel = method + " " + path;
		CompletableFuture<T> future = httpClient
				.sendAsync(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
				.thenApply(response -> parseResponse(response, responseType));
		return future.whenComplete((result, error) -> {
			if (error == null) {
				return;
			}
			Throwable cause = unwrap(error);
			String detail = cause.getMessage();
			if (detail == null || detail.isBlank()) {
				detail = cause.getClass().getSimpleName();
			}
			ClientLog.error("HTTP", requestLabel + " failed: " + detail,
					cause instanceof ApiException ? null : cause);
		});
	}

	private <T> T parseResponse(HttpResponse<String> response, Class<T> responseType) {
		String body = response.body();
		int status = response.statusCode();
		if (status >= 200 && status < 300) {
			if (body == null || body.isBlank()) {
				throw new ApiException(status, "EMPTY_RESPONSE", "Server returned an empty response");
			}
			try {
				T parsed = gson.fromJson(body, responseType);
				if (parsed == null) {
					throw new ApiException(status, "EMPTY_RESPONSE", "Server returned an empty JSON object");
				}
				return parsed;
			} catch (ApiException e) {
				throw e;
			} catch (RuntimeException e) {
				throw new ApiException(status, "INVALID_RESPONSE", "Could not parse server response: " + e.getMessage());
			}
		}

		String code = "HTTP_" + status;
		String message = "HTTP " + status;
		JsonObject details = null;
		if (body != null && !body.isBlank()) {
			try {
				JsonElement root = JsonParser.parseString(body);
				if (root.isJsonObject()) {
					JsonObject obj = root.getAsJsonObject();
					if (obj.has("error") && obj.get("error").isJsonObject()) {
						JsonObject error = obj.getAsJsonObject("error");
						if (error.has("code") && error.get("code").isJsonPrimitive()) {
							code = error.get("code").getAsString();
						}
						if (error.has("message") && error.get("message").isJsonPrimitive()) {
							message = error.get("message").getAsString();
						}
						if (error.has("details") && error.get("details").isJsonObject()) {
							details = error.getAsJsonObject("details");
						}
					}
				}
			} catch (RuntimeException ignored) {
				// Keep the generic HTTP error.
			}
		}
		throw new ApiException(status, code, message, details);
	}

	public static Throwable unwrap(Throwable throwable) {
		Throwable current = throwable;
		while (current instanceof CompletionException && current.getCause() != null) {
			current = current.getCause();
		}
		return current;
	}

	public static final class ApiException extends RuntimeException {
		private final int httpStatus;
		private final String code;
		private final JsonObject details;

		public ApiException(int httpStatus, String code, String message) {
			this(httpStatus, code, message, null);
		}

		public ApiException(int httpStatus, String code, String message, JsonObject details) {
			super(code + ": " + message);
			this.httpStatus = httpStatus;
			this.code = code;
			this.details = details;
		}

		public int httpStatus() {
			return httpStatus;
		}

		public String code() {
			return code;
		}

		public JsonObject details() {
			return details;
		}

		/** Reads a string field from {@code error.details}, or {@code null} when absent. */
		public String detailString(String key) {
			if (details == null || key == null || !details.has(key)) {
				return null;
			}
			JsonElement value = details.get(key);
			if (value == null || !value.isJsonPrimitive()) {
				return null;
			}
			try {
				return value.getAsString();
			} catch (RuntimeException ignored) {
				return null;
			}
		}
	}
}
