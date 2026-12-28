package net.project.ranked.client.model;

import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;
import java.util.List;

/**
 * WebSocket DTOs (shared/contracts/websocket.md).
 */
public final class WsModels {
	private WsModels() {
	}

	/** websocket.md: initial AUTH_OK snapshot sent after the socket connects. */
	public static final class AuthOk {
		@SerializedName("active_match_id")
		public String activeMatchId;
		/** Optional: missing/null defaults to ranked being open. */
		@SerializedName("ranked_open")
		public Boolean rankedOpen;
		/** Optional ranked-hours label, e.g. "17:00–22:00 МСК" or "Временно закрыт". */
		@SerializedName("ranked_schedule")
		public String rankedSchedule;
	}

	public static final class QueueStatus {
		@SerializedName("in_queue")
		public Boolean inQueue;
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("is_ranked")
		public Boolean isRanked;
		@SerializedName("queued_at")
		public String queuedAt;
		@SerializedName("queue_size")
		public Integer queueSize;
		@SerializedName("current_delta_elo")
		public Integer currentDeltaElo;
		@SerializedName("estimated_wait_seconds")
		public Integer estimatedWaitSeconds;
	}

	public static final class Opponent {
		public String uuid;
		public String username;
		public Integer elo;
		@SerializedName("ping_ms")
		public Integer pingMs;
	}

	public static final class MatchFound {
		@SerializedName("match_id")
		public String matchId;
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("is_ranked")
		public Boolean isRanked;
		public Opponent opponent;
		@SerializedName("accept_timeout_seconds")
		public Integer acceptTimeoutSeconds;
		@SerializedName("accept_deadline_at")
		public String acceptDeadlineAt;
	}

	public static final class MatchAcceptedState {
		@SerializedName("match_id")
		public String matchId;
		@SerializedName("accepted_player_uuids")
		public List<String> acceptedPlayerUuids;
		@SerializedName("pending_player_uuids")
		public List<String> pendingPlayerUuids;
		@SerializedName("all_accepted")
		public Boolean allAccepted;
		@SerializedName("accept_deadline_at")
		public String acceptDeadlineAt;
	}

	public static final class ServerInfo {
		@SerializedName("node_id")
		public String nodeId;
		public String host;
		public Integer port;
	}

	public static final class MatchReady {
		@SerializedName("match_id")
		public String matchId;
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("is_ranked")
		public Boolean isRanked;
		public ServerInfo server;
		@SerializedName("auth_token")
		public String authToken;
		@SerializedName("token_expires_at")
		public String tokenExpiresAt;
		@SerializedName("connect_deadline_at")
		public String connectDeadlineAt;
		public Opponent opponent;
	}

	public static final class MatchCancelled {
		@SerializedName("match_id")
		public String matchId;
		public String reason;
		public String message;
		@SerializedName("cancelled_at")
		public String cancelledAt;
		@SerializedName("declined_by_uuid")
		public String declinedByUuid;
		@SerializedName("missing_player_uuids")
		public List<String> missingPlayerUuids;
		public Boolean requeued;
	}

	public static final class Participant {
		@SerializedName("player_uuid")
		public String playerUuid;
		public String username;
		public String result;
		@SerializedName("elo_before")
		public Integer eloBefore;
		@SerializedName("elo_after")
		public Integer eloAfter;
		@SerializedName("elo_change")
		public Integer eloChange;
		@SerializedName("remaining_hp")
		public Double remainingHp;
	}

	public static final class MatchFinished {
		@SerializedName("match_id")
		public String matchId;
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("is_ranked")
		public Boolean isRanked;
		public String status;
		public String reason;
		@SerializedName("winner_uuid")
		public String winnerUuid;
		@SerializedName("loser_uuid")
		public String loserUuid;
		@SerializedName("duration_seconds")
		public Integer durationSeconds;
		@SerializedName("ended_at")
		public String endedAt;
		public List<Participant> participants;
	}

	public static final class DuelInviteSend {
		@SerializedName("target_uuid")
		public String targetUuid;
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("show_hp")
		public Boolean showHp;
	}

	public static final class DuelInviteAction {
		@SerializedName("invite_id")
		public String inviteId;
	}

	public static final class DuelInviteReceived {
		@SerializedName("invite_id")
		public String inviteId;
		@SerializedName("sender_uuid")
		public String senderUuid;
		@SerializedName("sender_username")
		public String senderUsername;
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("show_hp")
		public Boolean showHp;
		@SerializedName("expires_in_seconds")
		public Integer expiresInSeconds;
	}

	public static final class DuelInviteSent {
		@SerializedName("invite_id")
		public String inviteId;
		@SerializedName("target_uuid")
		public String targetUuid;
		@SerializedName("target_username")
		public String targetUsername;
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("show_hp")
		public Boolean showHp;
	}

	public static final class DuelInviteDeclined {
		@SerializedName("invite_id")
		public String inviteId;
		public String reason;
	}

	public static final class FriendRequestReceived {
		@SerializedName("sender_uuid")
		public String senderUuid;
		@SerializedName("sender_username")
		public String senderUsername;
	}

	public static final class FriendRemoved {
		@SerializedName("player_uuid")
		public String playerUuid;
	}

	public static final class IncomingFriendRequest {
		@SerializedName("sender_uuid")
		public String senderUuid;
		@SerializedName("sender_username")
		public String senderUsername;
		@SerializedName("started_at_ms")
		public long startedAtMs;
	}

	public static final class IncomingDuelInvite {
		@SerializedName("invite_id")
		public String inviteId;
		@SerializedName("sender_uuid")
		public String senderUuid;
		@SerializedName("sender_username")
		public String senderUsername;
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("show_hp")
		public Boolean showHp;
		@SerializedName("expires_in_seconds")
		public Integer expiresInSeconds;
		@SerializedName("started_at_ms")
		public long startedAtMs;
		@SerializedName("deadline_ms")
		public long deadlineMs;
		/** Client-only flag: sound should play once the toast is actually shown. */
		public transient boolean pendingSound;

		public boolean isExpired(long nowMs) {
			return deadlineMs > 0 && nowMs >= deadlineMs;
		}
	}

	public static final class ErrorPayload {
		public String code;
		public String message;
		public JsonObject details;
	}
}
