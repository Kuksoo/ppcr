package net.project.ranked.client.gui;

import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.network.ApiClient;
import net.project.ranked.client.state.DuelSession;

/**
 * Leaderboard for a selected kit ({@code GET /api/v1/leaderboards/{kit_id}})
 * rendered as a table with zebra rows, hover highlight, pagination and
 * click-through to a player's public profile.
 */
public final class LeaderboardScreen extends Screen {
	private static final int MAX_PAGE_SIZE = 10;
	private static final int ROW_HEIGHT = 12;

	private final DuelSession session;

	private String kitId = "sword";
	private int page = 1;
	private int pageSize = MAX_PAGE_SIZE;
	private volatile RestModels.LeaderboardResponse data;
	private volatile String error;
	private volatile boolean loading;
	private volatile boolean authWait;
	private int requestSeq;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int contentX;
	private int contentW;
	private int titleY;
	private int headerY;
	private int separatorY;
	private int rowsTop;
	private int footerY;
	private int[] columns;

	private Button swordButton;
	private Button uhcButton;
	private Button axeButton;
	private Button prevButton;
	private Button nextButton;

	public LeaderboardScreen(DuelSession session) {
		super(Component.literal("Топ игроков"));
		this.session = session;
	}

	@Override
	protected void init() {
		session.ensureAuthenticatedAsync();
		if (session.isAuthenticated()) {
			session.refreshProfileAsync();
		}

		int availableH = Math.max(120, height - 4);
		cardW = Math.max(170, Math.min(340, width - 10));
		cardH = Math.min(availableH, 218);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;
		contentX = cardX + 12;
		contentW = Math.max(60, cardW - 24);

		boolean compact = cardH < 206;
		titleY = cardY + (compact ? 8 : 10);
		int tabsY = cardY + (compact ? 21 : 24);
		headerY = cardY + (compact ? 43 : 50);
		separatorY = headerY + 11;
		rowsTop = separatorY + 3;
		footerY = cardY + cardH - 4 - 18;
		int availableRows = Math.max(1, (footerY - 4 - rowsTop) / ROW_HEIGHT);
		pageSize = Math.max(1, Math.min(MAX_PAGE_SIZE, availableRows));
		columns = UiWidgets.tableColumns(contentX, contentW, 25, 74, 95, 30, 54, 38);

		int tabGap = 4;
		int tabWidth = Math.max(24, (Math.min(300, contentW) - tabGap * 2) / 3);
		int tabsWidth = tabWidth * 3 + tabGap * 2;
		int tabsX = cardX + (cardW - tabsWidth) / 2;
		swordButton = addRenderableWidget(new UiWidgets.ItemButton(
				tabsX, tabsY, tabWidth, 18,
				Component.literal("Sword"),
				DuelTheme.kitIcon("sword"),
				() -> "sword".equals(kitId),
				button -> selectKit("sword")));
		uhcButton = addRenderableWidget(new UiWidgets.ItemButton(
				tabsX + tabWidth + tabGap, tabsY, tabWidth, 18,
				Component.literal("UHC"),
				DuelTheme.kitIcon("uhc"),
				() -> "uhc".equals(kitId),
				button -> selectKit("uhc")));
		axeButton = addRenderableWidget(new UiWidgets.ItemButton(
				tabsX + (tabWidth + tabGap) * 2, tabsY, tabWidth, 18,
				Component.literal("Axe"),
				DuelTheme.kitIcon("axe"),
				() -> "axe".equals(kitId),
				button -> selectKit("axe")));

		addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::onClose));

		int nextX = contentX + contentW - 22;
		int prevX = nextX - 24 - 60 - 2;
		prevButton = addRenderableWidget(UiWidgets.button(prevX, footerY, 22, 18,
				Component.literal("<"), UiWidgets.ButtonStyle.SECONDARY, button -> {
					RestModels.LeaderboardResponse snapshot = data;
					int total = snapshot == null || snapshot.total == null ? 0 : snapshot.total;
					if (page > 1) {
						page--;
						if (page * pageSize > total && total > 0) {
							page = Math.max(1, (total + pageSize - 1) / pageSize);
						}
						data = null;
						load();
						updateButtons();
					}
				}));

		nextButton = addRenderableWidget(UiWidgets.button(nextX, footerY, 22, 18,
				Component.literal(">"), UiWidgets.ButtonStyle.SECONDARY, button -> {
					RestModels.LeaderboardResponse snapshot = data;
					int total = snapshot == null || snapshot.total == null ? 0 : snapshot.total;
					if ((page - 1) * pageSize < total && page * pageSize < total) {
						page++;
						data = null;
						load();
						updateButtons();
					}
				}));

		load();
		updateButtons();
	}

	private void selectKit(String kit) {
		if (kit.equals(kitId)) {
			return;
		}
		kitId = kit;
		page = 1;
		data = null;
		load();
		updateButtons();
	}

	@Override
	public void tick() {
		super.tick();
		if (authWait && !loading && session.isAuthenticated()) {
			authWait = false;
			load();
		}
		updateButtons();
	}

	@Override
	public void onClose() {
		if (minecraft != null) {
			minecraft.setScreen(new DuelHubScreen(session));
		}
	}

	private void load() {
		synchronized (this) {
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
			String requestedKit = this.kitId;
			int requestedPage = this.page;
			int requestedPageSize = this.pageSize;
			session.fetchLeaderboardAsync(requestedKit, requestedPage, requestedPageSize)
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
										? "Ошибка загрузки топа"
										: cause.getMessage();
								session.showSystemToast(error, SystemToastOverlay.Kind.ERROR);
							} else {
								data = response;
								error = null;
								int total = response == null || response.total == null ? 0 : response.total;
								int pages = Math.max(1, (total + pageSize - 1) / pageSize);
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

	private void updateButtons() {
		if (swordButton == null || uhcButton == null || axeButton == null || prevButton == null
				|| nextButton == null) {
			return;
		}
		swordButton.active = true;
		uhcButton.active = true;
		axeButton.active = true;

		RestModels.LeaderboardResponse snapshot = data;
		int total = snapshot == null || snapshot.total == null ? 0 : snapshot.total;
		prevButton.active = !loading && page > 1;
		nextButton.active = !loading && page * pageSize < total;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (DuelInviteToastOverlay.mouseClicked(this, event, session)
				|| FriendRequestToastOverlay.mouseClicked(this, event, session)) {
			return true;
		}
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (event.button() == 0) {
			RestModels.LeaderboardEntry entry = entryAt(event.x(), event.y());
			if (entry != null && entry.player != null
					&& entry.player.uuid != null && !entry.player.uuid.isBlank()
					&& minecraft != null) {
				minecraft.setScreen(new ProfileScreen(session, entry.player.uuid, this));
				return true;
			}
		}
		return false;
	}

	private int rowAt(double mouseX, double mouseY) {
		if (columns == null || mouseX < contentX || mouseX >= contentX + contentW) {
			return -1;
		}
		RestModels.LeaderboardResponse snapshot = data;
		if (snapshot == null || snapshot.entries == null) {
			return -1;
		}
		int row = (int) Math.floor((mouseY - rowsTop) / ROW_HEIGHT);
		if (row < 0 || row >= Math.min(pageSize, snapshot.entries.size())) {
			return -1;
		}
		return row;
	}

	private RestModels.LeaderboardEntry entryAt(double mouseX, double mouseY) {
		int row = rowAt(mouseX, mouseY);
		RestModels.LeaderboardResponse snapshot = data;
		if (row < 0 || snapshot == null || snapshot.entries == null || row >= snapshot.entries.size()) {
			return null;
		}
		return snapshot.entries.get(row);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);

		int cx = width / 2;
		graphics.drawCenteredString(font, "ТОП ИГРОКОВ", cx, titleY, DuelTheme.TITLE);

		RestModels.LeaderboardResponse snapshot = data;
		int total = snapshot == null || snapshot.total == null ? 0 : snapshot.total;
		if (snapshot != null) {
			UiWidgets.drawRight(graphics, font, "Всего: " + total, contentX + contentW, titleY,
					contentW / 2, DuelTheme.MUTED);
		}

		// Table header
		int[] c = columns;
		graphics.drawString(font, "#", c[0] + 2, headerY, DuelTheme.MUTED, false);
		graphics.drawString(font, "Игрок", c[1], headerY, DuelTheme.MUTED, false);
		UiWidgets.drawRight(graphics, font, "ELO", c[3] - 4, headerY, c[3] - c[2], DuelTheme.MUTED);
		UiWidgets.drawRight(graphics, font, "Пик", c[4] - 4, headerY, c[4] - c[3], DuelTheme.MUTED);
		graphics.drawString(font, "W / L", c[4] + 2, headerY, DuelTheme.MUTED, false);
		UiWidgets.drawRight(graphics, font, "WR", c[6] - 4, headerY, c[6] - c[5], DuelTheme.MUTED);
		UiWidgets.drawSeparator(graphics, contentX, separatorY, contentW);

		int hoverRow = rowAt(mouseX, mouseY);
		if (snapshot != null && snapshot.entries != null && !snapshot.entries.isEmpty()) {
			List<RestModels.LeaderboardEntry> entries = snapshot.entries;
			for (int i = 0; i < entries.size() && i < pageSize; i++) {
				RestModels.LeaderboardEntry entry = entries.get(i);
				if (entry == null) {
					continue;
				}
				int rowTop = rowsTop + i * ROW_HEIGHT;
				int textY = rowTop + 2;
				UiWidgets.drawRowBackground(graphics, contentX, rowTop, contentW, ROW_HEIGHT, i, i == hoverRow);

				int rank = entry.rank != null ? entry.rank : (page - 1) * pageSize + i + 1;
				String name = entry.player != null && entry.player.username != null
						? entry.player.username
						: "—";

				UiWidgets.drawLeft(graphics, font, "#" + rank, c[0] + 2, textY, c[1] - c[0] - 2,
						DuelTheme.placementColor(rank));
				UiWidgets.drawLeft(graphics, font, name, c[1], textY, c[2] - c[1] - 4,
						Boolean.FALSE.equals(entry.isCalibrated) ? DuelTheme.MUTED : DuelTheme.TEXT);
				String eloText = DuelTheme.formatElo(entry.elo);
				int eloRight = c[3] - 4;
				int eloMaxW = c[3] - c[2] - 4;
				if (Boolean.TRUE.equals(entry.isCalibrated) && entry.elo != null) {
					RankTier tier = RankTier.fromElo(entry.elo);
					int iconSize = 8;
					int eloWidth = Math.min(font.width(eloText), eloMaxW);
					int rankRight = eloRight - eloWidth - 4;
					int maxLabelW = rankRight - 2 - iconSize - (c[2] + 2);
					if (maxLabelW > 0) {
						String rankLabel = UiWidgets.fit(font, tier.displayName(), maxLabelW);
						if (!rankLabel.isEmpty()) {
							int labelX = rankRight - font.width(rankLabel);
							int iconX = labelX - 2 - iconSize;
							tier.drawIcon(graphics, iconX, textY, iconSize);
							graphics.drawString(font, rankLabel, labelX, textY, tier.color(), false);
						}
					}
				}
				UiWidgets.drawRight(graphics, font, eloText, eloRight, textY, eloMaxW, DuelTheme.GOLD);
				UiWidgets.drawRight(graphics, font, DuelTheme.formatElo(entry.peakElo), c[4] - 4, textY,
						c[4] - c[3] - 4, DuelTheme.TEXT);
				UiWidgets.drawLeft(graphics, font, DuelTheme.formatWinsLosses(entry.wins, entry.losses),
						c[4] + 2, textY, c[5] - c[4] - 4, DuelTheme.TEXT);
				UiWidgets.drawRight(graphics, font, DuelTheme.formatWinrate(entry.wins, entry.matchesPlayed),
						c[6] - 4, textY, c[6] - c[5] - 4, DuelTheme.TEXT);
			}
		} else if (loading) {
			UiWidgets.drawCentered(graphics, font, "Загрузка...", cx, rowsTop + 36, contentW, DuelTheme.YELLOW);
		} else if (error != null) {
			UiWidgets.drawCentered(graphics, font, error, cx, rowsTop + 36, contentW, DuelTheme.RED);
		} else if (snapshot != null) {
			UiWidgets.drawCentered(graphics, font, "Пока нет игроков в рейтинге", cx, rowsTop + 36,
					contentW, DuelTheme.MUTED);
		}

		if (error != null && snapshot != null) {
			UiWidgets.drawCentered(graphics, font, error, cx, rowsTop + 36, contentW, DuelTheme.RED);
		}

		// Pagination indicator
		int totalPages = Math.max(1, (total + pageSize - 1) / pageSize);
		int pageCenterX = contentX + contentW - 22 - 60 / 2 - 1;
		UiWidgets.drawCentered(graphics, font, "Стр. " + page + " / " + totalPages, pageCenterX,
				footerY + 5, 60, DuelTheme.MUTED);

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
	}
}
