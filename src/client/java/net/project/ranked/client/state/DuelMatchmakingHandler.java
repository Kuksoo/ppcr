package net.project.ranked.client.state;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.project.ranked.client.ClientLog;
import net.project.ranked.client.config.ClientSettings;
import net.project.ranked.client.gui.DuelQueueScreen;
import net.project.ranked.client.gui.MatchFoundScreen;
import net.project.ranked.client.gui.MatchResultScreen;
import net.project.ranked.client.gui.SystemToastOverlay;
import net.project.ranked.client.model.WsModels;
import net.project.ranked.client.util.TimeUtil;

/**
 * WebSocket event handling, matchmaking state transitions and screen handoff.
 */
final class DuelMatchmakingHandler {
	private static final long REAUTH_COOLDOWN_MS = 15_000L;
	private static final int MAX_CONSECUTIVE_REAUTH_ATTEMPTS = 2;

	private final DuelSession session;
	private long lastReauthAttemptMs;
	private int consecutiveReauthAttempts;
	private boolean reauthLimitNotified;

	DuelMatchmakingHandler(DuelSession session) {
		this.session = session;
	}

	void onClientTick(Minecraft client) {
		session.expireIncomingDuelInvites(System.currentTimeMillis());
		session.processPendingAcceptedInvite();
		handleConnectTimeout(client);
		showMatchResultIfPending(client);
	}

	private void handleConnectTimeout(Minecraft client) {
		if (session.state == DuelSession.State.CONNECTING && client.player == null
				&& session.connectDeadlineEpochMs > 0
				&& System.currentTimeMillis() > session.connectDeadlineEpochMs + 2000L) {
			synchronized (session.lock) {
				if (session.state == DuelSession.State.CONNECTING) {
					session.state = DuelSession.State.IDLE;
					session.activeMatchId = null;
					session.matchReady = null;
					session.authToken = null;
					session.connectDeadlineEpochMs = 0;
					session.statusMessage = null;
					session.showSystemToast("Не удалось подключиться к серверу матча",
							SystemToastOverlay.Kind.ERROR);
					DuelSession.LOGGER.warn("Connection to match server timed out");
				}
			}
		}
	}

	private void showMatchResultIfPending(Minecraft client) {
		WsModels.MatchFinished finished = session.lastFinished;
		if (session.state == DuelSession.State.POST_MATCH && finished != null
				&& client.player == null
				&& !(client.screen instanceof MatchResultScreen)) {
			client.setScreen(new MatchResultScreen(session, finished));
		}
	}

	void handleWsConnected() {
		synchronized (session.lock) {
			session.wsConnected = true;
			session.lastWsError = null;
		}
	}

	void handleWsDisconnected(int statusCode, String reason) {
		boolean reauthenticate = false;
		synchronized (session.lock) {
			session.wsConnected = false;
			if (statusCode == 4401) {
				long now = System.currentTimeMillis();
				boolean cooldownElapsed = lastReauthAttemptMs == 0
						|| now - lastReauthAttemptMs >= REAUTH_COOLDOWN_MS;
				if (consecutiveReauthAttempts >= MAX_CONSECUTIVE_REAUTH_ATTEMPTS) {
					if (!reauthLimitNotified) {
						reauthLimitNotified = true;
						session.statusMessage = null;
						session.showSystemToast(
								"Не удалось восстановить сессию. Перезайдите в игру.",
								SystemToastOverlay.Kind.ERROR);
					}
				} else if (!cooldownElapsed) {
					// Throttle 4401 storms: at most one automatic reauth per 15 seconds.
					ClientLog.warn("AUTH",
							"Skipping automatic reauth (4401 cooldown active)");
				} else if (session.auth.startReauth()) {
					lastReauthAttemptMs = now;
					consecutiveReauthAttempts++;
					session.statusMessage = null;
					session.showSystemToast("Сессия истекла, выполняется повторный вход...",
							SystemToastOverlay.Kind.WARNING);
					reauthenticate = true;
				}
			}
		}
		DuelSession.LOGGER.info("Matchmaking WebSocket disconnected (code={}, reason={})",
				statusCode, reason);
		ClientLog.error("WS", "Matchmaking WebSocket disconnected (code=" + statusCode
				+ ", reason=" + (reason == null ? "" : reason) + ")");
		if (reauthenticate) {
			ClientLog.error("AUTH", "WebSocket session expired (code=4401); reauthenticating");
			DuelSession.runOnClient(() -> {
				session.ws.disconnect();
				session.auth.performAuth();
			});
		}
	}

	void handleWsEvent(String type, JsonObject payload) {
		try {
			switch (type) {
				case "AUTH_OK" ->
						handleAuthOk(session.gson.fromJson(payload, WsModels.AuthOk.class));
				case "QUEUE_STATUS" ->
						handleQueueStatus(session.gson.fromJson(payload, WsModels.QueueStatus.class));
				case "MATCH_FOUND" ->
						handleMatchFound(session.gson.fromJson(payload, WsModels.MatchFound.class));
				case "MATCH_ACCEPTED_STATE" ->
						handleMatchAcceptedState(session.gson.fromJson(payload, WsModels.MatchAcceptedState.class));
				case "MATCH_READY" ->
						handleMatchReady(session.gson.fromJson(payload, WsModels.MatchReady.class));
				case "MATCH_CANCELLED" ->
						handleMatchCancelled(session.gson.fromJson(payload, WsModels.MatchCancelled.class));
				case "MATCH_FINISHED" ->
						handleMatchFinished(session.gson.fromJson(payload, WsModels.MatchFinished.class));
				case "DUEL_INVITE_RECEIVED" ->
						handleDuelInviteReceived(session.gson.fromJson(payload, WsModels.DuelInviteReceived.class));
				case "DUEL_INVITE_SENT" ->
						handleDuelInviteSent(session.gson.fromJson(payload, WsModels.DuelInviteSent.class));
				case "DUEL_INVITE_DECLINED" ->
						handleDuelInviteDeclined(session.gson.fromJson(payload, WsModels.DuelInviteDeclined.class));
				case "FRIEND_REQUEST_RECEIVED" ->
						handleFriendRequestReceived(session.gson.fromJson(payload, WsModels.FriendRequestReceived.class));
				case "FRIEND_REMOVED" ->
						handleFriendRemoved(session.gson.fromJson(payload, WsModels.FriendRemoved.class));
				case "ERROR" -> handleWsError(session.gson.fromJson(payload, WsModels.ErrorPayload.class));
				default -> DuelSession.LOGGER.debug("Ignoring unknown WebSocket event type {}", type);
			}
		} catch (RuntimeException e) {
			DuelSession.LOGGER.warn("Failed to process WebSocket event {}: {}", type, e.getMessage());
			ClientLog.error("WS", "Failed to process WebSocket event " + type + ": " + e.getMessage(), e);
		}
	}

	private void handleAuthOk(WsModels.AuthOk authOk) {
		String serverActiveMatchId = authOk == null ? null : authOk.activeMatchId;
		boolean reset = session.syncActiveMatchFromServer(serverActiveMatchId);
		synchronized (session.lock) {
			consecutiveReauthAttempts = 0;
			reauthLimitNotified = false;
			lastReauthAttemptMs = 0;
			session.rankedOpen = authOk == null || authOk.rankedOpen == null || authOk.rankedOpen;
			String schedule = authOk == null ? null : authOk.rankedSchedule;
			session.rankedSchedule = schedule == null ? "" : schedule.trim();
		}
		if (reset) {
			DuelSession.LOGGER.info(
					"AUTH_OK reported no active match; reset stale local match state to IDLE");
		} else if (serverActiveMatchId != null && !serverActiveMatchId.isBlank()) {
			DuelSession.LOGGER.debug("AUTH_OK active match synced: {}", serverActiveMatchId);
		}
	}

	private void handleQueueStatus(WsModels.QueueStatus status) {
		if (status == null) {
			return;
		}
		synchronized (session.lock) {
			session.queueStatus = status;
			session.queueActionPending = false;
			boolean inQueue = Boolean.TRUE.equals(status.inQueue);
			if (inQueue) {
				if (status.kitId != null && !status.kitId.isBlank()) {
					session.selectedKit = DuelSession.normalizeKit(status.kitId);
				}
				if (status.isRanked != null) {
					session.selectedRanked = status.isRanked;
				}
				if (session.state == DuelSession.State.IDLE) {
					session.state = DuelSession.State.IN_QUEUE;
					long queuedAt = TimeUtil.parseEpochMs(status.queuedAt);
					session.queueEnteredAtMs = queuedAt > 0 ? queuedAt : System.currentTimeMillis();
				} else if (session.state == DuelSession.State.IN_QUEUE) {
					long queuedAt = TimeUtil.parseEpochMs(status.queuedAt);
					if (queuedAt > 0) {
						session.queueEnteredAtMs = queuedAt;
					}
				}
			} else {
				long now = System.currentTimeMillis();
				if (session.state == DuelSession.State.IN_QUEUE) {
					session.state = DuelSession.State.IDLE;
				} else if (session.state == DuelSession.State.MATCH_FOUND) {
					boolean hasMatch = session.matchFound != null || session.acceptedState != null;
					boolean expired = session.acceptDeadlineEpochMs > 0
							&& now > session.acceptDeadlineEpochMs;
					if (!hasMatch || expired) {
						resetMatchStateLocked();
						session.state = DuelSession.State.IDLE;
					}
				} else if (session.state == DuelSession.State.CONNECTING) {
					boolean hasMatch = session.matchReady != null;
					boolean expired = session.connectDeadlineEpochMs > 0
							&& now > session.connectDeadlineEpochMs;
					if (!hasMatch || expired) {
						resetMatchStateLocked();
						session.state = DuelSession.State.IDLE;
					}
				}
			}
		}
	}

	private void resetMatchStateLocked() {
		session.activeMatchId = null;
		session.matchFound = null;
		session.acceptedState = null;
		session.matchReady = null;
		session.authToken = null;
		session.acceptDeadlineEpochMs = 0;
		session.connectDeadlineEpochMs = 0;
		session.acceptActionPending = false;
		session.declineActionPending = false;
	}

	private void handleMatchFound(WsModels.MatchFound found) {
		if (found == null) {
			return;
		}
		long deadline = TimeUtil.parseEpochMs(found.acceptDeadlineAt);
		if (deadline <= 0) {
			int timeout = found.acceptTimeoutSeconds != null && found.acceptTimeoutSeconds > 0
					? found.acceptTimeoutSeconds
					: 15;
			deadline = System.currentTimeMillis() + timeout * 1000L;
		}

		synchronized (session.lock) {
			if (session.state == DuelSession.State.IN_MATCH) {
				DuelSession.LOGGER.warn("Ignoring MATCH_FOUND while already in match");
				return;
			}
			session.activeMatchId = nonBlankOrNull(found.matchId);
			session.matchFound = found;
			session.clearIncomingDuelInvites();
			session.acceptedState = null;
			session.matchReady = null;
			session.authToken = null;
			session.lastCancelled = null;
			session.lastWsError = null;
			session.statusMessage = null;
			session.state = DuelSession.State.MATCH_FOUND;
			session.acceptDeadlineEpochMs = deadline;
			session.acceptActionPending = false;
			session.declineActionPending = false;
			if (found.kitId != null && !found.kitId.isBlank()) {
				session.selectedKit = DuelSession.normalizeKit(found.kitId);
			}
			if (found.isRanked != null) {
				session.selectedRanked = found.isRanked;
			}
		}

		DuelSession.runOnClient(() -> {
			Minecraft client = Minecraft.getInstance();
			if (client == null) {
				return;
			}
			if (client.level != null) {
				DuelSession.LOGGER.info("Not opening MatchFoundScreen while player is in a world");
				return;
			}
			if (client.getSoundManager() != null && ClientSettings.get().isSoundEnabled()) {
				client.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_PLING, 1.0F));
			}
			if (session.state != DuelSession.State.IN_MATCH
					&& !(client.screen instanceof MatchFoundScreen)) {
				client.setScreen(new MatchFoundScreen(session));
			}
		});
	}

	private void handleMatchAcceptedState(WsModels.MatchAcceptedState accepted) {
		if (accepted == null) {
			return;
		}
		boolean openScreen = false;
		synchronized (session.lock) {
			if (accepted.matchId != null && !accepted.matchId.isBlank()) {
				session.activeMatchId = accepted.matchId.trim();
			}
			session.acceptedState = accepted;
			session.acceptActionPending = false;
			session.declineActionPending = false;
			long deadline = TimeUtil.parseEpochMs(accepted.acceptDeadlineAt);
			if (deadline > 0) {
				session.acceptDeadlineEpochMs = deadline;
			}
			if (session.state == DuelSession.State.IDLE || session.state == DuelSession.State.IN_QUEUE) {
				// The server re-sends MATCH_ACCEPTED_STATE after a WebSocket reconnect.
				session.state = DuelSession.State.MATCH_FOUND;
				session.statusMessage = null;
				session.lastCancelled = null;
				session.lastWsError = null;
				openScreen = true;
			}
		}
		if (openScreen) {
			DuelSession.runOnClient(() -> {
				Minecraft client = Minecraft.getInstance();
				if (client != null && client.level == null
						&& session.state == DuelSession.State.MATCH_FOUND
						&& !(client.screen instanceof MatchFoundScreen)) {
					client.setScreen(new MatchFoundScreen(session));
				}
			});
		}
	}

	private void handleMatchReady(WsModels.MatchReady ready) {
		if (ready == null) {
			return;
		}
		if (ready.server == null || ready.server.host == null || ready.server.host.isBlank()
				|| ready.server.port == null || ready.server.port <= 0
				|| ready.authToken == null || ready.authToken.isBlank()) {
			synchronized (session.lock) {
				session.statusMessage = null;
				session.showSystemToast("Сервер вернул некорректные данные подключения к матчу",
						SystemToastOverlay.Kind.ERROR);
			}
			DuelSession.LOGGER.warn("MATCH_READY missing server or auth_token");
			return;
		}

		long deadline = TimeUtil.parseEpochMs(ready.connectDeadlineAt);
		if (deadline <= 0) {
			deadline = System.currentTimeMillis() + 15_000L;
		}

		synchronized (session.lock) {
			if (session.state == DuelSession.State.IN_MATCH
					|| session.state == DuelSession.State.POST_MATCH) {
				DuelSession.LOGGER.debug("Ignoring MATCH_READY in state {}", session.state);
				return;
			}
			session.activeMatchId = nonBlankOrNull(ready.matchId);
			session.matchReady = ready;
			session.clearIncomingDuelInvites();
			session.lastFinished = null;
			session.authToken = ready.authToken;
			session.connectDeadlineEpochMs = deadline;
			session.state = DuelSession.State.CONNECTING;
			session.statusMessage = null;
			session.lastCancelled = null;
			session.lastWsError = null;
			session.acceptActionPending = false;
			session.declineActionPending = false;
			if (ready.kitId != null && !ready.kitId.isBlank()) {
				session.selectedKit = DuelSession.normalizeKit(ready.kitId);
			}
			if (ready.isRanked != null) {
				session.selectedRanked = ready.isRanked;
			}
		}

		final String host = ready.server.host;
		final int port = ready.server.port;
		DuelSession.runOnClient(() -> {
			Minecraft client = Minecraft.getInstance();
			if (client == null) {
				return;
			}
			if (session.state != DuelSession.State.CONNECTING) {
				return;
			}
			if (client.screen instanceof ConnectScreen) {
				DuelSession.LOGGER.debug("Already connecting to a server; skipping duplicate MATCH_READY connect");
				return;
			}
			ServerAddress address = new ServerAddress(host, port);
			String serverIp = host + ":" + port;
			ServerData serverData = new ServerData("PPCR", serverIp, ServerData.Type.OTHER);
			DuelQueueScreen parent = new DuelQueueScreen(session);
			if (client.level != null || client.player != null) {
				DuelSession.LOGGER.info("Leaving current world before connecting to match server {}:{}",
						host, port);
				client.disconnect(parent, false);
				if (session.state != DuelSession.State.CONNECTING) {
					return;
				}
				if (client.level != null || client.player != null) {
					DuelSession.LOGGER.warn(
							"Not connecting to match server {}:{} while a world is still loaded",
							host, port);
					return;
				}
			}
			DuelSession.LOGGER.info("Connecting to match server {}:{}", host, port);
			ConnectScreen.startConnecting(parent, client, address, serverData, false, null);
		});
	}

	private void handleMatchCancelled(WsModels.MatchCancelled cancelled) {
		if (cancelled == null) {
			return;
		}
		boolean requeued = Boolean.TRUE.equals(cancelled.requeued);
		String reasonText = switch (cancelled.reason == null ? "" : cancelled.reason) {
			case "PLAYER_DECLINED" -> "игрок отклонил матч";
			case "ACCEPT_TIMEOUT" -> "истекло время подтверждения";
			case "PLAYER_JOIN_TIMEOUT" -> "игрок не подключился к серверу";
			case "NODE_ERROR" -> "ошибка серверной ноды";
			case "" -> "неизвестная причина";
			default -> cancelled.reason;
		};

		synchronized (session.lock) {
			session.lastCancelled = cancelled;
			if (session.state == DuelSession.State.POST_MATCH) {
				return;
			}
			session.activeMatchId = null;
			session.matchFound = null;
			session.acceptedState = null;
			session.matchReady = null;
			session.authToken = null;
			session.connectDeadlineEpochMs = 0;
			session.acceptActionPending = false;
			session.declineActionPending = false;
			session.state = requeued ? DuelSession.State.IN_QUEUE : DuelSession.State.IDLE;
			if (requeued) {
				session.queueEnteredAtMs = System.currentTimeMillis();
			}
			session.statusMessage = null;
			session.showSystemToast("Матч отменён: " + reasonText,
					SystemToastOverlay.Kind.WARNING);
		}

		DuelSession.runOnClient(() -> {
			Minecraft client = Minecraft.getInstance();
			if (client != null && client.screen instanceof MatchFoundScreen) {
				client.setScreen(new DuelQueueScreen(session));
			}
		});
	}

	private void handleMatchFinished(WsModels.MatchFinished finished) {
		if (finished == null) {
			return;
		}
		synchronized (session.lock) {
			session.lastFinished = finished;
			session.state = DuelSession.State.POST_MATCH;
			session.activeMatchId = null;
			session.matchFound = null;
			session.acceptedState = null;
			session.matchReady = null;
			session.authToken = null;
			session.acceptDeadlineEpochMs = 0;
			session.connectDeadlineEpochMs = 0;
			session.acceptActionPending = false;
			session.declineActionPending = false;
			session.queueActionPending = false;
			session.statusMessage = null;
		}
		DuelSession.LOGGER.info("Match finished: {} (reason={})", finished.matchId, finished.reason);
		session.processPendingAcceptedInvite();
		session.auth.refreshProfileAsync();
	}

	private void handleDuelInviteReceived(WsModels.DuelInviteReceived received) {
		if (received == null || received.inviteId == null || received.inviteId.isBlank()) {
			return;
		}
		long now = System.currentTimeMillis();
		int seconds = received.expiresInSeconds != null && received.expiresInSeconds > 0
				? received.expiresInSeconds
				: 30;
		WsModels.IncomingDuelInvite invite = new WsModels.IncomingDuelInvite();
		invite.inviteId = received.inviteId;
		invite.senderUuid = received.senderUuid;
		invite.senderUsername = received.senderUsername;
		invite.kitId = DuelSession.normalizeKit(received.kitId);
		invite.showHp = Boolean.TRUE.equals(received.showHp);
		invite.expiresInSeconds = seconds;
		invite.startedAtMs = now;
		invite.deadlineMs = now + seconds * 1000L;

		ClientSettings.InvitePolicy policy = ClientSettings.get().getInvitePolicy();
		if (policy == ClientSettings.InvitePolicy.NONE) {
			DuelSession.LOGGER.debug("Ignoring duel invite from {} due to invitePolicy=NONE",
					received.senderUsername);
			return;
		}
		if (policy == ClientSettings.InvitePolicy.FRIENDS) {
			String senderUuid = invite.senderUuid == null ? "" : invite.senderUuid.trim();
			if (session.isFriend(senderUuid)) {
				storeIncomingDuelInvite(invite);
			} else if (!senderUuid.isEmpty() && !session.isFriendsCacheLoaded()) {
				session.getFriends().whenComplete((response, error) -> {
					if (error != null) {
						Throwable cause = error == null ? null : error.getCause();
						String detail = cause == null ? String.valueOf(error) : cause.getMessage();
						DuelSession.LOGGER.debug(
								"Could not load friends to filter duel invite: {}", detail);
						return;
					}
					ClientSettings.InvitePolicy latest = ClientSettings.get().getInvitePolicy();
					if (latest == ClientSettings.InvitePolicy.NONE) {
						return;
					}
					if (latest == ClientSettings.InvitePolicy.FRIENDS
							&& !session.isFriend(senderUuid)) {
						DuelSession.LOGGER.debug(
								"Ignoring duel invite from non-friend {}", received.senderUsername);
						return;
					}
					storeIncomingDuelInvite(invite);
				});
			} else {
				DuelSession.LOGGER.debug("Ignoring duel invite from non-friend {}",
						received.senderUsername);
			}
			return;
		}
		storeIncomingDuelInvite(invite);
	}

	private void storeIncomingDuelInvite(WsModels.IncomingDuelInvite invite) {
		if (invite == null || invite.inviteId == null
				|| invite.isExpired(System.currentTimeMillis())) {
			return;
		}
		session.addIncomingDuelInvite(invite);
		DuelSession.LOGGER.info("Duel invite received from {}", invite.senderUsername);
		DuelSession.runOnClient(() -> {
			Minecraft client = Minecraft.getInstance();
			if (client == null) {
				return;
			}
			ClientSettings.ToastsMode toastsMode = ClientSettings.get().getToastsMode();
			boolean inMatch = session.isInActiveDuelMatch(client);
			boolean showDuringMatch = toastsMode == ClientSettings.ToastsMode.ALL;
			boolean defer = session.isOnForeignServer(client)
					|| (inMatch && !showDuringMatch);
			boolean soundEnabled = ClientSettings.get().isSoundEnabled();
			if (defer) {
				// Suppress the alert now; the overlay will play it when the invite
				// can actually be presented after leaving the match/foreign server.
				invite.pendingSound = soundEnabled && toastsMode != ClientSettings.ToastsMode.OFF;
				return;
			}
			if (soundEnabled && client.getSoundManager() != null) {
				client.getSoundManager().play(
						SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0F));
			}
		});
	}

	private void handleDuelInviteSent(WsModels.DuelInviteSent sent) {
		if (sent == null) {
			return;
		}
		String target = sent.targetUsername == null ? "" : sent.targetUsername.trim();
		String message = target.isEmpty() ? "Вызов отправлен игроку..." : "Вызов отправлен игроку " + target;
		session.showTransientNotice(message, false);
	}

	private void handleFriendRequestReceived(WsModels.FriendRequestReceived received) {
		if (received == null || received.senderUuid == null || received.senderUuid.isBlank()) {
			return;
		}
		WsModels.IncomingFriendRequest request = new WsModels.IncomingFriendRequest();
		request.senderUuid = received.senderUuid.trim();
		request.senderUsername = received.senderUsername;
		request.startedAtMs = System.currentTimeMillis();
		synchronized (session.lock) {
			session.incomingFriendRequest = request;
		}
		DuelSession.LOGGER.info("Friend request received from {}", received.senderUsername);
		DuelSession.runOnClient(() -> {
			Minecraft client = Minecraft.getInstance();
			if (client == null || client.getSoundManager() == null) {
				return;
			}
			ClientSettings.ToastsMode toastsMode = ClientSettings.get().getToastsMode();
			if (session.isOnForeignServer(client)) {
				return;
			}
			if (session.isInActiveDuelMatch(client)
					&& toastsMode != ClientSettings.ToastsMode.ALL) {
				return;
			}
			if (ClientSettings.get().isSoundEnabled()) {
				client.getSoundManager().play(
						SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0F));
			}
		});
	}

	private void handleFriendRemoved(WsModels.FriendRemoved removed) {
		if (removed == null || removed.playerUuid == null || removed.playerUuid.isBlank()) {
			return;
		}
		String otherUuid = removed.playerUuid.trim();
		session.applyFriendRemoved(otherUuid);
		DuelSession.LOGGER.info("Friend relationship removed with {}", otherUuid);
	}

	private void handleDuelInviteDeclined(WsModels.DuelInviteDeclined declined) {
		if (declined == null) {
			return;
		}
		boolean expired = "EXPIRED".equalsIgnoreCase(declined.reason);
		String message = expired ? "Время вызова истекло" : "Игрок отклонил вызов";
		synchronized (session.lock) {
			session.statusMessage = null;
		}
		session.showSystemToast(message, SystemToastOverlay.Kind.WARNING);
		DuelSession.runOnClient(() -> {
			Minecraft client = Minecraft.getInstance();
			if (client != null && client.gui != null) {
				client.gui.getChat().addMessage(Component.literal(message));
			}
		});
	}

	private static String wsErrorText(String code, String fallback) {
		return switch (code) {
			case "QUEUE_ALREADY_IN_PROGRESS" -> "Вы уже в очереди или у вас есть активный матч";
			case "NOT_IN_QUEUE" -> "Вы не находитесь в очереди";
			case "MATCH_NOT_FOUND" -> "Матч не найден";
			case "MATCH_NOT_ACCEPTABLE" -> "Подтверждение матча уже недоступно";
			case "MATCH_ALREADY_ACCEPTED" -> "Вы уже подтвердили этот матч";
			case "RATE_LIMITED" -> "Слишком много действий, попробуйте позже";
			case "CANNOT_INVITE_SELF" -> "Нельзя вызвать самого себя";
			case "PLAYER_NOT_FOUND" -> "Игрок не найден";
			case "PLAYER_OFFLINE" -> "Игрок не в сети";
			case "PLAYER_IN_MATCH" -> "Игрок уже в матче";
			case "PLAYER_BLOCKED" -> "Игрок заблокирован (чёрный список)";
			case "DUEL_INVITE_NOT_FOUND" -> "Вызов уже неактивен";
			case "DUEL_INVITE_FORBIDDEN" -> "Нет доступа к вызову";
			case "DUEL_INVITE_NOT_ACTIVE" -> "Игрок не в сети";
			case "NO_ARENA_AVAILABLE" -> "Нет свободной арены";
			case "KIT_NOT_FOUND" -> "Кит недоступен";
			case "UNAUTHORIZED" -> "Сессия истекла, требуется повторный вход";
			case "RANKED_CLOSED" -> fallback == null || fallback.isBlank()
					? "Ранкед временно закрыт"
					: fallback.trim();
			case "INTERNAL_ERROR" -> "Внутренняя ошибка сервера";
			default -> fallback == null || fallback.isBlank()
					? "Ошибка сервера: " + code
					: "Ошибка сервера: " + code + " — " + fallback;
		};
	}

	private static String nonBlankOrNull(String value) {
		return value == null || value.isBlank() ? null : value.trim();
	}

	private void handleWsError(WsModels.ErrorPayload error) {
		if (error == null) {
			return;
		}
		String code = error.code == null ? "UNKNOWN_ERROR" : error.code;
		String message = error.message;
		synchronized (session.lock) {
			session.lastWsError = error;
			session.queueActionPending = false;
			session.acceptActionPending = false;
			session.declineActionPending = false;
			session.statusMessage = null;
		}
		session.showSystemToast(wsErrorText(code, message), SystemToastOverlay.Kind.ERROR);
		DuelSession.LOGGER.warn("WebSocket ERROR {}: {}", error.code, error.message);
		ClientLog.error("WS", "WebSocket ERROR " + error.code + ": " + error.message);
	}
}
