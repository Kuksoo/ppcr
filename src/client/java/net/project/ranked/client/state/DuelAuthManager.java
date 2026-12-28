package net.project.ranked.client.state;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.minecraft.MinecraftSessionService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.project.ranked.client.ClientLog;
import net.project.ranked.client.DuelRankedClient;
import net.project.ranked.client.config.ClientConfig;
import net.project.ranked.client.gui.SystemToastOverlay;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.network.ApiClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client authentication, player profile and REST request helpers.
 */
final class DuelAuthManager {
	private static final Logger LOGGER = LoggerFactory.getLogger(DuelRankedClient.MOD_ID);
	private static final ExecutorService AUTH_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "duelranked-auth");
		thread.setDaemon(true);
		return thread;
	});
	static final String DEFAULT_BETA_DISCORD_URL = "https://discord.gg/9ezPMcgpXz";

	private final DuelSession session;
	private final ClientConfig config;
	private final ApiClient api;
	private final Object lock;

	private volatile String jwt;
	private volatile RestModels.Player player;
	private volatile RestModels.ProfileResponse profile;
	private volatile boolean authInProgress;
	private volatile boolean authFailed;
	private volatile String authError;
	private volatile boolean betaAccessRequired;
	private volatile String betaDiscordUrl = DEFAULT_BETA_DISCORD_URL;
	private volatile boolean betaAccessDialogDismissed;
	private volatile boolean profileLoading;
	private volatile boolean authKickStarted;
	private volatile Set<String> friendUuids = Set.of();
	private volatile boolean friendsLoaded;

	DuelAuthManager(DuelSession session) {
		this.session = session;
		this.config = session.config;
		this.api = session.api;
		this.lock = session.lock;
	}

	void kickAuthOnce() {
		synchronized (lock) {
			if (authKickStarted) {
				return;
			}
			authKickStarted = true;
		}
		ensureAuthenticatedAsync();
	}

	public void ensureAuthenticatedAsync() {
		synchronized (lock) {
			if (jwt != null || authInProgress || authFailed) {
				return;
			}
			authInProgress = true;
			authFailed = false;
			authError = null;
		}
		performAuth();
	}

	public void retryAuth() {
		synchronized (lock) {
			if (authInProgress) {
				return;
			}
			authFailed = false;
			authError = null;
			betaAccessRequired = false;
			betaAccessDialogDismissed = false;
			authInProgress = true;
		}
		performAuth();
	}

	boolean startReauth() {
		synchronized (lock) {
			if (authInProgress) {
				return false;
			}
			jwt = null;
			authFailed = false;
			authError = null;
			betaAccessRequired = false;
			betaAccessDialogDismissed = false;
			authInProgress = true;
			return true;
		}
	}

	void performAuth() {
		final String mode = config.authMode();
		final Minecraft minecraft = Minecraft.getInstance();
		final User user = minecraft == null ? null : minecraft.getUser();
		final String username = user == null ? null : user.getName();
		final UUID uuid = user == null ? null : user.getProfileId();
		if (username == null || username.isBlank()) {
			finishAuthFailure("Не удалось определить ник игрока Minecraft");
			return;
		}

		if ("mojang".equalsIgnoreCase(mode)) {
			final String accessToken = user.getAccessToken();
			if (accessToken == null || accessToken.isBlank() || "0".equals(accessToken)) {
				finishAuthFailure("Для входа требуется официальная лицензия Minecraft. Войдите через лаунчер.");
				return;
			}
			final String joinServerId = UUID.randomUUID().toString().replace("-", "");
			final MinecraftSessionService sessionService;
			try {
				sessionService = minecraft.services().sessionService();
			} catch (Exception e) {
				ClientLog.error("AUTH", "Mojang joinServer unavailable: " + e.getMessage());
				finishAuthFailure("Не удалось подтвердить сессию Mojang. Перезапустите игру/лаунчер.");
				return;
			}
			// Never block the Minecraft client/render thread on Mojang HTTP calls.
			CompletableFuture.runAsync(() -> {
				try {
					sessionService.joinServer(uuid, accessToken, joinServerId);
				} catch (AuthenticationException e) {
					throw new CompletionException(e);
				} catch (Exception e) {
					throw new CompletionException(e);
				}
			}, AUTH_EXECUTOR).whenComplete((ignored, error) -> {
				if (error != null) {
					Throwable cause = error instanceof CompletionException && error.getCause() != null
							? error.getCause()
							: error;
					ClientLog.error("AUTH", "Mojang joinServer failed: " + cause.getMessage());
					finishAuthFailure("Не удалось подтвердить сессию Mojang. Перезапустите игру/лаунчер.");
					return;
				}
				authenticateWithServer(username, uuid, joinServerId, mode);
			});
			return;
		}

		authenticateWithServer(username, uuid, config.serverId(), mode);
	}

	private void authenticateWithServer(
			String username,
			UUID uuid,
			String serverId,
			String mode) {
		LOGGER.info("Authenticating player {} (mode={})", username, mode);
		api.authenticate(username, uuid, serverId, mode).whenComplete((response, error) -> {
			if (error != null) {
				Throwable cause = ApiClient.unwrap(error);
				if (isBetaAccessRequired(cause)) {
					finishBetaAccessRequired(extractBetaDiscordUrl(cause));
					return;
				}
				finishAuthFailure(describeError("Ошибка авторизации", cause));
				return;
			}
			if (response == null || response.token == null || response.token.isBlank()) {
				finishAuthFailure("Сервер не вернул JWT");
				return;
			}
			synchronized (lock) {
				jwt = response.token;
				player = response.player;
				authInProgress = false;
				authFailed = false;
				authError = null;
				betaAccessRequired = false;
				betaAccessDialogDismissed = false;
				session.statusMessage = null;
			}
			String name = response.player != null && response.player.username != null
					? response.player.username
					: username;
			LOGGER.info("Authenticated as {} ({})", name, response.authMode);
			session.ws.connect(response.token);
			refreshProfileAsync();
			warmFriendsCache();
		});
	}

	private void finishAuthFailure(String message) {
		LOGGER.warn("{}", message);
		ClientLog.error("AUTH", message);
		synchronized (lock) {
			authInProgress = false;
			authFailed = true;
			authError = message;
			betaAccessRequired = false;
			betaAccessDialogDismissed = false;
			session.statusMessage = null;
		}
		SystemToastOverlay.show(message, SystemToastOverlay.Kind.ERROR);
	}

	private void finishBetaAccessRequired(String discordUrl) {
		String safeUrl = discordUrl == null || discordUrl.isBlank()
				? DEFAULT_BETA_DISCORD_URL
				: discordUrl.trim();
		LOGGER.warn("Authentication blocked: BETA_ACCESS_REQUIRED (discord_url={})", safeUrl);
		ClientLog.warn("AUTH", "Authentication blocked: BETA_ACCESS_REQUIRED");
		synchronized (lock) {
			authInProgress = false;
			authFailed = true;
			authError = "Доступ открыт только участникам закрытой альфы";
			betaAccessRequired = true;
			betaDiscordUrl = safeUrl;
			betaAccessDialogDismissed = false;
			session.statusMessage = null;
		}
	}

	private static boolean isBetaAccessRequired(Throwable cause) {
		return cause instanceof ApiClient.ApiException api
				&& api.httpStatus() == 403
				&& "BETA_ACCESS_REQUIRED".equalsIgnoreCase(api.code());
	}

	private static String extractBetaDiscordUrl(Throwable cause) {
		if (cause instanceof ApiClient.ApiException api) {
			String url = api.detailString("discord_url");
			if (url != null && !url.isBlank()) {
				return url.trim();
			}
		}
		return DEFAULT_BETA_DISCORD_URL;
	}

	public void refreshProfileAsync() {
		String token = jwt;
		if (token == null || token.isBlank()) {
			return;
		}
		synchronized (lock) {
			if (profileLoading) {
				return;
			}
			profileLoading = true;
		}
		api.fetchProfile(token).whenComplete((profileResponse, error) -> {
			synchronized (lock) {
				profileLoading = false;
				if (error == null && profileResponse != null) {
					profile = profileResponse;
					if (profileResponse.player != null
							&& (player == null || player.uuid == null)) {
						player = profileResponse.player;
					}
				}
			}
			if (error != null) {
				LOGGER.debug("Profile fetch failed: {}", ApiClient.unwrap(error).getMessage());
			}
		});
	}

	public CompletableFuture<RestModels.ProfileResponse> fetchPlayerProfileAsync(String playerUuid) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.getPlayerProfile(token, playerUuid);
	}

	public CompletableFuture<RestModels.LeaderboardResponse> fetchLeaderboardAsync(
			String kitId,
			int page,
			int limit) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.fetchLeaderboard(token, kitId, page, limit);
	}

	public CompletableFuture<RestModels.MatchHistoryResponse> fetchMatchHistoryAsync(
			String kitId,
			Integer limit) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.fetchMatchHistory(token, kitId, limit);
	}

	public CompletableFuture<RestModels.MatchDetailsResponse> fetchMatchDetailsAsync(String matchId) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.fetchMatchDetails(token, matchId);
	}

	public CompletableFuture<RestModels.LoadoutResponse> fetchLoadoutAsync(String kitId) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.fetchLoadout(token, DuelSession.normalizeKit(kitId));
	}

	public CompletableFuture<RestModels.LoadoutResponse> saveLoadoutAsync(
			String kitId,
			RestModels.LoadoutUpdate update) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.putLoadout(token, DuelSession.normalizeKit(kitId), update);
	}

	public CompletableFuture<RestModels.LoadoutResponse> resetLoadoutAsync(String kitId) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.deleteLoadout(token, DuelSession.normalizeKit(kitId));
	}

	public CompletableFuture<RestModels.PlayerSearchResponse> searchPlayers(String query) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.searchPlayers(token, query);
	}

	public CompletableFuture<RestModels.FriendsResponse> getFriends() {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.getFriends(token).thenApply(response -> {
			applyFriendsSnapshot(response);
			return response;
		});
	}

	public CompletableFuture<RestModels.OkResponse> addFriend(String uuid) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.addFriend(token, uuid);
	}

	public CompletableFuture<RestModels.OkResponse> removeFriend(String uuid) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.removeFriend(token, uuid).thenApply(response -> {
			removeFriendFromCache(uuid);
			return response;
		});
	}

	public CompletableFuture<RestModels.FriendRequestsResponse> getFriendRequests() {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.getFriendRequests(token);
	}

	public CompletableFuture<RestModels.OkResponse> acceptFriendRequest(String uuid) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.acceptFriendRequest(token, uuid).thenApply(response -> {
			addFriendToCache(uuid);
			return response;
		});
	}

	public CompletableFuture<RestModels.OkResponse> declineFriendRequest(String uuid) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.declineFriendRequest(token, uuid);
	}

	public CompletableFuture<RestModels.BlocksResponse> getBlocks() {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.getBlocks(token);
	}

	public CompletableFuture<RestModels.OkResponse> blockPlayer(String uuid) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.blockPlayer(token, uuid).thenApply(response -> {
			removeFriendFromCache(uuid);
			return response;
		});
	}

	public CompletableFuture<RestModels.OkResponse> unblockPlayer(String uuid) {
		String token = activeToken();
		if (token == null) {
			return unauthorized();
		}
		return api.unblockPlayer(token, uuid);
	}

	private String activeToken() {
		String token = jwt;
		return token == null || token.isBlank() ? null : token;
	}

	private static <T> CompletableFuture<T> unauthorized() {
		ClientLog.warn("AUTH", "REST request rejected: missing JWT");
		return CompletableFuture.failedFuture(
				new ApiClient.ApiException(401, "UNAUTHORIZED", "Требуется авторизация"));
	}

	private void warmFriendsCache() {
		if (activeToken() == null) {
			return;
		}
		getFriends().whenComplete((response, error) -> {
			if (error != null) {
				LOGGER.debug("Friends cache warmup failed: {}", ApiClient.unwrap(error).getMessage());
			}
		});
	}

	private void applyFriendsSnapshot(RestModels.FriendsResponse response) {
		if (response == null || response.friends == null) {
			return;
		}
		Set<String> uuids = new HashSet<>();
		for (RestModels.FriendEntry entry : response.friends) {
			if (entry != null && entry.uuid != null && !entry.uuid.isBlank()) {
				uuids.add(normalizeUuid(entry.uuid));
			}
		}
		friendUuids = Set.copyOf(uuids);
		friendsLoaded = true;
	}

	private void addFriendToCache(String uuid) {
		String normalized = normalizeUuid(uuid);
		if (normalized.isEmpty()) {
			return;
		}
		Set<String> updated = new HashSet<>(friendUuids);
		updated.add(normalized);
		friendUuids = Set.copyOf(updated);
	}

	void removeFriendFromCache(String uuid) {
		String normalized = normalizeUuid(uuid);
		if (normalized.isEmpty()) {
			return;
		}
		Set<String> updated = new HashSet<>(friendUuids);
		if (updated.remove(normalized)) {
			friendUuids = Set.copyOf(updated);
		}
	}

	private static String normalizeUuid(String uuid) {
		return uuid == null ? "" : uuid.trim().toLowerCase(Locale.ROOT);
	}

	boolean isFriend(String uuid) {
		String normalized = normalizeUuid(uuid);
		return !normalized.isEmpty() && friendUuids.contains(normalized);
	}

	boolean isFriendsLoaded() {
		return friendsLoaded;
	}

	String getJwt() {
		return jwt;
	}

	RestModels.Player getPlayer() {
		return player;
	}

	RestModels.ProfileResponse getProfile() {
		return profile;
	}

	boolean isAuthenticated() {
		String token = jwt;
		return token != null && !token.isBlank();
	}

	boolean isAuthInProgress() {
		return authInProgress;
	}

	boolean isAuthFailed() {
		return authFailed;
	}

	String getAuthError() {
		return authError;
	}

	boolean isBetaAccessRequired() {
		return betaAccessRequired;
	}

	boolean isBetaAccessDialogDismissed() {
		return betaAccessDialogDismissed;
	}

	void dismissBetaAccessDialog() {
		synchronized (lock) {
			betaAccessDialogDismissed = true;
		}
	}

	String getBetaDiscordUrl() {
		String url = betaDiscordUrl;
		return url == null || url.isBlank() ? DEFAULT_BETA_DISCORD_URL : url;
	}

	boolean isProfileLoading() {
		return profileLoading;
	}

	private static String describeError(String prefix, Throwable cause) {
		String detail = cause.getMessage();
		if (detail == null || detail.isBlank()) {
			detail = cause.getClass().getSimpleName();
		}
		return prefix + ": " + detail;
	}
}
