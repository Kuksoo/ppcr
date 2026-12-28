package net.project.ranked.client.gui;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.project.ranked.client.state.DuelSession;

/**
 * Compact top-right system toasts for action errors, warnings and success
 * notices. They are intentionally lighter than the duel invite / friend
 * request cards, wrap long text at native 1.0 scale and stack up to four at a
 * time, gracefully fading out older entries.
 */
public final class SystemToastOverlay {
	public enum Kind {
		ERROR(DuelTheme.RED),
		WARNING(DuelTheme.YELLOW),
		SUCCESS(DuelTheme.GREEN);

		final int accent;

		Kind(int accent) {
			this.accent = accent;
		}
	}

	private static final int TOAST_WIDTH = 228;
	private static final int MARGIN = 10;
	private static final int STACK_GAP = 4;
	private static final int MAX_VISIBLE = 4;
	private static final long LIFETIME_MS = 3500L;
	private static final long ENTER_MS = 200L;
	private static final long EXIT_MS = 260L;
	private static final int STRIPE_WIDTH = 3;
	private static final int PADDING_X = 10;
	private static final int PADDING_Y = 6;
	private static final int LINE_HEIGHT = 10;

	private static final Object LOCK = new Object();
	private static final List<Entry> entries = new ArrayList<>();
	private static long lastRenderAtMs;
	private static boolean hasLastRender;

	private SystemToastOverlay() {
	}

	/** Queues a compact system toast. Safe to call from any thread. */
	public static void show(String message, Kind kind) {
		if (message == null || message.isBlank()) {
			return;
		}
		String text = message.trim();
		Kind safeKind = kind == null ? Kind.SUCCESS : kind;
		long now = System.currentTimeMillis();
		synchronized (LOCK) {
			updateExpirations(now);
			// Collapse repeated identical notices (for example a double-clicked
			// action) into the existing toast instead of flooding the stack.
			for (Entry entry : entries) {
				if (entry.isLive(now) && entry.kind == safeKind && entry.text.equals(text)) {
					entry.expiresAtMs = now + LIFETIME_MS;
					return;
				}
			}
			int liveCount = 0;
			Entry oldestLive = null;
			for (Entry entry : entries) {
				if (entry.isLive(now)) {
					liveCount++;
					if (oldestLive == null) {
						oldestLive = entry;
					}
				}
			}
			if (liveCount >= MAX_VISIBLE && oldestLive != null) {
				oldestLive.exitStartedAtMs = now;
				oldestLive.pushedOut = true;
			}
			entries.add(new Entry(text, safeKind, now));
		}
	}

	/** Advances expiry/fade timers while no screen is rendering toasts. */
	public static void tick() {
		long now = System.currentTimeMillis();
		synchronized (LOCK) {
			updateExpirations(now);
		}
	}

	/** Clears all pending system toasts. */
	public static void reset() {
		synchronized (LOCK) {
			entries.clear();
			lastRenderAtMs = 0L;
			hasLastRender = false;
		}
	}

	public static void render(GuiGraphics graphics, Font font, Screen screen, int mouseX, int mouseY,
			DuelSession session) {
		render(graphics, font, screen == null ? 0 : screen.width, mouseX, mouseY, session);
	}

	public static void render(GuiGraphics graphics, Font font, int screenWidth, int mouseX, int mouseY,
			DuelSession session) {
		if (graphics == null || font == null || screenWidth <= 0) {
			return;
		}
		long now = System.currentTimeMillis();
		List<Entry> snapshot;
		long elapsedMs;
		synchronized (LOCK) {
			updateExpirations(now);
			elapsedMs = hasLastRender ? Math.max(0L, Math.min(100L, now - lastRenderAtMs)) : 16L;
			lastRenderAtMs = now;
			hasLastRender = true;
			if (entries.isEmpty()) {
				return;
			}
			snapshot = new ArrayList<>(entries);
		}

		int width = Math.max(120, Math.min(TOAST_WIDTH, screenWidth - MARGIN * 2));
		int textWidth = Math.max(40, width - STRIPE_WIDTH - PADDING_X * 2);
		int targetX = screenWidth - width - MARGIN;
		int startY = MARGIN;
		if (DuelInviteToastOverlay.isShowing()) {
			startY += DuelInviteToastOverlay.slotHeight();
		}
		if (FriendRequestToastOverlay.isShowing()) {
			startY += FriendRequestToastOverlay.slotHeight();
		}

		float smoothing = (float) (1.0 - Math.exp(-elapsedMs / 70.0));
		int cursorY = startY;
		int pushedOutIndex = 0;
		for (Entry entry : snapshot) {
			List<String> lines = wrap(font, entry.text, textWidth);
			int height = PADDING_Y * 2 + Math.max(1, lines.size()) * LINE_HEIGHT - 2;
			boolean exiting = entry.exitStartedAtMs > 0L;
			int targetY;
			if (!exiting) {
				targetY = cursorY;
				cursorY += height + STACK_GAP;
			} else if (entry.pushedOut) {
				targetY = startY - height - STACK_GAP - pushedOutIndex * (height + STACK_GAP);
				pushedOutIndex++;
			} else {
				targetY = entry.lastTargetY >= 0 ? entry.lastTargetY : cursorY;
			}
			entry.lastTargetY = targetY;
			if (entry.displayY < 0 || entry.justAdded) {
				entry.displayY = targetY;
				entry.justAdded = false;
			} else {
				entry.displayY += (targetY - entry.displayY) * smoothing;
			}

			float enterProgress = clamp01((now - entry.createdAtMs) / (float) ENTER_MS);
			float enterEase = 1.0F - (float) Math.pow(1.0F - enterProgress, 3.0);
			int x = Math.round(screenWidth + (targetX - screenWidth) * enterEase);
			int y = Math.round(entry.displayY);
			float alpha = enterProgress;
			if (exiting) {
				float exitProgress = clamp01((now - entry.exitStartedAtMs) / (float) EXIT_MS);
				alpha *= 1.0F - exitProgress;
			}
			if (alpha <= 0.01F) {
				continue;
			}
			drawToast(graphics, font, x, y, width, height, lines, entry.kind, alpha);
		}
	}

	private static void drawToast(GuiGraphics graphics, Font font, int x, int y, int width, int height,
			List<String> lines, Kind kind, float alpha) {
		int accent = kind.accent;
		// Soft drop shadow + dark card, slightly more compact than invite cards.
		graphics.fill(x + 2, y + 2, x + width + 2, y + height + 2, withAlpha(0x55000000, alpha));
		graphics.fill(x, y, x + width, y + height, withAlpha(0xEE11151E, alpha));

		int border = withAlpha(accent, alpha);
		graphics.fill(x, y, x + width, y + 1, border);
		graphics.fill(x, y + height - 1, x + width, y + height, border);
		graphics.fill(x, y, x + 1, y + height, border);
		graphics.fill(x + width - 1, y, x + width, y + height, border);
		// Semantic left stripe.
		graphics.fill(x, y, x + STRIPE_WIDTH, y + height, border);

		int textX = x + STRIPE_WIDTH + PADDING_X;
		int textY = y + PADDING_Y;
		int textColor = withAlpha(DuelTheme.TEXT, alpha);
		for (int i = 0; i < lines.size(); i++) {
			graphics.drawString(font, lines.get(i), textX, textY + i * LINE_HEIGHT, textColor, false);
		}
	}

	private static List<String> wrap(Font font, String text, int maxWidth) {
		List<String> lines = new ArrayList<>();
		if (text == null || text.isBlank()) {
			lines.add("");
			return lines;
		}
		String[] words = text.trim().split("\\s+");
		StringBuilder current = new StringBuilder();
		for (String word : words) {
			if (word.isEmpty()) {
				continue;
			}
			if (current.length() == 0) {
				appendWord(font, lines, current, word, maxWidth);
			} else if (font.width(current + " " + word) <= maxWidth) {
				current.append(' ').append(word);
			} else {
				lines.add(current.toString());
				current.setLength(0);
				appendWord(font, lines, current, word, maxWidth);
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

	private static void appendWord(Font font, List<String> lines, StringBuilder current, String word,
			int maxWidth) {
		String remaining = word;
		while (font.width(remaining) > maxWidth) {
			String part = font.plainSubstrByWidth(remaining, maxWidth);
			if (part.isEmpty()) {
				break;
			}
			lines.add(part);
			remaining = remaining.substring(part.length());
		}
		current.append(remaining);
	}

	private static void updateExpirations(long now) {
		Iterator<Entry> iterator = entries.iterator();
		while (iterator.hasNext()) {
			Entry entry = iterator.next();
			if (entry.exitStartedAtMs == 0L && now >= entry.expiresAtMs) {
				entry.exitStartedAtMs = now;
				entry.pushedOut = false;
			}
			if (entry.exitStartedAtMs > 0L && now - entry.exitStartedAtMs >= EXIT_MS) {
				iterator.remove();
			}
		}
	}

	private static int withAlpha(int color, float alpha) {
		int baseAlpha = (color >>> 24) & 0xFF;
		int scaled = (int) Math.round(baseAlpha * clamp01(alpha));
		return (scaled << 24) | (color & 0x00FFFFFF);
	}

	private static float clamp01(float value) {
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	private static final class Entry {
		final String text;
		final Kind kind;
		final long createdAtMs;
		long expiresAtMs;
		long exitStartedAtMs;
		boolean pushedOut;
		float displayY = -1.0F;
		int lastTargetY = -1;
		boolean justAdded = true;

		Entry(String text, Kind kind, long createdAtMs) {
			this.text = text;
			this.kind = kind;
			this.createdAtMs = createdAtMs;
			this.expiresAtMs = createdAtMs + LIFETIME_MS;
		}

		boolean isLive(long now) {
			return exitStartedAtMs == 0L && now < expiresAtMs;
		}
	}
}
