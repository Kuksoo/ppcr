package net.project.ranked.client.model;

import com.google.gson.annotations.SerializedName;
import java.util.List;
import java.util.Map;

/**
 * REST DTOs for the public API (shared/contracts/rest.md).
 */
public final class RestModels {
	private RestModels() {
	}

	public static final class Player {
		public String uuid;
		public String username;
		@SerializedName("created_at")
		public String createdAt;
		@SerializedName("last_seen")
		public String lastSeen;
	}

	public static final class AuthRequest {
		public String username;
		public String uuid;
		@SerializedName("server_id")
		public String serverId;
	}

	public static final class AuthResponse {
		public String token;
		@SerializedName("token_type")
		public String tokenType;
		@SerializedName("expires_at")
		public String expiresAt;
		@SerializedName("auth_mode")
		public String authMode;
		public Player player;
	}

	public static final class ProfileResponse {
		public Player player;
		public Stats stats;
		public List<Rating> ratings;
		@SerializedName("friend_status")
		public String friendStatus;
	}

	public static final class Stats {
		@SerializedName("matches_played")
		public Integer matchesPlayed;
		public Integer wins;
		public Integer losses;
		public Double winrate;
		@SerializedName("current_winstreak")
		public Integer currentWinstreak;
		@SerializedName("best_winstreak")
		public Integer bestWinstreak;
	}

	public static final class Rating {
		@SerializedName("kit_id")
		public String kitId;
		public Integer elo;
		@SerializedName("peak_elo")
		public Integer peakElo;
		@SerializedName("matches_played")
		public Integer matchesPlayed;
		public Integer wins;
		public Integer losses;
		@SerializedName("current_winstreak")
		public Integer currentWinstreak;
		@SerializedName("best_winstreak")
		public Integer bestWinstreak;
		@SerializedName("unranked_winstreak")
		public Integer unrankedWinstreak;
		@SerializedName("is_calibrated")
		public Boolean isCalibrated;
		public Double winrate;
		public Integer rank;
	}

	public static final class LeaderboardResponse {
		@SerializedName("kit_id")
		public String kitId;
		public Integer page;
		public Integer limit;
		public Integer total;
		public List<LeaderboardEntry> entries;
	}

	public static final class LeaderboardEntry {
		public Integer rank;
		public Player player;
		public Integer elo;
		@SerializedName("peak_elo")
		public Integer peakElo;
		@SerializedName("matches_played")
		public Integer matchesPlayed;
		public Integer wins;
		public Integer losses;
		@SerializedName("is_calibrated")
		public Boolean isCalibrated;
	}

	public static final class MatchHistoryResponse {
		public List<MatchHistoryEntry> matches;
	}

	public static final class MatchHistoryEntry {
		@SerializedName("match_id")
		public String matchId;
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("is_ranked")
		public Boolean isRanked;
		public String status;
		public String result;
		public Player opponent;
		@SerializedName("elo_before")
		public Integer eloBefore;
		@SerializedName("elo_after")
		public Integer eloAfter;
		@SerializedName("elo_change")
		public Integer eloChange;
		@SerializedName("duration_seconds")
		public Integer durationSeconds;
		@SerializedName("started_at")
		public String startedAt;
		@SerializedName("ended_at")
		public String endedAt;
	}

	public static final class MatchDetailsResponse {
		@SerializedName("match_id")
		public String matchId;
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("is_ranked")
		public Boolean isRanked;
		public String status;
		@SerializedName("winner_uuid")
		public String winnerUuid;
		@SerializedName("duration_seconds")
		public Integer durationSeconds;
		@SerializedName("started_at")
		public String startedAt;
		@SerializedName("ended_at")
		public String endedAt;
		public List<MatchParticipant> participants;
		public List<MatchRound> rounds;
	}

	public static final class MatchRound {
		@SerializedName("round_number")
		public Integer roundNumber;
		@SerializedName("winner_uuid")
		public String winnerUuid;
		@SerializedName("duration_sec")
		public Integer durationSec;
		@SerializedName("end_reason")
		public String endReason;
		public List<MatchRoundParticipant> participants;
	}

	public static final class MatchRoundParticipant {
		@SerializedName("player_uuid")
		public String playerUuid;
		@SerializedName("remaining_hp")
		public Double remainingHp;
		@SerializedName("ending_inventory")
		public LoadoutInventory endingInventory;
		@SerializedName("match_stats")
		public MatchStats matchStats;
	}

	public static final class MatchParticipant {
		@SerializedName("player_uuid")
		public String playerUuid;
		public String username;
		public String result;
		@SerializedName("remaining_hp")
		public Double remainingHp;
		@SerializedName("elo_before")
		public Integer eloBefore;
		@SerializedName("elo_after")
		public Integer eloAfter;
		@SerializedName("elo_change")
		public Integer eloChange;
		@SerializedName("match_stats")
		public MatchStats matchStats;
		@SerializedName("ending_inventory")
		public LoadoutInventory endingInventory;
	}

	public static final class MatchStats {
		@SerializedName("damage_dealt")
		public Double damageDealt;
		@SerializedName("hits_landed")
		public Integer hitsLanded;
		@SerializedName("golden_apples_eaten")
		public Integer goldenApplesEaten;
		@SerializedName("golden_heads_eaten")
		public Integer goldenHeadsEaten;
		@SerializedName("arrows_shot")
		public Integer arrowsShot;
		@SerializedName("rounds_won")
		public Integer roundsWon;
	}

	public static final class LoadoutResponse {
		@SerializedName("kit_id")
		public String kitId;
		@SerializedName("is_custom")
		public Boolean isCustom;
		public LoadoutInventory inventory;
		@SerializedName("updated_at")
		public String updatedAt;
	}

	public static final class LoadoutInventory {
		public Map<String, LoadoutSlot> armor;
		public List<LoadoutSlot> hotbar;
		public List<LoadoutSlot> inventory;
		public LoadoutSlot offhand;
	}

	public static final class LoadoutUpdate {
		public Map<String, LoadoutSlot> armor;
		public List<LoadoutSlot> hotbar;
		public List<LoadoutSlot> inventory;
		public LoadoutSlot offhand;
	}

	public static final class LoadoutSlot {
		public Integer slot;
		public String item;
		public Integer count;
		public Map<String, Integer> enchantments;
		@SerializedName("custom_item")
		public String customItem;
		public Integer damage;
		@SerializedName("max_damage")
		public Integer maxDamage;
	}

	public static final class PlayerSearchResponse {
		public List<PlayerSearchEntry> players;
	}

	public static final class PlayerSearchEntry {
		public String uuid;
		public String username;
		@SerializedName("is_online")
		public Boolean isOnline;
		@SerializedName("is_friend")
		public Boolean isFriend;
		@SerializedName("friend_status")
		public String friendStatus;
	}

	public static final class FriendsResponse {
		public List<FriendEntry> friends;
	}

	public static final class FriendEntry {
		public String uuid;
		public String username;
		@SerializedName("is_online")
		public Boolean isOnline;
		@SerializedName("matches_played")
		public Integer matchesPlayed;
		public Integer wins;
		public Integer losses;
		public Double winrate;
		public List<FriendRating> ratings;
	}

	public static final class FriendRating {
		@SerializedName("kit_id")
		public String kitId;
		public Integer elo;
	}

	public static final class FriendRequestsResponse {
		public List<FriendRequestEntry> requests;
	}

	public static final class FriendRequestEntry {
		public String uuid;
		public String username;
		@SerializedName("is_online")
		public Boolean isOnline;
	}

	public static final class BlocksResponse {
		public List<BlockEntry> blocks;
	}

	public static final class BlockEntry {
		public String uuid;
		public String username;
	}

	public static final class NodesResponse {
		public List<NodeInfo> nodes;
	}

	public static final class NodeInfo {
		@SerializedName("node_id")
		public String nodeId;
		public String host;
		public Integer port;
	}

	public static final class OkResponse {
		public Boolean ok;
	}

	public static final class ErrorEnvelope {
		public ErrorBody error;
	}

	public static final class ErrorBody {
		public String code;
		public String message;
	}
}
