package net.project.ranked.client.gui;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.project.ranked.client.config.ClientSettings;
import net.project.ranked.client.model.WsModels;
import net.project.ranked.client.state.DuelSession;

/**
 * Animated top-right incoming duel invite toasts shared by menu screens and
 * the in-game HUD. Multiple active invites are rendered as a vertical stack,
 * each card offset by its height plus a 6px gap, and slide in from the right
 * over 250 ms and slide back out when accepted, declined or expires.
 */
public final class DuelInviteToastOverlay {
	private static final int TOAST_WIDTH = 220;
	private static final int TOAST_HEIGHT = 65;
	private static final int MARGIN = 10;
	private static final int STACK_GAP = 6;
	private static final long ANIMATION_MS = 250L;

	private static final Map<String, ToastEntry> entries = new LinkedHashMap<>();

	private DuelInviteToastOverlay() {
	}

	public static void render(GuiGraphics graphics, Font font, Screen screen,
			int mouseX, int mouseY, DuelSession session) {
		render(graphics, font, screen == null ? 0 : screen.width, mouseX, mouseY, session);
	}

	public static void render(GuiGraphics graphics, Font font, int screenWidth,
			int mouseX, int mouseY, DuelSession session) {
		if (session == null || !session.shouldShowToastOverlay()) {
			reset();
			return;
		}
		syncState(session);
		if (entries.isEmpty()) {
			return;
		}
		playPendingSounds();
		long now = System.currentTimeMillis();
		int index = 0;
		for (ToastEntry entry : entries.values()) {
			WsModels.IncomingDuelInvite invite = entry.invite;
			if (invite == null) {
				index++;
				continue;
			}
			boolean closing = entry.isClosing();
			Layout layout = computeLayout(font, screenWidth, now, entry, index);
			if (layout == null) {
				index++;
				continue;
			}

			// Soft drop shadow + dark card.
			graphics.fill(layout.x + 2, layout.y + 2, layout.x + layout.width + 2,
					layout.y + layout.height + 2, 0x55000000);
			graphics.fill(layout.x, layout.y, layout.x + layout.width, layout.y + layout.height, 0xEE11151E);
			graphics.renderOutline(layout.x, layout.y, layout.width, layout.height, DuelTheme.GOLD);
			graphics.fill(layout.x, layout.y, layout.x + 2, layout.y + layout.height, DuelTheme.GREEN);

			Item icon = DuelTheme.kitIcon(invite.kitId);
			graphics.renderItem(new ItemStack(icon), layout.x + 10, layout.y + 9);

			String sender = invite.senderUsername == null || invite.senderUsername.isBlank()
					? "Игрок"
					: invite.senderUsername;
			UiWidgets.drawLeft(graphics, font, sender, layout.x + 34, layout.y + 8,
					layout.width - 44, DuelTheme.TEXT);
			String kitLabel = DuelTheme.kitLabel(invite.kitId);
			String subtitle = Boolean.TRUE.equals(invite.showHp)
					? "Вызов: " + kitLabel + " (ХП вкл.)"
					: "Вызов на дуэль (" + kitLabel + ")";
			UiWidgets.drawLeft(graphics, font, subtitle, layout.x + 34, layout.y + 20,
					layout.width - 44, DuelTheme.GOLD);

			boolean acceptHovered = !closing && inRect(mouseX, mouseY, layout.acceptX, layout.acceptY,
					layout.acceptWidth, layout.acceptHeight);
			boolean declineHovered = !closing && inRect(mouseX, mouseY, layout.declineX, layout.declineY,
					layout.declineWidth, layout.declineHeight);
			drawButton(graphics, font, layout.acceptX, layout.acceptY, layout.acceptWidth,
					layout.acceptHeight, "Принять", DuelTheme.GREEN, acceptHovered, closing);
			drawButton(graphics, font, layout.declineX, layout.declineY, layout.declineWidth,
					layout.declineHeight, "Отклонить", DuelTheme.RED, declineHovered, closing);

			long total = Math.max(1L, invite.deadlineMs - invite.startedAtMs);
			long remaining = Math.max(0L, invite.deadlineMs - now);
			float progress = Math.max(0.0F, Math.min(1.0F, remaining / (float) total));
			int barColor = progress > 0.25F ? DuelTheme.GREEN : DuelTheme.RED;
			UiWidgets.drawProgressBar(graphics, layout.x + 8, layout.y + layout.height - 9,
					layout.width - 16, 4, progress, barColor);
			index++;
		}
	}

	public static boolean mouseClicked(Screen screen, MouseButtonEvent event, DuelSession session) {
		if (event.button() != 0) {
			return false;
		}
		return mouseClicked(screen == null ? 0 : screen.width, screen == null ? null : screen.getFont(),
				event.x(), event.y(), event.button(), session);
	}

	public static boolean mouseClicked(int screenWidth, Font font, double mouseX, double mouseY,
			int button, DuelSession session) {
		if (button != 0) {
			return false;
		}
		if (session == null || !session.shouldShowToastOverlay()) {
			reset();
			return false;
		}
		syncState(session);
		if (entries.isEmpty() || font == null) {
			return false;
		}
		long now = System.currentTimeMillis();
		List<ToastEntry> ordered = new ArrayList<>(entries.values());
		for (int i = ordered.size() - 1; i >= 0; i--) {
			ToastEntry entry = ordered.get(i);
			if (entry.invite == null) {
				continue;
			}
			Layout layout = computeLayout(font, screenWidth, now, entry, i);
			if (layout == null) {
				continue;
			}
			if (!entry.isClosing()) {
				if (inRect(mouseX, mouseY, layout.acceptX, layout.acceptY,
						layout.acceptWidth, layout.acceptHeight)) {
					// On failure the session keeps the invite (and reports the error),
					// so the toast stays visible and the player can retry.
					session.acceptDuelInvite(entry.invite.inviteId);
					return true;
				}
				if (inRect(mouseX, mouseY, layout.declineX, layout.declineY,
						layout.declineWidth, layout.declineHeight)) {
					session.declineDuelInvite(entry.invite.inviteId);
					return true;
				}
			}
			if (inRect(mouseX, mouseY, layout.x, layout.y, layout.width, layout.height)) {
				return true;
			}
		}
		return false;
	}

	/** Reports whether at least one duel invite toast currently occupies space. */
	public static boolean isShowing() {
		return !entries.isEmpty();
	}

	/** Vertical space consumed by all visible duel invite toasts plus trailing gap. */
	public static int slotHeight() {
		int count = entries.size();
		if (count <= 0) {
			return 0;
		}
		return count * TOAST_HEIGHT + Math.max(0, count - 1) * STACK_GAP + MARGIN;
	}

	private static void playPendingSounds() {
		if (!ClientSettings.get().isSoundEnabled()) {
			for (ToastEntry entry : entries.values()) {
				if (entry.invite != null) {
					entry.invite.pendingSound = false;
				}
			}
			return;
		}
		Minecraft client = Minecraft.getInstance();
		for (ToastEntry entry : entries.values()) {
			if (entry.invite == null || entry.isClosing() || !entry.invite.pendingSound) {
				continue;
			}
			entry.invite.pendingSound = false;
			if (client != null && client.getSoundManager() != null) {
				client.getSoundManager().play(
						SimpleSoundInstance.forUI(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0F));
			}
		}
	}

	/** Resets overlay animation state (used when a session is replaced). */
	public static void reset() {
		entries.clear();
	}

	private static void syncState(DuelSession session) {
		long now = System.currentTimeMillis();
		List<WsModels.IncomingDuelInvite> current = session == null
				? List.of()
				: session.getIncomingDuelInvites();
		java.util.Set<String> currentIds = new java.util.HashSet<>();
		for (WsModels.IncomingDuelInvite invite : current) {
			if (invite == null || invite.inviteId == null || invite.inviteId.isBlank()) {
				continue;
			}
			String id = invite.inviteId.trim();
			currentIds.add(id);
			ToastEntry entry = entries.get(id);
			if (entry == null) {
				entries.put(id, new ToastEntry(id, invite, now));
			} else {
				entry.invite = invite;
				entry.hideStartedAtMs = 0L;
			}
		}
		Iterator<Map.Entry<String, ToastEntry>> iterator = entries.entrySet().iterator();
		while (iterator.hasNext()) {
			ToastEntry entry = iterator.next().getValue();
			if (currentIds.contains(entry.inviteId)) {
				continue;
			}
			if (entry.hideStartedAtMs == 0L) {
				entry.hideStartedAtMs = now;
			}
			if (now - entry.hideStartedAtMs >= ANIMATION_MS) {
				iterator.remove();
			}
		}
	}

	private static Layout computeLayout(Font font, int screenWidth, long now,
			ToastEntry entry, int slotIndex) {
		WsModels.IncomingDuelInvite invite = entry == null ? null : entry.invite;
		if (invite == null) {
			return null;
		}
		int width = Math.min(TOAST_WIDTH, Math.max(120, screenWidth - 20));
		int height = TOAST_HEIGHT;
		int targetX = screenWidth - width - MARGIN;
		int x;
		if (entry.isClosing()) {
			float progress = clamp01((now - entry.hideStartedAtMs) / (float) ANIMATION_MS);
			float eased = progress * progress * progress;
			x = Math.round(targetX + (screenWidth - targetX) * eased);
		} else {
			float progress = clamp01((now - entry.showStartedAtMs) / (float) ANIMATION_MS);
			float eased = 1.0F - (float) Math.pow(1.0F - progress, 3.0);
			x = Math.round(screenWidth + (targetX - screenWidth) * eased);
		}
		int y = MARGIN + slotIndex * (TOAST_HEIGHT + STACK_GAP);

		int buttonY = y + 34;
		int buttonHeight = 16;
		int buttonX = x + 34;
		int maxRight = x + width - 8;
		int acceptWidth = Math.max(50, Math.min(84, font.width("Принять") + 16));
		int declineWidth = Math.max(58, Math.min(96, font.width("Отклонить") + 14));
		int overflow = buttonX + acceptWidth + 4 + declineWidth - maxRight;
		if (overflow > 0) {
			declineWidth = Math.max(30, declineWidth - overflow);
		}
		int declineX = buttonX + acceptWidth + 4;
		return new Layout(x, y, width, height,
				buttonX, buttonY, acceptWidth, buttonHeight,
				declineX, buttonY, declineWidth, buttonHeight);
	}

	private static void drawButton(GuiGraphics graphics, Font font, int x, int y, int width, int height,
			String label, int color, boolean hovered, boolean disabled) {
		int border = disabled ? DuelTheme.MUTED : color;
		int fill = (hovered ? 0x66 : 0x33) << 24 | (color & 0x00FFFFFF);
		graphics.fill(x, y, x + width, y + height, fill);
		graphics.renderOutline(x, y, width, height, border);
		int textColor = disabled ? DuelTheme.MUTED : (hovered ? DuelTheme.WHITE : color);
		String fitted = UiWidgets.fit(font, label, Math.max(0, width - 4));
		int textX = x + Math.max(2, (width - font.width(fitted)) / 2);
		int textY = y + Math.max(0, (height - 8) / 2);
		graphics.drawString(font, fitted, textX, textY, textColor, false);
	}

	private static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	private static boolean inRect(double mx, double my, int x, int y, int width, int height) {
		return mx >= x && mx < x + width && my >= y && my < y + height;
	}

	private static final class ToastEntry {
		final String inviteId;
		WsModels.IncomingDuelInvite invite;
		final long showStartedAtMs;
		long hideStartedAtMs;

		ToastEntry(String inviteId, WsModels.IncomingDuelInvite invite, long showStartedAtMs) {
			this.inviteId = inviteId;
			this.invite = invite;
			this.showStartedAtMs = showStartedAtMs;
		}

		boolean isClosing() {
			return hideStartedAtMs > 0L;
		}
	}

	private static final class Layout {
		final int x;
		final int y;
		final int width;
		final int height;
		final int acceptX;
		final int acceptY;
		final int acceptWidth;
		final int acceptHeight;
		final int declineX;
		final int declineY;
		final int declineWidth;
		final int declineHeight;

		Layout(int x, int y, int width, int height,
				int acceptX, int acceptY, int acceptWidth, int acceptHeight,
				int declineX, int declineY, int declineWidth, int declineHeight) {
			this.x = x;
			this.y = y;
			this.width = width;
			this.height = height;
			this.acceptX = acceptX;
			this.acceptY = acceptY;
			this.acceptWidth = acceptWidth;
			this.acceptHeight = acceptHeight;
			this.declineX = declineX;
			this.declineY = declineY;
			this.declineWidth = declineWidth;
			this.declineHeight = declineHeight;
		}
	}
}
