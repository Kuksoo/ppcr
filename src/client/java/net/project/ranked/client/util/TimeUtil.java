package net.project.ranked.client.util;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * Small time/format helpers shared by the session and screens.
 */
public final class TimeUtil {
	private TimeUtil() {
	}

	/**
	 * Parses an RFC 3339 timestamp (UTC {@code Z} or numeric offset).
	 *
	 * @return epoch milliseconds, or {@code -1} when the value is missing or invalid
	 */
	public static long parseEpochMs(String value) {
		if (value == null || value.isBlank()) {
			return -1L;
		}
		String trimmed = value.trim();
		try {
			return Instant.parse(trimmed).toEpochMilli();
		} catch (DateTimeParseException ignored) {
			// Fall through to OffsetDateTime, which accepts numeric offsets.
		}
		try {
			return OffsetDateTime.parse(trimmed).toInstant().toEpochMilli();
		} catch (DateTimeParseException ignored) {
			return -1L;
		}
	}

	public static String formatDuration(int totalSeconds) {
		if (totalSeconds < 0) {
			return "—";
		}
		int minutes = totalSeconds / 60;
		int seconds = totalSeconds % 60;
		return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
	}

	public static String formatDurationSeconds(long totalSeconds) {
		if (totalSeconds < 0) {
			totalSeconds = 0;
		}
		long minutes = totalSeconds / 60;
		long seconds = totalSeconds % 60;
		return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
	}

	public static String formatSigned(int value) {
		if (value > 0) {
			return "+" + value;
		}
		return Integer.toString(value);
	}

	public static String formatPercent(Double winrate) {
		if (winrate == null) {
			return "—";
		}
		return Math.round(winrate * 100.0) + "%";
	}

	public static String formatCountdownSeconds(long remainingMillis) {
		double seconds = Math.max(0.0, remainingMillis / 1000.0);
		return String.format(Locale.ROOT, "%.1f", seconds);
	}
}
