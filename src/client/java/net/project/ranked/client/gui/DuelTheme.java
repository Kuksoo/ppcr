package net.project.ranked.client.gui;

import java.util.Locale;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.util.TimeUtil;

/**
 * Single visual language for every Duel Ranked screen: shared palette,
 * card/badge primitives and consistent stat formatting.
 */
public final class DuelTheme {
	// Surfaces
	public static final int CARD_BG = 0xFF11161F;
	public static final int PANEL_BG = 0xFF18202E;
	public static final int BORDER = 0xFF273247;
	public static final int HOVER_BG = 0xFF222D40;

	// Text hierarchy
	public static final int TITLE = 0xFFF3F6FC;
	public static final int TEXT = 0xFFDCE3EE;
	public static final int MUTED = 0xFF8A97AD;

	// Accents / semantics
	public static final int PRIMARY = 0xFF0B7A5C;
	public static final int PRIMARY_TOP = 0xFF0E8F6B;
	public static final int PRIMARY_BOTTOM = 0xFF08634A;
	public static final int PRIMARY_HOVER = 0xFF109E77;
	public static final int PRIMARY_BORDER = 0xFF34D399;
	public static final int GOLD = 0xFFF59E0B;
	public static final int DANGER = 0xFFEF4444;
	public static final int DANGER_HOVER = 0xFFF87171;
	public static final int GOOD = 0xFF34D399;
	public static final int MID = 0xFFFBBF24;
	public static final int BAD = 0xFFF87171;
	public static final int GREEN = GOOD;
	public static final int RED = DANGER;
	public static final int YELLOW = MID;
	public static final int WHITE = 0xFFFFFFFF;
	public static final int SILVER = 0xFFCBD5E1;
	public static final int BRONZE = 0xFFD98A4A;

	// Table states
	public static final int ROW_ALT = 0x0AFFFFFF;
	public static final int ROW_HOVER = HOVER_BG;

	/** Matches required before a kit rating becomes calibrated. */
	public static final int CALIBRATION_MATCHES = 10;

	private DuelTheme() {
	}

	/** Primary dark translucent card with a 1px border. */
	public static void drawCard(GuiGraphics graphics, int x, int y, int width, int height) {
		graphics.fill(x, y, x + width, y + height, CARD_BG);
		graphics.renderOutline(x, y, width, height, BORDER);
	}

	/** Secondary inset panel used for sub-cards (rating, stats, kit rows). */
	public static void drawPanel(GuiGraphics graphics, int x, int y, int width, int height) {
		graphics.fill(x, y, x + width, y + height, PANEL_BG);
		graphics.renderOutline(x, y, width, height, BORDER);
	}

	/** Measured width of a compact 12px-tall badge drawn by {@link #drawBadge}. */
	public static int badgeWidth(Font font, String text) {
		return font.width(text == null ? "" : text) + 8;
	}

	/**
	 * Draws a compact bordered badge tinted with {@code color} and returns its
	 * total width so callers can lay out following elements.
	 */
	public static int drawBadge(GuiGraphics graphics, Font font, int x, int y, String text, int color) {
		String label = text == null ? "" : text;
		int width = badgeWidth(font, label);
		int background = 0x33000000 | (color & 0x00FFFFFF);
		graphics.fill(x, y, x + width, y + 12, background);
		graphics.renderOutline(x, y, width, 12, color);
		graphics.drawString(font, label, x + 4, y + 2, color, false);
		return width;
	}

	/** Unified wins/losses format, e.g. {@code 6W / 1L}. */
	public static String formatWinsLosses(Integer wins, Integer losses) {
		if (wins == null || losses == null) {
			return "—";
		}
		return wins + "W / " + losses + "L";
	}

	public static String formatWinsLosses(RestModels.Rating rating) {
		if (rating == null) {
			return "—";
		}
		return formatWinsLosses(rating.wins, rating.losses);
	}

	/**
	 * Compact calibration badge: {@code [Калибровка 7/10]} while calibrating and
	 * empty once calibrated (no calibration badge is shown for calibrated kits).
	 */
	public static String calibrationBadge(RestModels.Rating rating) {
		if (rating == null) {
			return "";
		}
		return calibrationBadge(rating.matchesPlayed, Boolean.TRUE.equals(rating.isCalibrated));
	}

	public static String calibrationBadge(Integer matchesPlayed, boolean calibrated) {
		if (calibrated) {
			return "";
		}
		int played = matchesPlayed == null ? 0 : Math.max(0, Math.min(CALIBRATION_MATCHES, matchesPlayed));
		return "[Калибровка " + played + "/" + CALIBRATION_MATCHES + "]";
	}

	public static float calibrationProgress(RestModels.Rating rating) {
		if (rating == null) {
			return 0.0F;
		}
		if (Boolean.TRUE.equals(rating.isCalibrated)) {
			return 1.0F;
		}
		int played = rating.matchesPlayed == null ? 0 : rating.matchesPlayed;
		return Math.max(0.0F, Math.min(1.0F, played / (float) CALIBRATION_MATCHES));
	}

	public static int calibrationColor(RestModels.Rating rating) {
		return rating != null && Boolean.TRUE.equals(rating.isCalibrated) ? GREEN : GOLD;
	}

	public static String formatElo(Integer elo) {
		return elo == null ? "—" : elo.toString();
	}

	public static String formatRank(Integer rank) {
		return rank == null ? "—" : "#" + rank;
	}

	public static String formatWinrate(Double winrate) {
		return TimeUtil.formatPercent(winrate);
	}

	public static String formatWinrate(Integer wins, Integer matchesPlayed) {
		if (wins == null || matchesPlayed == null || matchesPlayed <= 0) {
			return "—";
		}
		return TimeUtil.formatPercent((double) wins / (double) matchesPlayed);
	}

	public static String formatRatingWinrate(RestModels.Rating rating) {
		if (rating == null) {
			return "—";
		}
		if (rating.winrate != null) {
			return TimeUtil.formatPercent(rating.winrate);
		}
		return formatWinrate(rating.wins, rating.matchesPlayed);
	}

	public static String kitLabel(String kitId) {
		if (kitId == null || kitId.isBlank()) {
			return "Sword";
		}
		return switch (kitId.trim().toLowerCase(Locale.ROOT)) {
			case "uhc" -> "UHC";
			case "axe" -> "Axe";
			default -> "Sword";
		};
	}

	public static Item kitIcon(String kitId) {
		if (kitId == null) {
			return Items.DIAMOND_SWORD;
		}
		return switch (kitId.trim().toLowerCase(Locale.ROOT)) {
			case "uhc" -> Items.GOLDEN_APPLE;
			case "axe" -> Items.DIAMOND_AXE;
			default -> Items.DIAMOND_SWORD;
		};
	}

	public static int placementColor(Integer rank) {
		if (rank == null) {
			return MUTED;
		}
		return switch (rank) {
			case 1 -> GOLD;
			case 2 -> SILVER;
			case 3 -> BRONZE;
			default -> TEXT;
		};
	}
}
