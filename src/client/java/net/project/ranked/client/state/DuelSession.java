package net.project.ranked.client.state;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.project.ranked.client.ClientLog;
import net.project.ranked.client.DuelRankedClient;
import net.project.ranked.client.config.ClientConfig;
import net.project.ranked.client.config.ClientSettings;
import net.project.ranked.client.gui.SystemToastOverlay;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.model.WsModels;
import net.project.ranked.client.network.ApiClient;
import net.project.ranked.client.network.AuthPayload;
import net.project.ranked.client.network.DuelWebSocket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Central client-side session: state machine, public getters and
 * client-to-server actions. Authentication lives in
 * {@link DuelAuthManager}, WebSocket handling in
 * {@link DuelMatchmakingHandler}.
 */
public final class DuelSession {
	static final Logger LOGGER = LoggerFactory.getLogger(DuelRankedClient.MOD_ID);

	public enum State {
		IDLE,
		IN_QUEUE,
		MATCH_FOUND,
		CONNECTING,
		IN_MATCH,
		POST_MATCH
	}

	final ClientConfig config;
	final Gson gson = new Gson();
	final HttpClient httpClient;
	final ApiClient api;
	final DuelWebSocket ws;
	final DuelAuthManager auth;
	final DuelMatchmakingHandler matchmaking;
	final Object lock = new Object();

	volatile State state = State.IDLE;

	volatile String selectedKit = "sword";
	volatile boolean selectedRanked = true;
	volatile boolean rankedOpen = true;
	volatile String rankedSchedule = "";

	volatile boolean wsConnected;
	volatile WsModels.QueueStatus queueStatus;
	volatile String activeMatchId;
	volatile WsModels.MatchFound matchFound;
	volatile WsModels.MatchAcceptedState acceptedState;
	volatile WsModels.MatchReady matchReady;
	volatile WsModels.MatchCancelled lastCancelled;
	volatile WsModels.MatchFinished lastFinished;
	volatile WsModels.ErrorPayload lastWsError;
	volatile String statusMessage;
	volatile List<WsModels.IncomingDuelInvite> incomingDuelInvites = List.of();
	volatile WsModels.IncomingDuelInvite pendingAcceptedInvite;
	volatile WsModels.IncomingFriendRequest incomingFriendRequest;
	volatile String authToken;
	volatile long acceptDeadlineEpochMs;
	volatile long connectDeadlineEpochMs;
	volatile long queueEnteredAtMs;
	volatile boolean queueActionPending;
	volatile boolean acceptActionPending;
	volatile boolean declineActionPending;
	volatile long friendRemovedRevision;

	public DuelSession(ClientConfig config) {
		this.config = config;
		this.httpClient = HttpClient.newBuilder()
				.version(HttpClient.Version.HTTP_1_1)
				.connectTimeout(Duration.ofSeconds(5))
				.build();
		this.api = new ApiClient(httpClient, gson, config.apiBaseUrl());
		this.auth = new DuelAuthManager(this);
		this.matchmaking = new DuelMatchmakingHandler(this);
		this.ws = new DuelWebSocket(httpClient, gson, config.wsUrl(), new DuelWebSocket.Callbacks() {
			@Override
			public void onConnected() {
				matchmaking.handleWsConnected();
			}

			@Override
			public void onDisconnected(int statusCode, String reason) {
				matchmaking.handleWsDisconnected(statusCode, reason);
			}

			@Override
			public void onEvent(String type, JsonObject payload) {
				matchmaking.handleWsEvent(type, payload);
			}
		});
	}

	public ClientConfig getConfig() {
		return config;
	}

	// ------------------------------------------------------------------
	// Lifecycle hooks (wired from DuelRankedClient)
	// ------------------------------------------------------------------

	public void onClientTick(Minecraft client) {
		if (client == null) {
			return;
		}
		runOnClient(client, () -> {
			try {
				matchmaking.onClientTick(client);
				auth.kickAuthOnce();
			} catch (Throwable t) {
				ClientLog.error("CLIENT", "Client tick failed", t);
			}
		});
	}

	/**
	 * Called from {@code ClientPlayConnectionEvents.JOIN}. Immediately submits
	 * the one-time {@code auth_token} from {@code MATCH_READY} on
	 * {@code duelranked:auth}.
	 */
	public void onClientJoin(Minecraft client) {
		boolean ownMatchConnection;
		String token = null;
		synchronized (lock) {
			ownMatchConnection = state == State.CONNECTING || state == State.IN_MATCH;
			if (ownMatchConnection && authToken != null && !authToken.isBlank()) {
				state = State.IN_MATCH;
				token = authToken;
				authToken = null;
			}
		}

		if (!ownMatchConnection) {
			// Joined a singleplayer world or an unrelated server: abandon any
			// pending matchmaking so the server doesn't keep us queued/in a match.
			abandonPendingMatchmaking(true);
			return;
		}
		if (token == null || token.isBlank()) {
			return;
		}

		try {
			ClientPlayNetworking.send(new AuthPayload(token));
			LOGGER.info("Sent duel auth token to game server on duelranked:auth");
		} catch (RuntimeException e) {
			LOGGER.error("Could not send duel auth token: {}", e.getMessage());
			ClientLog.error("AUTH", "Could not send duel auth token to game server", e);
			synchronized (lock) {
				statusMessage = null;
			}
			showSystemToast("Не удалось отправить токен авторизации на сервер матча",
					SystemToastOverlay.Kind.ERROR);
		}
	}

	/**
	 * Called when the player returns to the main menu from the mod UI. Any
	 * pending queue entry or unaccepted match is cancelled so the server does
	 * not keep stale matchmaking state.
	 */
	public void onTitleScreen() {
		abandonPendingMatchmaking(false);
	}

	private void abandonPendingMatchmaking(boolean resetOtherStates) {
		DuelSession.State previous;
		String matchId = null;
		boolean changed = false;
		synchronized (lock) {
			previous = state;
			boolean inQueue = previous == State.IN_QUEUE;
			boolean matchFound = previous == State.MATCH_FOUND;
			if (!inQueue && !matchFound) {
				if (!resetOtherStates) {
					return;
				}
				resetPendingMatchmakingLocked();
				state = State.IDLE;
				return;
			}
			if (matchFound) {
				matchId = getMatchId();
			}
			resetPendingMatchmakingLocked();
			state = State.IDLE;
			changed = true;
		}
		if (!changed) {
			return;
		}
		if (previous == State.IN_QUEUE) {
			if (ws.sendEvent("QUEUE_LEAVE", new JsonObject())) {
				LOGGER.info("Automatically left queue after leaving the mod UI/world");
			}
		} else if (previous == State.MATCH_FOUND && matchId != null && !matchId.isBlank()) {
			JsonObject payload = new JsonObject();
			payload.addProperty("match_id", matchId);
			if (ws.sendEvent("MATCH_DECLINE", payload)) {
				LOGGER.info("Automatically declined match {} after leaving the mod UI/world", matchId);
			}
		}
	}

	private void resetPendingMatchmakingLocked() {
		activeMatchId = null;
		matchFound = null;
		acceptedState = null;
		matchReady = null;
		authToken = null;
		queueStatus = null;
		acceptDeadlineEpochMs = 0;
		connectDeadlineEpochMs = 0;
		queueEnteredAtMs = 0;
		acceptActionPending = false;
		declineActionPending = false;
		queueActionPending = false;
		statusMessage = null;
		lastCancelled = null;
		pendingAcceptedInvite = null;
	}

	public void onClientDisconnect(Minecraft client) {
		synchronized (lock) {
			if (state == State.IN_MATCH || state == State.POST_MATCH) {
				authToken = null;
			}
		}
	}

	// ------------------------------------------------------------------
	// Authentication + profile (delegated to DuelAuthManager)
	// ------------------------------------------------------------------

	public void ensureAuthenticatedAsync() {
		auth.ensureAuthenticatedAsync();
	}

	public void retryAuth() {
		auth.retryAuth();
	}

	public void refreshProfileAsync() {
		auth.refreshProfileAsync();
	}

	/** Forces an immediate WebSocket reconnect using the current JWT. */
	public void reconnectWebSocket() {
		String token = auth.getJwt();
		if (token != null && !token.isBlank()) {
			ws.reconnect();
		}
	}

	public CompletableFuture<RestModels.ProfileResponse> fetchPlayerProfileAsync(String playerUuid) {
		return auth.fetchPlayerProfileAsync(playerUuid);
	}

	public CompletableFuture<RestModels.LeaderboardResponse> fetchLeaderboardAsync(
			String kitId,
			int page,
			int limit) {
		return auth.fetchLeaderboardAsync(kitId, page, limit);
	}

	public CompletableFuture<RestModels.MatchHistoryResponse> fetchMatchHistoryAsync(
			String kitId,
			Integer limit) {
		return auth.fetchMatchHistoryAsync(kitId, limit);
	}

	public CompletableFuture<RestModels.MatchDetailsResponse> fetchMatchDetailsAsync(String matchId) {
		return auth.fetchMatchDetailsAsync(matchId);
	}

	public CompletableFuture<RestModels.LoadoutResponse> fetchLoadoutAsync(String kitId) {
		return auth.fetchLoadoutAsync(kitId);
	}

	public CompletableFuture<RestModels.LoadoutResponse> saveLoadoutAsync(
			String kitId,
			RestModels.LoadoutUpdate update) {
		return auth.saveLoadoutAsync(kitId, update);
	}

	public CompletableFuture<RestModels.LoadoutResponse> resetLoadoutAsync(String kitId) {
		return auth.resetLoadoutAsync(kitId);
	}

	public CompletableFuture<RestModels.PlayerSearchResponse> searchPlayers(String query) {
		return auth.searchPlayers(query);
	}

	public CompletableFuture<RestModels.FriendsResponse> getFriends() {
		return auth.getFriends();
	}

	/** Whether the UUID is present in the cached friends list. */
	public boolean isFriend(String playerUuid) {
		return auth.isFriend(playerUuid);
	}

	/** Whether the friends list has been fetched at least once this session. */
	public boolean isFriendsCacheLoaded() {
		return auth.isFriendsLoaded();
	}

	public CompletableFuture<RestModels.OkResponse> addFriend(String uuid) {
		return auth.addFriend(uuid);
	}

	public CompletableFuture<RestModels.OkResponse> removeFriend(String uuid) {
		return auth.removeFriend(uuid);
	}

	public CompletableFuture<RestModels.FriendRequestsResponse> getFriendRequests() {
		return auth.getFriendRequests();
	}

	public CompletableFuture<RestModels.OkResponse> acceptFriendRequest(String uuid) {
		return auth.acceptFriendRequest(uuid);
	}

	public CompletableFuture<RestModels.OkResponse> declineFriendRequest(String uuid) {
		return auth.declineFriendRequest(uuid);
	}

	public CompletableFuture<RestModels.BlocksResponse> getBlocks() {
		return auth.getBlocks();
	}

	/** Applies a server-side friend removal (e.g. caused by blocking a player). */
	public void applyFriendRemoved(String playerUuid) {
		auth.removeFriendFromCache(playerUuid);
		clearIncomingFriendRequest(playerUuid);
		friendRemovedRevision++;
	}

	public long getFriendRemovedRevision() {
		return friendRemovedRevision;
	}

	/** Fetches active game nodes from the public {@code GET /api/v1/nodes} endpoint. */
	public CompletableFuture<RestModels.NodesResponse> fetchNodesAsync() {
		return api.fetchNodes();
	}

	public CompletableFuture<RestModels.OkResponse> blockPlayer(String uuid) {
		return auth.blockPlayer(uuid);
	}

	public CompletableFuture<RestModels.OkResponse> unblockPlayer(String uuid) {
		return auth.unblockPlayer(uuid);
	}

	// ------------------------------------------------------------------
	// Client -> Server actions
	// ------------------------------------------------------------------

	public boolean enterQueue() {
		if (!checkBetaAccess()) {
			return false;
		}
		String kit;
		boolean ranked;
		synchronized (lock) {
			if (state != State.IDLE || queueActionPending) {
				return false;
			}
			if (selectedRanked && !rankedOpen) {
				statusMessage = null;
				String schedule = rankedSchedule;
				showSystemToast(schedule == null || schedule.isBlank()
						? "Ранкед временно закрыт"
						: "Ранкед: " + schedule,
						SystemToastOverlay.Kind.WARNING);
				return false;
			}
			if (!auth.isAuthenticated() || !wsConnected) {
				statusMessage = null;
				showSystemToast("Нет соединения с сервером матчмейкинга",
						SystemToastOverlay.Kind.ERROR);
				return false;
			}
			queueActionPending = true;
			statusMessage = null;
			lastCancelled = null;
			lastWsError = null;
			kit = selectedKit;
			ranked = selectedRanked;
		}
		JsonObject payload = new JsonObject();
		payload.addProperty("kit_id", kit);
		payload.addProperty("is_ranked", ranked);
		boolean sent = ws.sendEvent("QUEUE_ENTER", payload);
		if (!sent) {
			synchronized (lock) {
				queueActionPending = false;
				statusMessage = null;
				showSystemToast("Нет соединения с сервером матчмейкинга",
						SystemToastOverlay.Kind.ERROR);
			}
		}
		return sent;
	}

	public boolean leaveQueue() {
		synchronized (lock) {
			if (state != State.IN_QUEUE || queueActionPending) {
				return false;
			}
			if (!wsConnected) {
				statusMessage = null;
				showSystemToast("Нет соединения с сервером матчмейкинга",
						SystemToastOverlay.Kind.ERROR);
				return false;
			}
			queueActionPending = true;
			statusMessage = null;
		}
		boolean sent = ws.sendEvent("QUEUE_LEAVE", new JsonObject());
		if (!sent) {
			synchronized (lock) {
				queueActionPending = false;
				statusMessage = null;
				showSystemToast("Нет соединения с сервером матчмейкинга",
						SystemToastOverlay.Kind.ERROR);
			}
		}
		return sent;
	}

	public boolean sendMatchAccept(String matchId) {
		if (matchId == null || matchId.isBlank()) {
			return false;
		}
		synchronized (lock) {
			if (state != State.MATCH_FOUND || acceptActionPending || hasSelfAcceptedLocked()) {
				return false;
			}
			if (!wsConnected) {
				statusMessage = null;
				showSystemToast("Нет соединения с сервером матчмейкинга",
						SystemToastOverlay.Kind.ERROR);
				return false;
			}
			acceptActionPending = true;
			statusMessage = null;
		}
		JsonObject payload = new JsonObject();
		payload.addProperty("match_id", matchId);
		boolean sent = ws.sendEvent("MATCH_ACCEPT", payload);
		if (!sent) {
			synchronized (lock) {
				acceptActionPending = false;
				statusMessage = null;
				showSystemToast("Нет соединения с сервером матчмейкинга",
						SystemToastOverlay.Kind.ERROR);
			}
		}
		return sent;
	}

	public boolean sendMatchDecline(String matchId) {
		if (matchId == null || matchId.isBlank()) {
			return false;
		}
		synchronized (lock) {
			if (state != State.MATCH_FOUND || declineActionPending || hasSelfAcceptedLocked()
					|| isAllAcceptedLocked()) {
				return false;
			}
			if (!wsConnected) {
				statusMessage = null;
				showSystemToast("Нет соединения с сервером матчмейкинга",
						SystemToastOverlay.Kind.ERROR);
				return false;
			}
			declineActionPending = true;
			statusMessage = null;
		}
		JsonObject payload = new JsonObject();
		payload.addProperty("match_id", matchId);
		boolean sent = ws.sendEvent("MATCH_DECLINE", payload);
		if (!sent) {
			synchronized (lock) {
				declineActionPending = false;
				statusMessage = null;
				showSystemToast("Нет соединения с сервером матчмейкинга",
						SystemToastOverlay.Kind.ERROR);
			}
		}
		return sent;
	}

	public void dismissPostMatch() {
		synchronized (lock) {
			if (state == State.POST_MATCH) {
				state = State.IDLE;
			}
			statusMessage = null;
			queueActionPending = false;
		}
		auth.refreshProfileAsync();
	}

	public boolean sendDuelInvite(String targetUuid, String kitId) {
		return sendDuelInvite(targetUuid, kitId, false);
	}

	public boolean sendDuelInvite(String targetUuid, String kitId, boolean showHp) {
		if (!checkBetaAccess()) {
			return false;
		}
		if (targetUuid == null || targetUuid.isBlank()) {
			showTransientNotice("Некорректный игрок", true);
			return false;
		}
		String normalizedKit = normalizeKit(kitId);
		synchronized (lock) {
			if (state == State.IN_MATCH) {
				statusMessage = null;
				showSystemToast("Нельзя вызвать на дуэль во время матча",
						SystemToastOverlay.Kind.ERROR);
				return false;
			}
			if (!wsConnected) {
				statusMessage = null;
				showSystemToast("Нет соединения с сервером матчмейкинга",
						SystemToastOverlay.Kind.ERROR);
				return false;
			}
		}
		WsModels.DuelInviteSend payload = new WsModels.DuelInviteSend();
		payload.targetUuid = targetUuid.trim();
		payload.kitId = normalizedKit;
		payload.showHp = showHp;
		boolean sent = ws.sendEvent("DUEL_INVITE_SEND", payload);
		if (!sent) {
			synchronized (lock) {
				statusMessage = null;
				showSystemToast("Нет соединения с сервером матчмейкинга",
						SystemToastOverlay.Kind.ERROR);
			}
		}
		return sent;
	}

	public boolean acceptDuelInvite(String inviteId) {
		if (inviteId == null || inviteId.isBlank()) {
			return false;
		}
		String normalizedId = inviteId.trim();
		boolean sent;
		synchronized (lock) {
			if (!wsConnected) {
				setInviteErrorLocked("Нет соединения с сервером матчмейкинга");
				return false;
			}
			// Accepting an invite during an active match must not switch servers
			// immediately; remember it and start the next match once this one ends.
			if (state == State.IN_MATCH) {
				WsModels.IncomingDuelInvite invite = findIncomingInviteLocked(normalizedId);
				long now = System.currentTimeMillis();
				if (invite == null) {
					setInviteErrorLocked("Вызов уже неактивен");
					return false;
				}
				if (invite.isExpired(now)) {
					removeIncomingInviteLocked(normalizedId);
					setInviteErrorLocked("Время вызова истекло");
					return false;
				}
				pendingAcceptedInvite = invite;
				removeIncomingInviteLocked(normalizedId);
				showSystemToast("Вызов принят! Матч начнётся после текущего боя.",
						SystemToastOverlay.Kind.SUCCESS);
				return true;
			}
			// Accepting an invite from the post-match screen starts a fresh match:
			// leave POST_MATCH and drop the old result so MATCH_READY can connect.
			WsModels.MatchFinished previousFinished = null;
			boolean wasPostMatch = state == State.POST_MATCH;
			if (wasPostMatch) {
				previousFinished = lastFinished;
				resetForFreshMatchLocked();
			}
			WsModels.DuelInviteAction payload = new WsModels.DuelInviteAction();
			payload.inviteId = normalizedId;
			sent = ws.sendEvent("DUEL_INVITE_ACCEPT", payload);
			if (sent) {
				removeIncomingInviteLocked(normalizedId);
			} else {
				if (wasPostMatch && state == State.IDLE) {
					state = State.POST_MATCH;
					lastFinished = previousFinished;
				}
				setInviteErrorLocked("Нет соединения с сервером матчмейкинга");
			}
		}
		return sent;
	}

	private void resetForFreshMatchLocked() {
		state = State.IDLE;
		lastFinished = null;
		activeMatchId = null;
		matchFound = null;
		acceptedState = null;
		matchReady = null;
		authToken = null;
		acceptDeadlineEpochMs = 0;
		connectDeadlineEpochMs = 0;
		acceptActionPending = false;
		declineActionPending = false;
		queueActionPending = false;
		statusMessage = null;
		lastCancelled = null;
		lastWsError = null;
	}

	/**
	 * Starts a previously deferred duel invite acceptance once the current match
	 * is over. Expired pending invites are dropped with a warning toast.
	 */
	void processPendingAcceptedInvite() {
		String inviteId = null;
		synchronized (lock) {
			WsModels.IncomingDuelInvite pending = pendingAcceptedInvite;
			if (pending == null) {
				return;
			}
			if (pending.isExpired(System.currentTimeMillis())) {
				pendingAcceptedInvite = null;
				statusMessage = null;
				showSystemToast("Время вызова истекло", SystemToastOverlay.Kind.WARNING);
				return;
			}
			if (state != State.IDLE && state != State.POST_MATCH) {
				return;
			}
			pendingAcceptedInvite = null;
			inviteId = pending.inviteId;
		}
		if (inviteId != null && !inviteId.isBlank()) {
			acceptDuelInvite(inviteId);
		}
	}

	public WsModels.IncomingDuelInvite getPendingAcceptedInvite() {
		return pendingAcceptedInvite;
	}

	private void setInviteErrorLocked(String message) {
		statusMessage = null;
		showSystemToast(message, SystemToastOverlay.Kind.ERROR);
	}

	public boolean declineDuelInvite(String inviteId) {
		if (inviteId == null || inviteId.isBlank()) {
			return false;
		}
		String normalizedId = inviteId.trim();
		boolean sent = false;
		synchronized (lock) {
			if (wsConnected) {
				WsModels.DuelInviteAction payload = new WsModels.DuelInviteAction();
				payload.inviteId = normalizedId;
				sent = ws.sendEvent("DUEL_INVITE_DECLINE", payload);
			}
			removeIncomingInviteLocked(normalizedId);
			if (pendingAcceptedInvite != null
					&& pendingAcceptedInvite.inviteId != null
					&& pendingAcceptedInvite.inviteId.equalsIgnoreCase(normalizedId)) {
				pendingAcceptedInvite = null;
			}
		}
		return sent;
	}

	public void showTransientNotice(String text, boolean error) {
		showSystemToast(text, error ? SystemToastOverlay.Kind.ERROR : SystemToastOverlay.Kind.SUCCESS);
	}

	public void showSystemToast(String text, SystemToastOverlay.Kind kind) {
		SystemToastOverlay.show(text, kind);
	}

	// ------------------------------------------------------------------
	// Getters used by screens
	// ------------------------------------------------------------------

	public State getState() {
		return state;
	}

	public String getJwt() {
		return auth.getJwt();
	}

	public RestModels.Player getPlayer() {
		return auth.getPlayer();
	}

	public RestModels.ProfileResponse getProfile() {
		return auth.getProfile();
	}

	public RestModels.Rating getRating(String kitId) {
		RestModels.ProfileResponse snapshot = auth.getProfile();
		if (snapshot == null || snapshot.ratings == null || kitId == null) {
			return null;
		}
		for (RestModels.Rating rating : snapshot.ratings) {
			if (rating != null && kitId.equals(rating.kitId)) {
				return rating;
			}
		}
		return null;
	}

	public boolean isAuthenticated() {
		return auth.isAuthenticated();
	}

	public boolean isAuthInProgress() {
		return auth.isAuthInProgress();
	}

	public boolean isAuthFailed() {
		return auth.isAuthFailed();
	}

	public String getAuthError() {
		return auth.getAuthError();
	}

	public boolean isBetaAccessRequired() {
		return auth.isBetaAccessRequired();
	}

	public boolean isBetaAccessBlocked() {
		return auth.isBetaAccessRequired() && !auth.isAuthenticated();
	}

	public boolean isBetaAccessDialogDismissed() {
		return auth.isBetaAccessDialogDismissed();
	}

	public void dismissBetaAccessDialog() {
		auth.dismissBetaAccessDialog();
	}

	public String getBetaDiscordUrl() {
		return auth.getBetaDiscordUrl();
	}

	/**
	 * Gate for matchmaking and duel-invite actions when the player is not
	 * authorized because they lack closed-alpha access.
	 *
	 * @return {@code true} when the action may proceed; otherwise shows a clear
	 *         system toast and returns {@code false}
	 */
	public boolean checkBetaAccess() {
		if (!isBetaAccessBlocked()) {
			return true;
		}
		showSystemToast("Доступ открыт только участникам закрытой альфы. Подайте заявку в Discord.",
				SystemToastOverlay.Kind.ERROR);
		return false;
	}

	public boolean isProfileLoading() {
		return auth.isProfileLoading();
	}

	public String getSelectedKit() {
		return selectedKit;
	}

	public void setSelectedKit(String kitId) {
		String normalized = normalizeKit(kitId);
		synchronized (lock) {
			if (state == State.IDLE) {
				selectedKit = normalized;
			}
		}
	}

	public boolean isSelectedRanked() {
		return selectedRanked;
	}

	public boolean isRankedOpen() {
		return rankedOpen;
	}

	public String getRankedSchedule() {
		String schedule = rankedSchedule;
		return schedule == null ? "" : schedule;
	}

	public void setSelectedRanked(boolean ranked) {
		synchronized (lock) {
			if (state == State.IDLE) {
				selectedRanked = ranked;
			}
		}
	}

	public boolean isWebSocketConnected() {
		return wsConnected;
	}

	/** True while the player is in an active match world on a Duel Ranked server. */
	public boolean isInActiveDuelMatch(Minecraft client) {
		return client != null && (client.level != null || client.player != null)
				&& state == State.IN_MATCH;
	}

	/** True when the player is connected to a Duel Ranked match server world. */
	public boolean isOnDuelRankedServer(Minecraft client) {
		if (client == null || (client.level == null && client.player == null)) {
			return false;
		}
		State current = state;
		return current == State.IN_MATCH || current == State.POST_MATCH;
	}

	/** True on a third-party server or singleplayer world (not menu, not Duel Ranked). */
	public boolean isOnForeignServer(Minecraft client) {
		return client != null && (client.level != null || client.player != null)
				&& !isOnDuelRankedServer(client);
	}

	/** Central gate for rendering/interacting with toast overlays. */
	public boolean shouldShowToastOverlay() {
		return shouldShowToastOverlay(Minecraft.getInstance());
	}

	public boolean shouldShowToastOverlay(Minecraft client) {
		ClientSettings settings = ClientSettings.get();
		if (settings.getToastsMode() == ClientSettings.ToastsMode.OFF) {
			return false;
		}
		if (client == null) {
			return true;
		}
		if (isOnForeignServer(client)) {
			return false;
		}
		return settings.getToastsMode() != ClientSettings.ToastsMode.NOT_IN_MATCH
				|| !isInActiveDuelMatch(client);
	}

	public WsModels.QueueStatus getQueueStatus() {
		return queueStatus;
	}

	public WsModels.MatchFound getMatchFound() {
		return matchFound;
	}

	public WsModels.MatchAcceptedState getAcceptedState() {
		return acceptedState;
	}

	public WsModels.MatchReady getMatchReady() {
		return matchReady;
	}

	public WsModels.MatchCancelled getLastCancelled() {
		return lastCancelled;
	}

	public WsModels.MatchFinished getLastFinished() {
		return lastFinished;
	}

	public WsModels.ErrorPayload getLastWsError() {
		return lastWsError;
	}

	public String getStatusMessage() {
		return statusMessage;
	}

	public WsModels.IncomingFriendRequest getIncomingFriendRequest() {
		return incomingFriendRequest;
	}

	public void clearIncomingFriendRequest(String senderUuid) {
		synchronized (lock) {
			if (incomingFriendRequest == null) {
				return;
			}
			if (senderUuid == null || senderUuid.isBlank()
					|| (incomingFriendRequest.senderUuid != null
							&& incomingFriendRequest.senderUuid.equalsIgnoreCase(senderUuid.trim()))) {
				incomingFriendRequest = null;
			}
		}
	}

	public WsModels.IncomingDuelInvite getIncomingDuelInvite() {
		List<WsModels.IncomingDuelInvite> invites = getIncomingDuelInvites();
		return invites.isEmpty() ? null : invites.get(0);
	}

	/** Returns all non-expired incoming duel invites in arrival order. */
	public List<WsModels.IncomingDuelInvite> getIncomingDuelInvites() {
		long now = System.currentTimeMillis();
		synchronized (lock) {
			List<WsModels.IncomingDuelInvite> snapshot = incomingDuelInvites;
			if (snapshot.isEmpty()) {
				return List.of();
			}
			List<WsModels.IncomingDuelInvite> active = new ArrayList<>(snapshot.size());
			boolean changed = false;
			for (WsModels.IncomingDuelInvite invite : snapshot) {
				if (invite == null) {
					changed = true;
					continue;
				}
				if (invite.isExpired(now)) {
					changed = true;
					continue;
				}
				active.add(invite);
			}
			if (changed) {
				incomingDuelInvites = List.copyOf(active);
				return incomingDuelInvites;
			}
			return snapshot;
		}
	}

	void addIncomingDuelInvite(WsModels.IncomingDuelInvite invite) {
		if (invite == null || invite.inviteId == null || invite.inviteId.isBlank()) {
			return;
		}
		long now = System.currentTimeMillis();
		synchronized (lock) {
			List<WsModels.IncomingDuelInvite> updated = new ArrayList<>();
			for (WsModels.IncomingDuelInvite existing : incomingDuelInvites) {
				if (existing == null || existing.isExpired(now)) {
					continue;
				}
				if (existing.inviteId != null
						&& existing.inviteId.equalsIgnoreCase(invite.inviteId.trim())) {
					continue;
				}
				updated.add(existing);
			}
			if (!invite.isExpired(now)) {
				updated.add(invite);
			}
			incomingDuelInvites = List.copyOf(updated);
		}
	}

	void expireIncomingDuelInvites(long now) {
		synchronized (lock) {
			List<WsModels.IncomingDuelInvite> snapshot = incomingDuelInvites;
			if (snapshot.isEmpty()) {
				return;
			}
			List<WsModels.IncomingDuelInvite> active = new ArrayList<>(snapshot.size());
			boolean changed = false;
			for (WsModels.IncomingDuelInvite invite : snapshot) {
				if (invite == null || invite.isExpired(now)) {
					changed = true;
					continue;
				}
				active.add(invite);
			}
			if (changed) {
				incomingDuelInvites = List.copyOf(active);
			}
		}
	}

	void clearIncomingDuelInvites() {
		synchronized (lock) {
			incomingDuelInvites = List.of();
		}
	}

	private WsModels.IncomingDuelInvite findIncomingInviteLocked(String inviteId) {
		if (inviteId == null || inviteId.isBlank()) {
			return null;
		}
		for (WsModels.IncomingDuelInvite invite : incomingDuelInvites) {
			if (invite != null && invite.inviteId != null
					&& invite.inviteId.equalsIgnoreCase(inviteId.trim())) {
				return invite;
			}
		}
		return null;
	}

	private void removeIncomingInviteLocked(String inviteId) {
		if (inviteId == null || inviteId.isBlank()) {
			return;
		}
		String normalized = inviteId.trim();
		List<WsModels.IncomingDuelInvite> snapshot = incomingDuelInvites;
		if (snapshot.isEmpty()) {
			return;
		}
		List<WsModels.IncomingDuelInvite> updated = new ArrayList<>(snapshot.size());
		for (WsModels.IncomingDuelInvite invite : snapshot) {
			if (invite == null) {
				continue;
			}
			if (invite.inviteId != null && invite.inviteId.equalsIgnoreCase(normalized)) {
				continue;
			}
			updated.add(invite);
		}
		incomingDuelInvites = List.copyOf(updated);
	}

	/** Clears any stale queue error or cancellation reason for a fresh match UI. */
	public void clearStatusMessage() {
		synchronized (lock) {
			statusMessage = null;
			lastCancelled = null;
			lastWsError = null;
		}
	}

	public boolean isQueueActionPending() {
		return queueActionPending;
	}

	public boolean isAcceptActionPending() {
		return acceptActionPending;
	}

	public boolean isDeclineActionPending() {
		return declineActionPending;
	}

	public long getAcceptDeadlineEpochMs() {
		return acceptDeadlineEpochMs;
	}

	public long getQueueEnteredAtMs() {
		return queueEnteredAtMs;
	}

	public String getActiveMatchId() {
		return activeMatchId;
	}

	/**
	 * Reconciles the locally tracked match with the server's {@code AUTH_OK}
	 * snapshot. An empty server id clears a stale local match (for example when
	 * the client missed MATCH_FINISHED/MATCH_CANCELLED while the WS was down);
	 * a non-empty id is kept in sync without discarding a live match.
	 *
	 * @return {@code true} if a stale local match was reset to {@link State#IDLE}
	 */
	boolean syncActiveMatchFromServer(String serverActiveMatchId) {
		String normalized = serverActiveMatchId == null ? "" : serverActiveMatchId.trim();
		synchronized (lock) {
			if (!normalized.isEmpty()) {
				activeMatchId = normalized;
				return false;
			}
			boolean locallyInMatch = state == State.IN_MATCH
					|| state == State.CONNECTING
					|| state == State.MATCH_FOUND
					|| (activeMatchId != null && !activeMatchId.isBlank());
			if (!locallyInMatch) {
				activeMatchId = null;
				return false;
			}
			activeMatchId = null;
			matchFound = null;
			acceptedState = null;
			matchReady = null;
			authToken = null;
			acceptDeadlineEpochMs = 0;
			connectDeadlineEpochMs = 0;
			acceptActionPending = false;
			declineActionPending = false;
			queueActionPending = false;
			queueStatus = null;
			statusMessage = null;
			state = State.IDLE;
			return true;
		}
	}

	public String getMatchId() {
		String active = activeMatchId;
		if (active != null && !active.isBlank()) {
			return active;
		}
		WsModels.MatchFound found = matchFound;
		if (found != null && found.matchId != null) {
			return found.matchId;
		}
		WsModels.MatchAcceptedState accepted = acceptedState;
		if (accepted != null && accepted.matchId != null) {
			return accepted.matchId;
		}
		WsModels.MatchReady ready = matchReady;
		if (ready != null) {
			return ready.matchId;
		}
		return null;
	}

	public String getSelfUuid() {
		RestModels.Player currentPlayer = auth.getPlayer();
		if (currentPlayer != null && currentPlayer.uuid != null) {
			return currentPlayer.uuid;
		}
		RestModels.ProfileResponse snapshot = auth.getProfile();
		if (snapshot != null && snapshot.player != null && snapshot.player.uuid != null) {
			return snapshot.player.uuid;
		}
		return null;
	}

	public WsModels.Opponent getOpponent() {
		WsModels.MatchFound found = matchFound;
		if (found != null && found.opponent != null) {
			return found.opponent;
		}
		WsModels.MatchReady ready = matchReady;
		if (ready != null && ready.opponent != null) {
			return ready.opponent;
		}
		WsModels.MatchAcceptedState accepted = acceptedState;
		if (accepted != null) {
			String selfUuid = getSelfUuid();
			String opponentUuid = firstOpponentUuid(accepted.acceptedPlayerUuids, selfUuid);
			if (opponentUuid == null) {
				opponentUuid = firstOpponentUuid(accepted.pendingPlayerUuids, selfUuid);
			}
			if (opponentUuid != null) {
				WsModels.Opponent opponent = new WsModels.Opponent();
				opponent.uuid = opponentUuid;
				return opponent;
			}
		}
		return null;
	}

	private static String firstOpponentUuid(List<String> uuids, String selfUuid) {
		if (uuids == null) {
			return null;
		}
		for (String uuid : uuids) {
			if (uuid == null || uuid.isBlank()) {
				continue;
			}
			if (selfUuid != null && uuid.equalsIgnoreCase(selfUuid)) {
				continue;
			}
			return uuid;
		}
		return null;
	}

	public boolean hasSelfAccepted() {
		synchronized (lock) {
			return hasSelfAcceptedLocked();
		}
	}

	private boolean hasSelfAcceptedLocked() {
		WsModels.MatchAcceptedState accepted = acceptedState;
		String selfUuid = getSelfUuid();
		return accepted != null && accepted.acceptedPlayerUuids != null && selfUuid != null
				&& uuidListContains(accepted.acceptedPlayerUuids, selfUuid);
	}

	public boolean isOpponentAccepted() {
		WsModels.MatchAcceptedState accepted = acceptedState;
		WsModels.Opponent opponent = getOpponent();
		return accepted != null && accepted.acceptedPlayerUuids != null
				&& opponent != null && opponent.uuid != null
				&& uuidListContains(accepted.acceptedPlayerUuids, opponent.uuid);
	}

	public boolean isAllAccepted() {
		synchronized (lock) {
			return isAllAcceptedLocked();
		}
	}

	private boolean isAllAcceptedLocked() {
		WsModels.MatchAcceptedState accepted = acceptedState;
		return accepted != null && Boolean.TRUE.equals(accepted.allAccepted);
	}

	private static boolean uuidListContains(Iterable<String> uuids, String target) {
		for (String uuid : uuids) {
			if (uuid != null && uuid.equalsIgnoreCase(target)) {
				return true;
			}
		}
		return false;
	}

	static String normalizeKit(String kitId) {
		if (kitId == null) {
			return "sword";
		}
		String lower = kitId.trim().toLowerCase(Locale.ROOT);
		return switch (lower) {
			case "uhc" -> "uhc";
			case "axe" -> "axe";
			default -> "sword";
		};
	}

	static void runOnClient(Runnable task) {
		runOnClient(Minecraft.getInstance(), task);
	}

	static void runOnClient(Minecraft client, Runnable task) {
		if (client != null) {
			client.execute(task);
		}
	}
}
