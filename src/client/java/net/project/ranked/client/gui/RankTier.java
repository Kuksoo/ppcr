package net.project.ranked.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Matrix3x2fStack;

/**
 * Client-side ELO rank tiers (Copper I .. Netherite) with vanilla item icons
 * and ARGB colors shared by profile, leaderboard and match result screens.
 */
public enum RankTier {
	COPPER_I("Copper I", 0xFFC8754A, Items.COPPER_INGOT, 0),
	COPPER_II("Copper II", 0xFFC8754A, Items.COPPER_INGOT, 700),
	COPPER_III("Copper III", 0xFFC8754A, Items.COPPER_INGOT, 775),
	IRON_I("Iron I", 0xFFC8CDD3, Items.IRON_INGOT, 850),
	IRON_II("Iron II", 0xFFC8CDD3, Items.IRON_INGOT, 925),
	IRON_III("Iron III", 0xFFC8CDD3, Items.IRON_INGOT, 1000),
	GOLD_I("Gold I", 0xFFF2C94C, Items.GOLD_INGOT, 1075),
	GOLD_II("Gold II", 0xFFF2C94C, Items.GOLD_INGOT, 1150),
	GOLD_III("Gold III", 0xFFF2C94C, Items.GOLD_INGOT, 1225),
	EMERALD_I("Emerald I", 0xFF33D17A, Items.EMERALD, 1300),
	EMERALD_II("Emerald II", 0xFF33D17A, Items.EMERALD, 1400),
	DIAMOND_I("Diamond I", 0xFF4DD8FF, Items.DIAMOND, 1500),
	DIAMOND_II("Diamond II", 0xFF4DD8FF, Items.DIAMOND, 1625),
	NETHERITE("Netherite", 0xFFA78BFA, Items.NETHERITE_INGOT, 1750);

	private final String displayName;
	private final int color;
	private final Item iconItem;
	private final int minElo;

	RankTier(String displayName, int color, Item iconItem, int minElo) {
		this.displayName = displayName;
		this.color = color;
		this.iconItem = iconItem;
		this.minElo = minElo;
	}

	public static RankTier fromElo(int elo) {
		RankTier[] tiers = values();
		for (int i = tiers.length - 1; i >= 0; i--) {
			if (elo >= tiers[i].minElo) {
				return tiers[i];
			}
		}
		return COPPER_I;
	}

	public String displayName() {
		return displayName;
	}

	public int color() {
		return color;
	}

	public Item iconItem() {
		return iconItem;
	}

	public int minElo() {
		return minElo;
	}

	/** Next tier, or {@code null} for the top {@link #NETHERITE} tier. */
	public RankTier nextTier() {
		RankTier[] tiers = values();
		int next = ordinal() + 1;
		return next < tiers.length ? tiers[next] : null;
	}

	/** Progress (0.0..1.0) from this tier's floor to the next tier. */
	public float progressToNext(int elo) {
		RankTier next = nextTier();
		if (next == null) {
			return 1.0F;
		}
		int span = next.minElo - minElo;
		if (span <= 0) {
			return 1.0F;
		}
		float progress = (elo - minElo) / (float) span;
		return Math.max(0.0F, Math.min(1.0F, progress));
	}

	/** Draws this tier's vanilla item icon scaled to {@code size} GUI pixels. */
	public void drawIcon(GuiGraphics graphics, int x, int y, int size) {
		if (size <= 0) {
			return;
		}
		float scale = size / 16.0F;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate((float) x, (float) y);
		pose.scale(scale, scale);
		graphics.renderItem(new ItemStack(iconItem), 0, 0);
		pose.popMatrix();
	}
}
