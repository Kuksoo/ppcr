package net.project.ranked.client.gui;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.project.ranked.client.model.WsModels;
import net.project.ranked.client.network.ApiClient;
import net.project.ranked.client.state.DuelSession;

/**
 * Animated top-right incoming friend request toast shared by menu screens.
 * Slides in from the right over 250 ms and slides back out when accepted,
 * declined or dismissed.
 */
public final class FriendRequestToastOverlay {
	private static final int TOAST_WIDTH = 240;
	private static final int TOAST_HEIGHT = 66;
	private static final int MARGIN = 10;
	private static final long ANIMATION_MS = 250L;

	private static WsModels.IncomingFriendRequest activeRequest;
	private static WsModels.IncomingFriendRequest closingRequest;
	private static long showStartedAtMs;
	private static long hideStartedAtMs;
	private static int lastLayoutHeight = TOAST_HEIGHT;

	private FriendRequestToastOverlay() {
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
		WsModels.IncomingFriendRequest request = syncState(session);
		if (request == null) {
			return;
		}
		long now = System.currentTimeMillis();
		boolean closing = activeRequest == null && closingRequest != null;
		int width = toastWidth(screenWidth);
		List<String> lines = wrap(font, messageFor(request), Math.max(40, width - 20));
		Layout layout = computeLayout(font, screenWidth, now, closing, lines.size());
		if (layout == null) {
			return;
		}
		lastLayoutHeight = layout.height;

		// Soft drop shadow + dark card, matching the duel invite toast style.
		graphics.fill(layout.x + 2, layout.y + 2, layout.x + layout.width + 2,
				layout.y + layout.height + 2, 0x55000000);
		graphics.fill(layout.x, layout.y, layout.x + layout.width, layout.y + layout.height, 0xEE11151E);
		graphics.renderOutline(layout.x, layout.y, layout.width, layout.height, DuelTheme.GOLD);
		graphics.fill(layout.x, layout.y, layout.x + 2, layout.y + layout.height, DuelTheme.GREEN);

		int textX = layout.x + 10;
		int textY = layout.y + 8;
		for (int i = 0; i < lines.size(); i++) {
			graphics.drawString(font, lines.get(i), textX, textY + i * 10, DuelTheme.TEXT, false);
		}

		boolean acceptHovered = !closing && inRect(mouseX, mouseY, layout.acceptX, layout.acceptY,
				layout.acceptWidth, layout.acceptHeight);
		boolean closeHovered = !closing && inRect(mouseX, mouseY, layout.closeX, layout.closeY,
				layout.closeWidth, layout.closeHeight);
		drawButton(graphics, font, layout.acceptX, layout.acceptY, layout.acceptWidth,
				layout.acceptHeight, "[ Принять ]", DuelTheme.GREEN, acceptHovered, closing);
		drawButton(graphics, font, layout.closeX, layout.closeY, layout.closeWidth,
				layout.closeHeight, "[ ✕ ]", DuelTheme.RED, closeHovered, closing);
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
		WsModels.IncomingFriendRequest request = syncState(session);
		if (request == null || activeRequest == null || font == null) {
			return false;
		}
		int width = toastWidth(screenWidth);
		List<String> lines = wrap(font, messageFor(activeRequest), Math.max(40, width - 20));
		Layout layout = computeLayout(font, screenWidth, System.currentTimeMillis(), false, lines.size());
		if (layout == null) {
			return false;
		}
		if (inRect(mouseX, mouseY, layout.acceptX, layout.acceptY,
				layout.acceptWidth, layout.acceptHeight)) {
			acceptRequest(session, activeRequest);
			return true;
		}
		if (inRect(mouseX, mouseY, layout.closeX, layout.closeY,
				layout.closeWidth, layout.closeHeight)) {
			declineRequest(session, activeRequest);
			return true;
		}
		return inRect(mouseX, mouseY, layout.x, layout.y, layout.width, layout.height);
	}

	/** Reports whether the friend request toast currently occupies its slot. */
	public static boolean isShowing() {
		return activeRequest != null || closingRequest != null;
	}

	/** Vertical space consumed by a visible friend request toast plus gap. */
	public static int slotHeight() {
		return Math.max(TOAST_HEIGHT, lastLayoutHeight) + MARGIN;
	}

	/** Resets overlay animation state (used when a session is replaced). */
	public static void reset() {
		activeRequest = null;
		closingRequest = null;
		showStartedAtMs = 0L;
		hideStartedAtMs = 0L;
		lastLayoutHeight = TOAST_HEIGHT;
	}

	private static void acceptRequest(DuelSession session, WsModels.IncomingFriendRequest request) {
		if (session == null || request == null || request.senderUuid == null
				|| request.senderUuid.isBlank()) {
			return;
		}
		String uuid = request.senderUuid;
		session.clearIncomingFriendRequest(uuid);
		session.acceptFriendRequest(uuid).whenComplete((response, throwable) -> {
			if (throwable != null) {
				session.showTransientNotice(describeError(throwable, "Не удалось принять заявку"), true);
			} else {
				session.showTransientNotice("Заявка принята", false);
			}
		});
	}

	private static void declineRequest(DuelSession session, WsModels.IncomingFriendRequest request) {
		if (session == null || request == null || request.senderUuid == null
				|| request.senderUuid.isBlank()) {
			return;
		}
		String uuid = request.senderUuid;
		session.clearIncomingFriendRequest(uuid);
		if (!session.isAuthenticated()) {
			return;
		}
		session.declineFriendRequest(uuid).whenComplete((response, throwable) -> {
			if (throwable != null) {
				session.showTransientNotice(describeError(throwable, "Не удалось отклонить заявку"), true);
			}
		});
	}

	private static WsModels.IncomingFriendRequest syncState(DuelSession session) {
		long now = System.currentTimeMillis();
		WsModels.IncomingFriendRequest current = session == null ? null : session.getIncomingFriendRequest();
		if (current != null) {
			if (activeRequest == null || !sameRequest(activeRequest, current)) {
				activeRequest = current;
				showStartedAtMs = now;
				closingRequest = null;
				hideStartedAtMs = 0L;
			} else {
				activeRequest = current;
			}
		} else if (activeRequest != null) {
			closingRequest = activeRequest;
			hideStartedAtMs = now;
			activeRequest = null;
		}
		if (closingRequest != null && hideStartedAtMs > 0L && now - hideStartedAtMs >= ANIMATION_MS) {
			closingRequest = null;
			hideStartedAtMs = 0L;
		}
		if (activeRequest != null) {
			return activeRequest;
		}
		return closingRequest;
	}

	private static boolean sameRequest(WsModels.IncomingFriendRequest first,
			WsModels.IncomingFriendRequest second) {
		if (first == null || second == null || first.senderUuid == null || second.senderUuid == null) {
			return false;
		}
		return first.senderUuid.equalsIgnoreCase(second.senderUuid)
				&& first.startedAtMs == second.startedAtMs;
	}

	private static String messageFor(WsModels.IncomingFriendRequest request) {
		String username = request == null || request.senderUsername == null
				|| request.senderUsername.isBlank()
				? "неизвестный"
				: request.senderUsername.trim();
		return "Игрок " + username + " хочет добавить вас в друзья!";
	}

	private static List<String> wrap(Font font, String text, int maxWidth) {
		List<String> lines = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		for (String word : text.split(" ")) {
			String candidate = current.length() == 0 ? word : current + " " + word;
			if (current.length() == 0 || font.width(candidate) <= maxWidth) {
				current = new StringBuilder(candidate);
			} else {
				lines.add(current.toString());
				current = new StringBuilder(word);
			}
		}
		if (current.length() > 0) {
			lines.add(current.toString());
		}
		if (lines.isEmpty()) {
			lines.add("");
		}
		return lines;
	}

	private static Layout computeLayout(Font font, int screenWidth, long now, boolean closing,
			int lineCount) {
		WsModels.IncomingFriendRequest request = closing ? closingRequest : activeRequest;
		if (request == null) {
			return null;
		}
		int width = toastWidth(screenWidth);
		int buttonHeight = 18;
		int buttonY = Math.max(28, 8 + lineCount * 10 + 4);
		int height = Math.max(TOAST_HEIGHT, buttonY + buttonHeight + 8);
		int targetX = screenWidth - width - MARGIN;
		int x;
		if (closing) {
			float progress = clamp01((now - hideStartedAtMs) / (float) ANIMATION_MS);
			float eased = progress * progress * progress;
			x = Math.round(targetX + (screenWidth - targetX) * eased);
		} else {
			float progress = clamp01((now - showStartedAtMs) / (float) ANIMATION_MS);
			float eased = 1.0F - (float) Math.pow(1.0F - progress, 3.0);
			x = Math.round(screenWidth + (targetX - screenWidth) * eased);
		}
		int y = MARGIN;
		if (DuelInviteToastOverlay.isShowing()) {
			y += DuelInviteToastOverlay.slotHeight();
		}

		int buttonX = x + 10;
		int maxRight = x + width - 10;
		int acceptWidth = Math.max(64, Math.min(110, font.width("[ Принять ]") + 18));
		int closeWidth = Math.max(28, Math.min(60, font.width("[ ✕ ]") + 12));
		int overflow = buttonX + acceptWidth + 6 + closeWidth - maxRight;
		if (overflow > 0) {
			closeWidth = Math.max(24, closeWidth - overflow);
			overflow = buttonX + acceptWidth + 6 + closeWidth - maxRight;
			if (overflow > 0) {
				acceptWidth = Math.max(50, acceptWidth - overflow);
			}
		}
		int closeX = buttonX + acceptWidth + 6;
		return new Layout(x, y, width, height,
				buttonX, y + buttonY, acceptWidth, buttonHeight,
				closeX, y + buttonY, closeWidth, buttonHeight);
	}

	private static int toastWidth(int screenWidth) {
		return Math.min(TOAST_WIDTH, Math.max(140, screenWidth - 20));
	}

	private static void drawButton(GuiGraphics graphics, Font font, int x, int y, int width, int height,
			String label, int color, boolean hovered, boolean disabled) {
		int border = disabled ? DuelTheme.MUTED : color;
		int fill = ((hovered ? 0x66 : 0x33) << 24) | (color & 0x00FFFFFF);
		graphics.fill(x, y, x + width, y + height, fill);
		graphics.renderOutline(x, y, width, height, border);
		int textColor = disabled ? DuelTheme.MUTED : (hovered ? DuelTheme.WHITE : color);
		graphics.drawCenteredString(font, label, x + width / 2, y + Math.max(0, (height - 8) / 2), textColor);
	}

	private static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	private static boolean inRect(double mx, double my, int x, int y, int width, int height) {
		return mx >= x && mx < x + width && my >= y && my < y + height;
	}

	private static String describeError(Throwable failure, String fallback) {
		Throwable cause = ApiClient.unwrap(failure);
		String message = cause == null ? null : cause.getMessage();
		return message == null || message.isBlank() ? fallback : message;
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
		final int closeX;
		final int closeY;
		final int closeWidth;
		final int closeHeight;

		Layout(int x, int y, int width, int height,
				int acceptX, int acceptY, int acceptWidth, int acceptHeight,
				int closeX, int closeY, int closeWidth, int closeHeight) {
			this.x = x;
			this.y = y;
			this.width = width;
			this.height = height;
			this.acceptX = acceptX;
			this.acceptY = acceptY;
			this.acceptWidth = acceptWidth;
			this.acceptHeight = acceptHeight;
			this.closeX = closeX;
			this.closeY = closeY;
			this.closeWidth = closeWidth;
			this.closeHeight = closeHeight;
		}
	}
}
