package net.project.ranked.client.gui;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.network.ApiClient;
import net.project.ranked.client.state.DuelSession;
import net.project.ranked.client.util.TimeUtil;

/**
 * Reusable match history table with kit filter, hover highlight, pagination
 * and click-through to match details. Used by {@link MatchHistoryScreen} and
 * embedded into the "История матчей" tab of {@link ProfileScreen}.
 */
final class MatchHistoryPanel {
	private static final int MAX_PAGE_SIZE = 10;
	private static final int FETCH_LIMIT = 50;
	private static final int ROW_HEIGHT = 12;
	private static final String[] FILTER_KEYS = {null, "sword", "uhc", "axe"};
	private static final String[] FILTER_LABELS = {"Все", "Sword", "UHC", "Axe"};

	private final DuelSession session;
	private final Screen parent;

	private String kitFilter;
	private int page = 1;
	private int pageSize = MAX_PAGE_SIZE;
	private volatile RestModels.MatchHistoryResponse data;
	private volatile String error;
	private volatile boolean loading;
	private volatile boolean authWait;
	private volatile boolean requestedOnce;
	private int requestSeq;

	private int x;
	private int y;
	private int w;
	private int h;
	private int filtersY;
	private int headerY;
	private int separatorY;
	private int rowsTop;
	private int footerY;
	private int[] columns;
	private final int[] filterX = new int[FILTER_KEYS.length];
	private final int[] filterW = new int[FILTER_KEYS.length];
	private static final int FILTER_HEIGHT = 18;
	private static final int PAGE_BUTTON_SIZE = 18;
	private int prevX;
	private int nextX;

	MatchHistoryPanel(DuelSession session, Screen parent) {
		this.session = session;
		this.parent = parent;
	}

	void setBounds(int x, int y, int w, int h) {
		this.x = x;
		this.y = y;
		this.w = Math.max(40, w);
		this.h = Math.max(20, h);
		this.filtersY = y;
		this.headerY = filtersY + 22;
		this.separatorY = headerY + 11;
		this.rowsTop = separatorY + 3;
		this.footerY = y + this.h - PAGE_BUTTON_SIZE;

		int availableRows = Math.max(1, (footerY - 4 - rowsTop) / ROW_HEIGHT);
		pageSize = Math.max(1, Math.min(MAX_PAGE_SIZE, availableRows));
		columns = UiWidgets.tableColumns(this.x, this.w, 48, 42, 78, 40, 38, 54);

		int gap = 4;
		int total = Math.min(340, this.w);
		int tabWidth = Math.max(20, (total - gap * (FILTER_KEYS.length - 1)) / FILTER_KEYS.length);
		int used = tabWidth * FILTER_KEYS.length + gap * (FILTER_KEYS.length - 1);
		int start = this.x + Math.max(0, (this.w - used) / 2);
		for (int i = 0; i < FILTER_KEYS.length; i++) {
			filterX[i] = start + i * (tabWidth + gap);
			filterW[i] = tabWidth;
		}

		prevX = this.x;
		nextX = this.x + this.w - PAGE_BUTTON_SIZE;
	}

	void ensureLoaded() {
		synchronized (this) {
			if (requestedOnce) {
				return;
			}
		}
		load();
	}

	void refresh() {
		load();
	}

	void tick(boolean active) {
		if (!active) {
			return;
		}
		synchronized (this) {
			if (!requestedOnce && !loading) {
				load();
			}
		}
		if (authWait && !loading && session.isAuthenticated()) {
			authWait = false;
			load();
		}
	}

	private void selectFilter(String kit) {
		if (Objects.equals(kit, kitFilter)) {
			return;
		}
		kitFilter = kit;
		page = 1;
		data = null;
		load();
	}

	private void load() {
		synchronized (this) {
			requestedOnce = true;
			String token = session.getJwt();
			if (token == null || token.isBlank()) {
				loading = false;
				requestSeq++;
				error = session.isAuthInProgress() ? "Авторизация..." : "Требуется авторизация";
				authWait = true;
				session.ensureAuthenticatedAsync();
				return;
			}
			authWait = false;
			loading = true;
			error = null;
			int seq = ++requestSeq;
			String requestedKit = kitFilter;
			session.fetchMatchHistoryAsync(requestedKit, FETCH_LIMIT)
					.whenComplete((response, throwable) -> {
						synchronized (this) {
							if (seq != requestSeq) {
								return;
							}
							loading = false;
							if (throwable != null) {
								Throwable cause = ApiClient.unwrap(throwable);
								data = null;
								error = cause.getMessage() == null || cause.getMessage().isBlank()
										? "Ошибка загрузки истории"
										: cause.getMessage();
								session.showSystemToast(error, SystemToastOverlay.Kind.ERROR);
							} else {
								data = response;
								error = null;
								int pages = pageCount(response);
								if (page > pages) {
									page = pages;
								}
								if (page < 1) {
									page = 1;
								}
							}
						}
					});
		}
	}

	boolean mouseClicked(MouseButtonEvent event) {
		if (event.button() != 0) {
			return false;
		}
		for (int i = 0; i < FILTER_KEYS.length; i++) {
			if (inRect(event.x(), event.y(), filterX[i], filtersY, filterW[i], FILTER_HEIGHT)) {
				selectFilter(FILTER_KEYS[i]);
				return true;
			}
		}
		if (inRect(event.x(), event.y(), prevX, footerY, PAGE_BUTTON_SIZE, PAGE_BUTTON_SIZE)) {
			if (page > 1) {
				page--;
			}
			return true;
		}
		RestModels.MatchHistoryResponse snapshot = data;
		if (inRect(event.x(), event.y(), nextX, footerY, PAGE_BUTTON_SIZE, PAGE_BUTTON_SIZE)) {
			if (page < pageCount(snapshot)) {
				page++;
			}
			return true;
		}
		int index = rowIndexAt(event.x(), event.y());
		if (index >= 0 && snapshot != null && snapshot.matches != null
				&& index < snapshot.matches.size()) {
			RestModels.MatchHistoryEntry match = snapshot.matches.get(index);
			if (match != null && match.matchId != null && !match.matchId.isBlank()) {
				Minecraft mc = Minecraft.getInstance();
				if (mc != null) {
					mc.setScreen(new MatchDetailsScreen(session, match.matchId, parent));
					return true;
				}
			}
		}
		return false;
	}

	void render(GuiGraphics graphics, Font font, int mouseX, int mouseY) {
		int cx = x + w / 2;

		// Kit filter tabs
		for (int i = 0; i < FILTER_KEYS.length; i++) {
			boolean selected = Objects.equals(kitFilter, FILTER_KEYS[i]);
			boolean hovered = inRect(mouseX, mouseY, filterX[i], filtersY, filterW[i], FILTER_HEIGHT);
			String label = FILTER_LABELS[i];
			Item icon = i == 0 ? null : DuelTheme.kitIcon(FILTER_KEYS[i]);
			drawFilterButton(graphics, font, filterX[i], filtersY, filterW[i], FILTER_HEIGHT,
					label, icon, selected, hovered);
		}

		RestModels.MatchHistoryResponse snapshot = data;
		boolean hasMatches = snapshot != null && snapshot.matches != null && !snapshot.matches.isEmpty();
		int total = hasMatches ? snapshot.matches.size() : 0;
		int pages = pageCount(snapshot);
		int currentPage = Math.max(1, Math.min(page, pages));
		int startIndex = (currentPage - 1) * pageSize;
		int endIndex = Math.min(startIndex + pageSize, total);

		// Table header
		int[] c = columns;
		graphics.drawString(font, "Итог", c[0] + 2, headerY, DuelTheme.MUTED, false);
		graphics.drawString(font, "Кит", c[1], headerY, DuelTheme.MUTED, false);
		graphics.drawString(font, "Соперник", c[2], headerY, DuelTheme.MUTED, false);
		UiWidgets.drawRight(graphics, font, "ELO", c[4] - 4, headerY, c[4] - c[3], DuelTheme.MUTED);
		UiWidgets.drawRight(graphics, font, "Длит.", c[5] - 4, headerY, c[5] - c[4], DuelTheme.MUTED);
		UiWidgets.drawRight(graphics, font, "Дата", c[6] - 4, headerY, c[6] - c[5], DuelTheme.MUTED);
		UiWidgets.drawSeparator(graphics, x, separatorY, w);

		int hoverIndex = rowIndexAt(mouseX, mouseY);
		if (hasMatches) {
			List<RestModels.MatchHistoryEntry> matches = snapshot.matches;
			for (int i = startIndex; i < endIndex; i++) {
				RestModels.MatchHistoryEntry match = matches.get(i);
				if (match == null) {
					continue;
				}
				int row = i - startIndex;
				int rowTop = rowsTop + row * ROW_HEIGHT;
				int textY = rowTop + 2;
				UiWidgets.drawRowBackground(graphics, x, rowTop, w, ROW_HEIGHT, row, i == hoverIndex);

				String result = match.result == null ? "" : match.result.toUpperCase(Locale.ROOT);
				String badge;
				int badgeColor;
				switch (result) {
					case "WIN" -> {
						badge = "WIN";
						badgeColor = DuelTheme.GREEN;
					}
					case "LOSS" -> {
						badge = "LOSS";
						badgeColor = DuelTheme.RED;
					}
					default -> {
						badge = "—";
						badgeColor = DuelTheme.MUTED;
					}
				}
				DuelTheme.drawBadge(graphics, font, c[0] + 2, rowTop, badge, badgeColor);

				UiWidgets.drawLeft(graphics, font, DuelTheme.kitLabel(match.kitId), c[1], textY,
						c[2] - c[1] - 4, Boolean.FALSE.equals(match.isRanked) ? DuelTheme.MUTED : DuelTheme.TEXT);
				String opponent = match.opponent != null && match.opponent.username != null
						? match.opponent.username
						: "—";
				UiWidgets.drawLeft(graphics, font, opponent, c[2], textY, c[3] - c[2] - 4, DuelTheme.TEXT);

				Integer change = match.eloChange;
				String eloText;
				int eloColor;
				if (Boolean.FALSE.equals(match.isRanked)) {
					eloText = "—";
					eloColor = DuelTheme.MUTED;
				} else if (change == null) {
					eloText = "—";
					eloColor = DuelTheme.MUTED;
				} else if (change > 0) {
					eloText = TimeUtil.formatSigned(change);
					eloColor = DuelTheme.GREEN;
				} else if (change < 0) {
					eloText = TimeUtil.formatSigned(change);
					eloColor = DuelTheme.RED;
				} else {
					eloText = "0";
					eloColor = DuelTheme.MUTED;
				}
				UiWidgets.drawRight(graphics, font, eloText, c[4] - 4, textY, c[4] - c[3] - 4, eloColor);

				String duration = match.durationSeconds == null
						? "—"
						: TimeUtil.formatDuration(match.durationSeconds);
				UiWidgets.drawRight(graphics, font, duration, c[5] - 4, textY, c[5] - c[4] - 4, DuelTheme.MUTED);

				String timestamp = match.endedAt != null ? match.endedAt : match.startedAt;
				String date = formatShortDate(timestamp);
				int dateWidth = c[6] - c[5] - 4;
				if (font.width(date) > dateWidth) {
					date = formatDayMonth(timestamp);
				}
				UiWidgets.drawRight(graphics, font, date, c[6] - 4, textY, dateWidth, DuelTheme.MUTED);
			}

			drawPager(graphics, font, pages, currentPage, startIndex, endIndex, total, mouseX, mouseY);
		} else if (loading) {
			UiWidgets.drawCentered(graphics, font, "Загрузка...", cx, rowsTop + 36, w, DuelTheme.YELLOW);
		} else if (error != null) {
			UiWidgets.drawCentered(graphics, font, error, cx, rowsTop + 36, w, DuelTheme.RED);
		} else if (snapshot != null) {
			UiWidgets.drawCentered(graphics, font, "Матчей пока нет", cx, rowsTop + 36, w, DuelTheme.MUTED);
		} else {
			UiWidgets.drawCentered(graphics, font, "Загрузка...", cx, rowsTop + 36, w, DuelTheme.YELLOW);
		}
	}

	private void drawFilterButton(GuiGraphics graphics, Font font, int bx, int by, int bw, int bh,
			String label, Item icon, boolean selected, boolean hovered) {
		graphics.fill(bx, by, bx + bw, by + bh,
				hovered ? DuelTheme.ROW_HOVER : DuelTheme.PANEL_BG);
		graphics.renderOutline(bx, by, bw, bh,
				selected || hovered ? DuelTheme.GOLD : DuelTheme.BORDER);
		if (selected) {
			graphics.fill(bx + 1, by + 1, bx + bw - 1, by + bh - 1, 0x1AFFC83D);
		}
		int color = selected ? DuelTheme.GOLD : DuelTheme.TEXT;
		if (icon != null) {
			graphics.renderItem(new ItemStack(icon), bx + 4, by + Math.max(0, (bh - 16) / 2));
			String fitted = UiWidgets.fit(font, label, Math.max(0, bw - 24));
			graphics.drawString(font, fitted, bx + 22, by + Math.max(0, (bh - 8) / 2), color, false);
		} else {
			String fitted = UiWidgets.fit(font, label, Math.max(0, bw - 6));
			int textX = bx + Math.max(2, (bw - font.width(fitted)) / 2);
			graphics.drawString(font, fitted, textX, by + Math.max(0, (bh - 8) / 2), color, false);
		}
	}

	private void drawPager(GuiGraphics graphics, Font font, int pages, int currentPage,
			int startIndex, int endIndex, int total, int mouseX, int mouseY) {
		boolean prevEnabled = currentPage > 1;
		boolean nextEnabled = currentPage < pages;
		drawPagerButton(graphics, font, prevX, footerY, "<", prevEnabled,
				inRect(mouseX, mouseY, prevX, footerY, PAGE_BUTTON_SIZE, PAGE_BUTTON_SIZE));
		drawPagerButton(graphics, font, nextX, footerY, ">", nextEnabled,
				inRect(mouseX, mouseY, nextX, footerY, PAGE_BUTTON_SIZE, PAGE_BUTTON_SIZE));
		int areaLeft = prevX + PAGE_BUTTON_SIZE + 4;
		int areaRight = nextX - 4;
		int areaWidth = Math.max(0, areaRight - areaLeft);
		int centerX = areaLeft + areaWidth / 2;
		String label = "Стр. " + currentPage + " / " + pages
				+ "  ·  " + (startIndex + 1) + "–" + endIndex + " из " + total;
		UiWidgets.drawCentered(graphics, font, label, centerX, footerY + 5, areaWidth, DuelTheme.MUTED);
	}

	private void drawPagerButton(GuiGraphics graphics, Font font, int bx, int by, String label,
			boolean enabled, boolean hovered) {
		graphics.fill(bx, by, bx + PAGE_BUTTON_SIZE, by + PAGE_BUTTON_SIZE,
				hovered && enabled ? DuelTheme.ROW_HOVER : DuelTheme.PANEL_BG);
		graphics.renderOutline(bx, by, PAGE_BUTTON_SIZE, PAGE_BUTTON_SIZE,
				hovered && enabled ? DuelTheme.GOLD : DuelTheme.BORDER);
		graphics.drawCenteredString(font, label, bx + PAGE_BUTTON_SIZE / 2,
				by + Math.max(0, (PAGE_BUTTON_SIZE - 8) / 2),
				enabled ? (hovered ? DuelTheme.GOLD : DuelTheme.TEXT) : DuelTheme.MUTED);
	}

	private int rowIndexAt(double mouseX, double mouseY) {
		if (columns == null || mouseX < x || mouseX >= x + w) {
			return -1;
		}
		RestModels.MatchHistoryResponse snapshot = data;
		if (snapshot == null || snapshot.matches == null || snapshot.matches.isEmpty()) {
			return -1;
		}
		if (mouseY < rowsTop) {
			return -1;
		}
		int row = (int) Math.floor((mouseY - rowsTop) / ROW_HEIGHT);
		if (row < 0 || row >= pageSize) {
			return -1;
		}
		int pages = pageCount(snapshot);
		int currentPage = Math.max(1, Math.min(page, pages));
		int index = (currentPage - 1) * pageSize + row;
		if (index < 0 || index >= snapshot.matches.size()) {
			return -1;
		}
		return index;
	}

	private int pageCount(RestModels.MatchHistoryResponse response) {
		if (response == null || response.matches == null || response.matches.isEmpty()) {
			return 1;
		}
		return Math.max(1, (response.matches.size() + pageSize - 1) / pageSize);
	}

	private static boolean inRect(double mx, double my, int rx, int ry, int rw, int rh) {
		return mx >= rx && mx < rx + rw && my >= ry && my < ry + rh;
	}

	/** Formats an ISO timestamp as {@code DD.MM HH:MM}. */
	private static String formatShortDate(String timestamp) {
		if (timestamp == null || timestamp.isBlank()) {
			return "—";
		}
		String trimmed = timestamp.trim();
		if (trimmed.length() >= 16) {
			String month = trimmed.substring(5, 7);
			String day = trimmed.substring(8, 10);
			String time = trimmed.substring(11, 16);
			return day + "." + month + " " + time;
		}
		return trimmed;
	}

	/** Formats an ISO timestamp as {@code DD.MM} for narrow layouts. */
	private static String formatDayMonth(String timestamp) {
		if (timestamp == null || timestamp.isBlank()) {
			return "—";
		}
		String trimmed = timestamp.trim();
		if (trimmed.length() >= 10) {
			return trimmed.substring(8, 10) + "." + trimmed.substring(5, 7);
		}
		return trimmed;
	}
}
