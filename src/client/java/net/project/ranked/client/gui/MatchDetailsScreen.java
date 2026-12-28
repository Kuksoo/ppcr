package net.project.ranked.client.gui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.network.ApiClient;
import net.project.ranked.client.state.DuelSession;
import net.project.ranked.client.util.TimeUtil;
import org.joml.Matrix3x2fStack;

/**
 * Full match summary opened from a history row
 * ({@code GET /api/v1/matches/{match_id}}): header, both participants' HP,
 * ELO, combat stats and ending inventories with real item durability. When
 * round snapshots are available, compact tabs switch between the overall
 * match and each individual round.
 */
public final class MatchDetailsScreen extends Screen {
	private static final int MAX_CARD_W = 440;
	private static final int MAX_CARD_H = 300;
	private static final int COL_GAP = 8;
	private static final int MAX_SLOT_SIZE = 18;
	private static final int PANEL_TOP_OFFSET = 49;
	private static final int PANEL_BOTTOM_PAD = 8;
	private static final int STATS_LINE_SPACING = 10;
	private static final int STATS_TEXT_HEIGHT = 9;
	private static final int STATS_GRID_GAP = 8;
	private static final int STAT_LABEL_COLOR = 0xFF94A3B8;
	private static final int STAT_VALUE_COLOR = 0xFFFFD700;
	private static final int STAT_DOT_COLOR = 0xFF64748B;
	private static final int TAB_HEIGHT = 16;
	private static final int TAB_GAP = 4;
	private static final int TAB_ROW_GAP = 3;
	private static final int TAB_AREA_GAP = 5;
	private static final int ROUND_INFO_HEIGHT = 11;
	private static final int STATS_ONLY_NOTE_SPACE = 44;
	private static final int HEADER_ONLY_NOTE_SPACE = 50;
	private static final String INVENTORY_POLICY_MESSAGE =
			"Инвентари и детали раундов хранятся для последних 30 матчей";
	private static final String STATS_POLICY_MESSAGE =
			"Подробная статистика хранится для последних 90 матчей";

	private final DuelSession session;
	private final String matchId;
	private final Screen parent;

	private volatile RestModels.MatchDetailsResponse data;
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
	private int metaY1;
	private int metaY2;
	private int scoreY;
	private int eloY;
	private boolean showScore;
	private boolean showEloLine;
	private int separatorY;
	private int bodyTop;
	private int bodyBottom;

	private int colW;
	private int winnerColX;
	private int loserColX;
	private int panelY;
	private int panelH;
	private int roundInfoY;
	private int tabAreaH;
	private int selectedTab;
	private List<RestModels.MatchRound> activeRounds = List.of();
	private boolean roundsLayout;
	private boolean statsOnlyLayout;
	private boolean legacyInventoryLayout;
	private boolean headerOnlyLayout;
	private final List<TabHit> tabHits = new ArrayList<>();

	private final InventoryGeometry[] geometries = {new InventoryGeometry(), new InventoryGeometry()};
	private final int[][] nameRects = {{0, 0, 0, 0}, {0, 0, 0, 0}};
	private Button backButton;

	public MatchDetailsScreen(DuelSession session, String matchId) {
		this(session, matchId, null);
	}

	public MatchDetailsScreen(DuelSession session, String matchId, Screen parent) {
		super(Component.literal("Сводка матча"));
		this.session = session;
		this.matchId = matchId == null ? "" : matchId.trim();
		this.parent = parent;
	}

	@Override
	protected void init() {
		session.ensureAuthenticatedAsync();
		RestModels.MatchDetailsResponse snapshot = data;
		layoutBase(snapshot);
		backButton = addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::onClose));
		if (session.isAuthenticated()) {
			load();
		} else {
			authWait = true;
			if (session.isAuthFailed()) {
				String authError = session.getAuthError();
				error = authError == null || authError.isBlank() ? "Ошибка авторизации" : authError;
			}
		}
		updateParticipantLayout(snapshot);
	}

	private void layoutBase(RestModels.MatchDetailsResponse snapshot) {
		activeRounds = orderedRounds(snapshot);
		roundsLayout = !activeRounds.isEmpty();
		boolean hasStats = hasAnyStats(snapshot);
		statsOnlyLayout = snapshot != null && !roundsLayout && hasStats;
		legacyInventoryLayout = statsOnlyLayout && hasAnyEndingInventory(snapshot);
		headerOnlyLayout = snapshot != null && !roundsLayout && !hasStats;
		if (!roundsLayout) {
			selectedTab = 0;
		} else if (selectedTab < 0 || selectedTab > activeRounds.size()) {
			selectedTab = 0;
		}

		showScore = headerOnlyLayout || hasRoundScore(snapshot);
		showEloLine = headerOnlyLayout;

		cardW = Math.max(160, Math.min(MAX_CARD_W, width - 6));
		cardX = (width - cardW) / 2;
		contentX = cardX + 10;
		contentW = Math.max(60, cardW - 20);

		int tabNeed = roundsLayout ? measureTabAreaHeight(contentW) : 0;
		int topOffset = PANEL_TOP_OFFSET + (showScore ? 11 : 0) + (showEloLine ? 11 : 0);
		int neededCardH = computeNeededCardHeight(snapshot, topOffset, tabNeed);
		int availableH = Math.max(140, height - 4);
		cardH = Math.min(availableH, Math.min(MAX_CARD_H, neededCardH));
		cardY = (height - cardH) / 2;

		titleY = cardY + 8;
		metaY1 = cardY + 21;
		metaY2 = cardY + 32;
		scoreY = cardY + 43;
		int nextLineY = cardY + 44 + (showScore ? 11 : 0);
		eloY = nextLineY;
		separatorY = nextLineY + (showEloLine ? 11 : 0);
		bodyTop = separatorY + 5;
		bodyBottom = cardY + cardH - 8;
		colW = Math.max(70, (contentW - COL_GAP) / 2);
		winnerColX = contentX;
		loserColX = contentX + colW + COL_GAP;
		tabAreaH = tabNeed;

		if (roundsLayout) {
			layoutTabHits();
			if (selectedTab > 0) {
				roundInfoY = bodyTop + tabAreaH + TAB_AREA_GAP;
				panelY = roundInfoY + ROUND_INFO_HEIGHT;
			} else {
				roundInfoY = bodyTop;
				panelY = bodyTop + tabAreaH + TAB_AREA_GAP;
			}
		} else {
			tabHits.clear();
			roundInfoY = bodyTop;
			panelY = bodyTop;
		}

		if (backButton != null) {
			backButton.setX(cardX + UiWidgets.BACK_BUTTON_MARGIN);
			backButton.setY(cardY + UiWidgets.BACK_BUTTON_MARGIN);
		}
	}

	private int computeNeededCardHeight(RestModels.MatchDetailsResponse snapshot, int topOffset,
			int tabNeed) {
		if (snapshot == null) {
			return topOffset + 96 + PANEL_BOTTOM_PAD;
		}
		boolean ranked = !Boolean.FALSE.equals(snapshot.isRanked);
		if (headerOnlyLayout) {
			return topOffset + HEADER_ONLY_NOTE_SPACE + PANEL_BOTTOM_PAD;
		}
		if (statsOnlyLayout) {
			if (legacyInventoryLayout) {
				int panelNeed = statsEndOffset(ranked, snapshot.kitId) + STATS_GRID_GAP
						+ 4 * MAX_SLOT_SIZE + PANEL_BOTTOM_PAD;
				return topOffset + panelNeed + PANEL_BOTTOM_PAD;
			}
			int panelNeed = statsEndOffset(ranked, snapshot.kitId) + 12;
			return topOffset + panelNeed + STATS_ONLY_NOTE_SPACE + PANEL_BOTTOM_PAD;
		}
		int panelNeed = statsEndOffset(ranked, snapshot.kitId) + STATS_GRID_GAP
				+ 4 * MAX_SLOT_SIZE + PANEL_BOTTOM_PAD;
		if (roundsLayout) {
			return topOffset + tabNeed + TAB_AREA_GAP + ROUND_INFO_HEIGHT + panelNeed
					+ PANEL_BOTTOM_PAD;
		}
		return topOffset + panelNeed + PANEL_BOTTOM_PAD;
	}

	private int statsStartOffset(boolean ranked) {
		return ranked ? 55 : 44;
	}

	private int statsLineCount(String kitId) {
		String kit = kitId == null ? "" : kitId.trim().toLowerCase(Locale.ROOT);
		return "uhc".equals(kit) ? 2 : 1;
	}

	private int statsEndOffset(boolean ranked, String kitId) {
		int lastLineY = statsStartOffset(ranked)
				+ (statsLineCount(kitId) - 1) * STATS_LINE_SPACING;
		return lastLineY + STATS_TEXT_HEIGHT;
	}

	private void updateParticipantLayout(RestModels.MatchDetailsResponse snapshot) {
		if (snapshot == null || headerOnlyLayout) {
			panelH = 0;
			return;
		}
		int bodyH = Math.max(40, bodyBottom - panelY);
		if (statsOnlyLayout && !legacyInventoryLayout) {
			boolean ranked = !Boolean.FALSE.equals(snapshot.isRanked);
			int preferred = statsEndOffset(ranked, snapshot.kitId) + 12;
			panelH = Math.min(preferred, bodyH);
			return;
		}
		panelH = bodyH;
		boolean rankedPanel = (!roundsLayout || selectedTab == 0)
				&& !Boolean.FALSE.equals(snapshot.isRanked);
		int gridTopY = panelY + statsEndOffset(rankedPanel, snapshot.kitId) + STATS_GRID_GAP;
		geometries[0].compute(winnerColX, colW, panelY, panelH, gridTopY);
		geometries[1].compute(loserColX, colW, panelY, panelH, gridTopY);
	}

	private String tabLabel(int tabIndex, List<RestModels.MatchRound> rounds) {
		if (tabIndex == 0) {
			return "Итого";
		}
		if (tabIndex < 1 || tabIndex > rounds.size()) {
			return "—";
		}
		RestModels.MatchRound round = rounds.get(tabIndex - 1);
		int number = round != null && round.roundNumber != null ? round.roundNumber : tabIndex;
		return "Р" + number;
	}

	private int chipWidth(String label) {
		int textWidth = font == null ? label.length() * 6 : font.width(label);
		return Math.max(28, textWidth + 12);
	}

	private int measureTabAreaHeight(int maxWidth) {
		int rows = 1;
		int x = 0;
		for (int i = 0; i <= activeRounds.size(); i++) {
			int width = chipWidth(tabLabel(i, activeRounds));
			if (x > 0 && x + width > maxWidth) {
				rows++;
				x = 0;
			}
			x += width + TAB_GAP;
		}
		return rows * TAB_HEIGHT + (rows - 1) * TAB_ROW_GAP;
	}

	private List<List<TabEntry>> buildTabRows(int maxWidth) {
		List<List<TabEntry>> rows = new ArrayList<>();
		List<TabEntry> row = new ArrayList<>();
		int x = 0;
		for (int i = 0; i <= activeRounds.size(); i++) {
			String label = tabLabel(i, activeRounds);
			int width = chipWidth(label);
			if (!row.isEmpty() && x + width > maxWidth) {
				rows.add(row);
				row = new ArrayList<>();
				x = 0;
			}
			row.add(new TabEntry(i, label, width));
			x += width + TAB_GAP;
		}
		if (!row.isEmpty()) {
			rows.add(row);
		}
		return rows;
	}

	private void layoutTabHits() {
		tabHits.clear();
		List<List<TabEntry>> rows = buildTabRows(contentW);
		int y = bodyTop;
		for (List<TabEntry> row : rows) {
			int rowWidth = TAB_GAP * Math.max(0, row.size() - 1);
			for (TabEntry entry : row) {
				rowWidth += entry.width;
			}
			int x = contentX + Math.max(0, (contentW - rowWidth) / 2);
			for (TabEntry entry : row) {
				tabHits.add(new TabHit(x, y, entry.width, TAB_HEIGHT, entry.tabIndex,
						entry.label));
				x += entry.width + TAB_GAP;
			}
			y += TAB_HEIGHT + TAB_ROW_GAP;
		}
	}

	private void renderTabs(GuiGraphics graphics, int mouseX, int mouseY) {
		if (!roundsLayout) {
			return;
		}
		for (TabHit hit : tabHits) {
			boolean hovered = mouseX >= hit.x && mouseX < hit.x + hit.width
					&& mouseY >= hit.y && mouseY < hit.y + hit.height;
			UiWidgets.drawStyledButton(graphics, font, hit.x, hit.y, hit.width, hit.height,
					hit.label, UiWidgets.ButtonStyle.CHIP, true, hovered,
					hit.tabIndex == selectedTab);
		}
	}

	private boolean hasRoundScore(RestModels.MatchDetailsResponse snapshot) {
		if (snapshot == null) {
			return false;
		}
		if (!orderedRounds(snapshot).isEmpty()) {
			return true;
		}
		RestModels.MatchParticipant[] participants = orderedParticipants(snapshot);
		return roundsWon(snapshot, participants[0]) + roundsWon(snapshot, participants[1]) > 1;
	}

	private static int roundsWon(RestModels.MatchDetailsResponse snapshot,
			RestModels.MatchParticipant participant) {
		Integer rounds = roundsWonOrNull(snapshot, participant);
		return rounds == null ? 0 : rounds;
	}

	private static Integer roundsWonOrNull(RestModels.MatchDetailsResponse snapshot,
			RestModels.MatchParticipant participant) {
		if (participant == null) {
			return null;
		}
		RestModels.MatchStats stats = participant.matchStats;
		if (stats != null && stats.roundsWon != null) {
			return Math.max(0, stats.roundsWon);
		}
		if (snapshot == null || snapshot.rounds == null || participant.playerUuid == null) {
			return null;
		}
		int count = 0;
		boolean hasRound = false;
		for (RestModels.MatchRound round : snapshot.rounds) {
			if (round == null) {
				continue;
			}
			hasRound = true;
			if (round.winnerUuid != null
					&& round.winnerUuid.equalsIgnoreCase(participant.playerUuid)) {
				count++;
			}
		}
		return hasRound ? count : null;
	}

	private String roundScoreText(RestModels.MatchDetailsResponse snapshot) {
		RestModels.MatchParticipant[] participants = orderedParticipants(snapshot);
		Integer winnerRounds = roundsWonOrNull(snapshot, participants[0]);
		Integer loserRounds = roundsWonOrNull(snapshot, participants[1]);
		return "Счёт: " + (winnerRounds == null ? "—" : winnerRounds) + " : "
				+ (loserRounds == null ? "—" : loserRounds);
	}

	private static boolean hasAnyStats(RestModels.MatchDetailsResponse snapshot) {
		if (snapshot == null || snapshot.participants == null) {
			return false;
		}
		for (RestModels.MatchParticipant participant : snapshot.participants) {
			if (participant != null && participant.matchStats != null) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasAnyEndingInventory(RestModels.MatchDetailsResponse snapshot) {
		if (snapshot == null || snapshot.participants == null) {
			return false;
		}
		for (RestModels.MatchParticipant participant : snapshot.participants) {
			if (participant != null && hasItems(participant.endingInventory)) {
				return true;
			}
		}
		return false;
	}

	private static boolean hasItems(RestModels.LoadoutInventory inventory) {
		if (inventory == null) {
			return false;
		}
		if (hasItem(inventory.offhand)) {
			return true;
		}
		if (inventory.armor != null) {
			for (RestModels.LoadoutSlot slot : inventory.armor.values()) {
				if (hasItem(slot)) {
					return true;
				}
			}
		}
		if (inventory.hotbar != null) {
			for (RestModels.LoadoutSlot slot : inventory.hotbar) {
				if (hasItem(slot)) {
					return true;
				}
			}
		}
		if (inventory.inventory != null) {
			for (RestModels.LoadoutSlot slot : inventory.inventory) {
				if (hasItem(slot)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean hasItem(RestModels.LoadoutSlot slot) {
		if (slot == null) {
			return false;
		}
		boolean hasItem = slot.item != null && !slot.item.isBlank();
		boolean hasCustom = slot.customItem != null && !slot.customItem.isBlank();
		return hasItem || hasCustom;
	}

	private static List<RestModels.MatchRound> orderedRounds(
			RestModels.MatchDetailsResponse snapshot) {
		if (snapshot == null || snapshot.rounds == null || snapshot.rounds.isEmpty()) {
			return List.of();
		}
		List<RestModels.MatchRound> rounds = new ArrayList<>();
		for (RestModels.MatchRound round : snapshot.rounds) {
			if (round != null) {
				rounds.add(round);
			}
		}
		if (rounds.isEmpty()) {
			return List.of();
		}
		rounds.sort(Comparator.comparingInt(round -> round.roundNumber == null
				? Integer.MAX_VALUE
				: round.roundNumber));
		return rounds;
	}

	private static RestModels.MatchRoundParticipant roundParticipant(RestModels.MatchRound round,
			String playerUuid) {
		if (round == null || round.participants == null || playerUuid == null
				|| playerUuid.isBlank()) {
			return null;
		}
		for (RestModels.MatchRoundParticipant participant : round.participants) {
			if (participant != null && participant.playerUuid != null
					&& playerUuid.equalsIgnoreCase(participant.playerUuid)) {
				return participant;
			}
		}
		return null;
	}

	@Override
	public void tick() {
		super.tick();
		if (authWait && !loading && session.isAuthenticated()) {
			authWait = false;
			load();
		}
	}

	@Override
	public void onClose() {
		if (minecraft == null) {
			return;
		}
		if (parent != null) {
			minecraft.setScreen(parent);
		} else {
			minecraft.setScreen(new MatchHistoryScreen(session));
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
			if (matchId.isEmpty()) {
				loading = false;
				error = "Некорректный ID матча";
				session.showSystemToast(error, SystemToastOverlay.Kind.ERROR);
				return;
			}
			authWait = false;
			loading = true;
			error = null;
			int seq = ++requestSeq;
			session.fetchMatchDetailsAsync(matchId).whenComplete((response, throwable) -> {
				synchronized (this) {
					if (seq != requestSeq) {
						return;
					}
					loading = false;
					if (throwable != null) {
						Throwable cause = ApiClient.unwrap(throwable);
						data = null;
						if (cause instanceof ApiClient.ApiException apiError
								&& "MATCH_NOT_FOUND".equals(apiError.code())) {
							error = "Матч не найден";
						} else {
							error = cause.getMessage() == null || cause.getMessage().isBlank()
									? "Ошибка загрузки матча"
									: cause.getMessage();
						}
						session.showSystemToast(error, SystemToastOverlay.Kind.ERROR);
					} else {
						data = response;
						selectedTab = 0;
						error = null;
					}
				}
			});
		}
	}

	private RestModels.MatchParticipant[] orderedParticipants(RestModels.MatchDetailsResponse snapshot) {
		RestModels.MatchParticipant[] ordered = {null, null};
		if (snapshot == null || snapshot.participants == null || snapshot.participants.isEmpty()) {
			return ordered;
		}
		List<RestModels.MatchParticipant> list = new ArrayList<>();
		for (RestModels.MatchParticipant participant : snapshot.participants) {
			if (participant != null) {
				list.add(participant);
			}
		}
		if (list.isEmpty()) {
			return ordered;
		}
		RestModels.MatchParticipant winner = null;
		RestModels.MatchParticipant loser = null;
		for (RestModels.MatchParticipant participant : list) {
			if (winner == null && ("WIN".equalsIgnoreCase(participant.result)
					|| (snapshot.winnerUuid != null && snapshot.winnerUuid.equalsIgnoreCase(participant.playerUuid)))) {
				winner = participant;
			} else if (loser == null) {
				loser = participant;
			}
		}
		if (winner == null) {
			ordered[0] = list.get(0);
			ordered[1] = list.size() > 1 ? list.get(1) : null;
		} else {
			ordered[0] = winner;
			ordered[1] = loser;
		}
		return ordered;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (DuelInviteToastOverlay.mouseClicked(this, event, session)
				|| FriendRequestToastOverlay.mouseClicked(this, event, session)) {
			return true;
		}
		if (event.button() == 0) {
			for (TabHit hit : tabHits) {
				if (event.x() >= hit.x && event.x() < hit.x + hit.width
						&& event.y() >= hit.y && event.y() < hit.y + hit.height) {
					selectedTab = hit.tabIndex;
					return true;
				}
			}
		}
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (event.button() != 0) {
			return false;
		}
		RestModels.MatchParticipant[] participants = orderedParticipants(data);
		for (int i = 0; i < 2; i++) {
			RestModels.MatchParticipant participant = participants[i];
			if (participant == null || participant.playerUuid == null || participant.playerUuid.isBlank()) {
				continue;
			}
			int[] rect = nameRects[i];
			if (rect[2] > 0 && event.x() >= rect[0] && event.x() < rect[0] + rect[2]
					&& event.y() >= rect[1] && event.y() < rect[1] + rect[3]) {
				if (minecraft != null) {
					minecraft.setScreen(new ProfileScreen(session, participant.playerUuid, this));
				}
				return true;
			}
		}
		return false;
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		RestModels.MatchDetailsResponse snapshot = data;
		layoutBase(snapshot);
		updateParticipantLayout(snapshot);
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);
		graphics.drawCenteredString(font, "СВОДКА МАТЧА", width / 2, titleY, DuelTheme.TITLE);

		nameRects[0][2] = 0;
		nameRects[1][2] = 0;

		if (snapshot == null) {
			String message;
			int color;
			if (error != null) {
				message = error;
				color = DuelTheme.RED;
			} else if (loading || session.isAuthInProgress()) {
				message = "Загрузка...";
				color = DuelTheme.YELLOW;
			} else if (session.isAuthFailed()) {
				String authError = session.getAuthError();
				message = authError == null || authError.isBlank() ? "Ошибка авторизации" : authError;
				color = DuelTheme.RED;
			} else {
				message = "Требуется авторизация";
				color = DuelTheme.YELLOW;
			}
			UiWidgets.drawCentered(graphics, font, message, width / 2, bodyTop + 50, contentW, color);
			super.render(graphics, mouseX, mouseY, delta);
			DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
			FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
			SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
			return;
		}

		RestModels.MatchParticipant[] participants = orderedParticipants(snapshot);
		renderHeader(graphics, snapshot, participants);
		UiWidgets.drawSeparator(graphics, contentX, separatorY, contentW);
		if (roundsLayout) {
			renderTabs(graphics, mouseX, mouseY);
		}

		RestModels.LoadoutSlot hoveredSlot = null;
		if (headerOnlyLayout) {
			drawWrappedCentered(graphics, font, STATS_POLICY_MESSAGE, width / 2, bodyTop + 6,
					contentW, 10, DuelTheme.MUTED);
		} else if (statsOnlyLayout) {
			boolean showInventory = legacyInventoryLayout;
			for (int i = 0; i < 2; i++) {
				int colX = i == 0 ? winnerColX : loserColX;
				RestModels.LoadoutSlot hovered = renderOverallParticipant(graphics, snapshot,
						participants[i], i, colX, mouseX, mouseY, showInventory, null);
				if (hovered != null && hoveredSlot == null) {
					hoveredSlot = hovered;
				}
			}
			if (!showInventory) {
				int noteY = panelY + panelH + 6;
				drawWrappedCentered(graphics, font, INVENTORY_POLICY_MESSAGE, width / 2, noteY,
						contentW, 10, DuelTheme.MUTED);
			}
		} else if (roundsLayout && selectedTab > 0) {
			RestModels.MatchRound round = activeRounds.get(selectedTab - 1);
			renderRoundInfo(graphics, round, participants);
			for (int i = 0; i < 2; i++) {
				int colX = i == 0 ? winnerColX : loserColX;
				RestModels.LoadoutSlot hovered = renderRoundParticipant(graphics, snapshot, round,
						participants[i], i, colX, mouseX, mouseY);
				if (hovered != null && hoveredSlot == null) {
					hoveredSlot = hovered;
				}
			}
		} else {
			RestModels.MatchRound lastRound = roundsLayout
					? activeRounds.get(activeRounds.size() - 1)
					: null;
			for (int i = 0; i < 2; i++) {
				int colX = i == 0 ? winnerColX : loserColX;
				RestModels.LoadoutSlot hovered = renderOverallParticipant(graphics, snapshot,
						participants[i], i, colX, mouseX, mouseY, true, lastRound);
				if (hovered != null && hoveredSlot == null) {
					hoveredSlot = hovered;
				}
			}
		}

		if (hoveredSlot != null) {
			List<Component> lines = buildTooltip(hoveredSlot);
			if (!lines.isEmpty()) {
				graphics.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
			}
		}

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
	}

	private void renderHeader(GuiGraphics graphics, RestModels.MatchDetailsResponse snapshot,
			RestModels.MatchParticipant[] participants) {
		String kit = DuelTheme.kitLabel(snapshot.kitId);
		boolean ranked = !Boolean.FALSE.equals(snapshot.isRanked);
		String mode = ranked ? "Ranked" : "Unranked";
		String timestamp = snapshot.endedAt != null && !snapshot.endedAt.isBlank()
				? snapshot.endedAt
				: snapshot.startedAt;
		String meta1 = "Кит: " + kit + "  •  " + mode + "  •  " + formatDateTime(timestamp);
		UiWidgets.drawCentered(graphics, font, meta1, width / 2, metaY1, contentW, DuelTheme.TEXT);

		String duration = snapshot.durationSeconds == null
				? "—"
				: TimeUtil.formatDuration(snapshot.durationSeconds);
		String winnerName = "—";
		RestModels.MatchParticipant winner = participants[0];
		if (winner != null && ("WIN".equalsIgnoreCase(winner.result)
				|| (snapshot.winnerUuid != null && !snapshot.winnerUuid.isBlank()
						&& snapshot.winnerUuid.equalsIgnoreCase(winner.playerUuid)))) {
			winnerName = usernameOf(winner);
		}
		String meta2 = "Длительность: " + duration + "  •  Победитель: " + winnerName;
		UiWidgets.drawCentered(graphics, font, meta2, width / 2, metaY2, contentW, DuelTheme.MUTED);
		if (showScore) {
			UiWidgets.drawCentered(graphics, font, roundScoreText(snapshot), width / 2, scoreY,
					contentW, DuelTheme.GOLD);
		}
		if (showEloLine) {
			UiWidgets.drawCentered(graphics, font, eloSummaryText(participants), width / 2, eloY,
					contentW, DuelTheme.TEXT);
		}
	}

	private String eloSummaryText(RestModels.MatchParticipant[] participants) {
		List<String> parts = new ArrayList<>();
		for (RestModels.MatchParticipant participant : participants) {
			if (participant == null) {
				continue;
			}
			Integer change = participant.eloChange;
			if (change == null && participant.eloBefore != null && participant.eloAfter != null) {
				change = participant.eloAfter - participant.eloBefore;
			}
			String changeText = change == null ? "—" : TimeUtil.formatSigned(change);
			parts.add(usernameOf(participant) + " " + changeText);
		}
		if (parts.isEmpty()) {
			return "ELO: —";
		}
		return "ELO: " + String.join("  •  ", parts);
	}

	private void renderRoundInfo(GuiGraphics graphics, RestModels.MatchRound round,
			RestModels.MatchParticipant[] participants) {
		String winnerName = "—";
		if (round.winnerUuid != null && !round.winnerUuid.isBlank()) {
			for (RestModels.MatchParticipant participant : participants) {
				if (participant != null && participant.playerUuid != null
						&& participant.playerUuid.equalsIgnoreCase(round.winnerUuid)
						&& participant.username != null && !participant.username.isBlank()) {
					winnerName = participant.username;
					break;
				}
			}
		}
		String duration = round.durationSec == null || round.durationSec < 0
				? "—"
				: TimeUtil.formatDuration(round.durationSec);
		int number = round.roundNumber != null ? round.roundNumber : selectedTab;
		String text = "Раунд " + number + "  •  Победитель: " + winnerName
				+ "  •  Длительность: " + duration;
		UiWidgets.drawCentered(graphics, font, text, width / 2, roundInfoY, contentW,
				DuelTheme.TEXT);
	}

	private RestModels.LoadoutSlot renderOverallParticipant(GuiGraphics graphics,
			RestModels.MatchDetailsResponse snapshot, RestModels.MatchParticipant participant,
			int index, int colX, int mouseX, int mouseY, boolean showInventory,
			RestModels.MatchRound lastRound) {
		DuelTheme.drawPanel(graphics, colX, panelY, colW, panelH);
		if (participant == null) {
			UiWidgets.drawCentered(graphics, font, "Нет данных", colX + colW / 2, panelY + 30,
					colW - 12, DuelTheme.MUTED);
			return null;
		}

		boolean winner = "WIN".equalsIgnoreCase(participant.result)
				|| (snapshot.winnerUuid != null && snapshot.winnerUuid.equalsIgnoreCase(participant.playerUuid));
		String roleLabel;
		int roleColor;
		if (winner) {
			roleLabel = "Победитель";
			roleColor = DuelTheme.GREEN;
		} else if ("CANCELLED".equalsIgnoreCase(participant.result)) {
			roleLabel = "Участник";
			roleColor = DuelTheme.MUTED;
		} else {
			roleLabel = "Проигравший";
			roleColor = DuelTheme.RED;
		}
		DuelTheme.drawBadge(graphics, font, colX + 6, panelY + 5, roleLabel, roleColor);

		// Clickable username -> ProfileScreen(uuid)
		drawParticipantName(graphics, participant, index, colX, mouseX, mouseY);

		// Remaining HP
		Double remainingHp = participant.remainingHp;
		if (remainingHp == null && lastRound != null) {
			RestModels.MatchRoundParticipant roundParticipant =
					roundParticipant(lastRound, participant.playerUuid);
			if (roundParticipant != null) {
				remainingHp = roundParticipant.remainingHp;
			}
		}
		int hpY = panelY + 32;
		String hpText = "❤ " + formatHp(remainingHp) + " / 20";
		graphics.drawString(font, hpText, colX + 6, hpY, DuelTheme.RED, false);

		// ELO change (ranked only)
		boolean ranked = !Boolean.FALSE.equals(snapshot.isRanked);
		if (ranked) {
			renderEloLine(graphics, participant, colX);
		}
		int statsY = panelY + statsStartOffset(ranked);
		renderStatsRow(graphics, snapshot.kitId, participant.matchStats, colX, statsY);
		if (!showInventory) {
			return null;
		}

		InventoryGeometry geometry = geometries[index];
		RestModels.LoadoutInventory inventory = participant.endingInventory;
		if (lastRound != null) {
			RestModels.MatchRoundParticipant roundParticipant =
					roundParticipant(lastRound, participant.playerUuid);
			if (roundParticipant != null && roundParticipant.endingInventory != null) {
				inventory = roundParticipant.endingInventory;
			}
		}
		if (inventory == null) {
			drawWrappedCentered(graphics, font, "Инвентарь не записан", colX + colW / 2,
					geometry.gridY + 8, colW - 12, 10, DuelTheme.MUTED);
			return null;
		}
		return renderInventory(graphics, inventory, geometry, mouseX, mouseY);
	}

	private RestModels.LoadoutSlot renderRoundParticipant(GuiGraphics graphics,
			RestModels.MatchDetailsResponse snapshot, RestModels.MatchRound round,
			RestModels.MatchParticipant participant, int index, int colX, int mouseX, int mouseY) {
		DuelTheme.drawPanel(graphics, colX, panelY, colW, panelH);
		if (participant == null) {
			UiWidgets.drawCentered(graphics, font, "Нет данных", colX + colW / 2, panelY + 30,
					colW - 12, DuelTheme.MUTED);
			return null;
		}
		RestModels.MatchRoundParticipant roundParticipant =
				roundParticipant(round, participant.playerUuid);
		boolean roundWinner = round.winnerUuid != null && participant.playerUuid != null
				&& round.winnerUuid.equalsIgnoreCase(participant.playerUuid);
		String roleLabel;
		int roleColor;
		if (roundWinner) {
			roleLabel = "Победитель";
			roleColor = DuelTheme.GREEN;
		} else if (round.winnerUuid == null || round.winnerUuid.isBlank()) {
			roleLabel = "Участник";
			roleColor = DuelTheme.MUTED;
		} else {
			roleLabel = "Проигравший";
			roleColor = DuelTheme.RED;
		}
		DuelTheme.drawBadge(graphics, font, colX + 6, panelY + 5, roleLabel, roleColor);
		drawParticipantName(graphics, participant, index, colX, mouseX, mouseY);

		int hpY = panelY + 32;
		Double remainingHp = roundParticipant == null ? null : roundParticipant.remainingHp;
		String hpText = "❤ " + formatHp(remainingHp) + " / 20";
		graphics.drawString(font, hpText, colX + 6, hpY, DuelTheme.RED, false);

		int statsY = panelY + statsStartOffset(false);
		renderStatsRow(graphics, snapshot.kitId,
				roundParticipant == null ? null : roundParticipant.matchStats, colX, statsY);
		InventoryGeometry geometry = geometries[index];
		if (roundParticipant == null) {
			drawWrappedCentered(graphics, font, "Нет данных за раунд", colX + colW / 2,
					geometry.gridY + 8, colW - 12, 10, DuelTheme.MUTED);
			return null;
		}
		if (roundParticipant.endingInventory == null) {
			drawWrappedCentered(graphics, font, "Инвентарь не записан", colX + colW / 2,
					geometry.gridY + 8, colW - 12, 10, DuelTheme.MUTED);
			return null;
		}
		return renderInventory(graphics, roundParticipant.endingInventory, geometry, mouseX, mouseY);
	}

	private void drawParticipantName(GuiGraphics graphics, RestModels.MatchParticipant participant,
			int index, int colX, int mouseX, int mouseY) {
		int nameY = panelY + 20;
		String username = UiWidgets.fit(font, usernameOf(participant), colW - 12);
		int nameWidth = font.width(username);
		boolean nameHovered = mouseX >= colX + 6 && mouseX < colX + 6 + nameWidth
				&& mouseY >= nameY && mouseY < nameY + 9;
		graphics.drawString(font, username, colX + 6, nameY,
				nameHovered ? DuelTheme.WHITE : DuelTheme.GOLD, false);
		if (nameHovered) {
			graphics.fill(colX + 6, nameY + 9, colX + 6 + nameWidth, nameY + 10, DuelTheme.GOLD);
		}
		nameRects[index][0] = colX + 6;
		nameRects[index][1] = nameY;
		nameRects[index][2] = nameWidth;
		nameRects[index][3] = 9;
	}

	private void renderEloLine(GuiGraphics graphics, RestModels.MatchParticipant participant,
			int colX) {
		int eloY = panelY + 43;
		Integer before = participant.eloBefore;
		Integer after = participant.eloAfter;
		Integer change = participant.eloChange;
		if (change == null && before != null && after != null) {
			change = after - before;
		}
		String eloText = "ELO: " + valueOrDash(before) + " -> " + valueOrDash(after);
		int eloColor = DuelTheme.MUTED;
		if (change != null) {
			eloText += " (" + TimeUtil.formatSigned(change) + ")";
			if (change > 0) {
				eloColor = DuelTheme.GREEN;
			} else if (change < 0) {
				eloColor = DuelTheme.RED;
			} else {
				eloColor = DuelTheme.MUTED;
			}
		}
		UiWidgets.drawLeft(graphics, font, eloText, colX + 6, eloY, colW - 12, eloColor);
	}

	private void renderStatsRow(GuiGraphics graphics, String kitId, RestModels.MatchStats stats,
			int colX, int y) {
		String kit = kitId == null ? "" : kitId.trim().toLowerCase(Locale.ROOT);
		List<StatPart> firstLine = new ArrayList<>();
		addStatPart(firstLine, "Урон", stats == null ? "—" : formatDamage(stats.damageDealt), false);
		addStatPart(firstLine, "Удары", stats == null ? "—" : valueOrDash(stats.hitsLanded), true);
		if ("axe".equals(kit) || "uhc".equals(kit)) {
			addStatPart(firstLine, "Стрелы", stats == null ? "—" : valueOrDash(stats.arrowsShot), true);
		}

		List<List<StatPart>> lines = new ArrayList<>();
		lines.add(firstLine);
		if ("uhc".equals(kit)) {
			List<StatPart> secondLine = new ArrayList<>();
			addStatPart(secondLine, "Гэпплы", stats == null ? "—" : valueOrDash(stats.goldenApplesEaten), false);
			addStatPart(secondLine, "Головы", stats == null ? "—" : valueOrDash(stats.goldenHeadsEaten), true);
			lines.add(secondLine);
		}

		int centerX = colX + colW / 2;
		int maxWidth = Math.max(1, colW - 12);
		for (int i = 0; i < lines.size(); i++) {
			drawStatLine(graphics, lines.get(i), centerX, y + i * STATS_LINE_SPACING, maxWidth);
		}
	}

	private static void addStatPart(List<StatPart> line, String label, String value, boolean separator) {
		if (separator) {
			line.add(new StatPart(" · ", STAT_DOT_COLOR));
		}
		line.add(new StatPart(label + ": ", STAT_LABEL_COLOR));
		line.add(new StatPart(value, STAT_VALUE_COLOR));
	}

	private void drawStatLine(GuiGraphics graphics, List<StatPart> parts, int centerX, int y,
			int maxWidth) {
		int totalWidth = 0;
		for (StatPart part : parts) {
			totalWidth += font.width(part.text);
		}
		if (totalWidth <= 0) {
			return;
		}
		if (totalWidth <= maxWidth) {
			int x = centerX - totalWidth / 2;
			for (StatPart part : parts) {
				graphics.drawString(font, part.text, x, y, part.color, false);
				x += font.width(part.text);
			}
			return;
		}
		// Render at the native 1.0 scale and trim the trailing text with an
		// ellipsis so the line never spills outside its column.
		int width = Math.max(0, maxWidth);
		int startX = centerX - width / 2;
		int endX = startX + width;
		int x = startX;
		int ellipsisWidth = font.width("...");
		for (StatPart part : parts) {
			int remaining = endX - x;
			if (remaining <= 0) {
				break;
			}
			String text = part.text;
			boolean truncated = false;
			if (font.width(text) > remaining) {
				if (remaining <= ellipsisWidth) {
					text = font.plainSubstrByWidth(text, remaining);
					truncated = true;
				} else {
					text = font.plainSubstrByWidth(text, remaining - ellipsisWidth) + "...";
					truncated = true;
				}
			}
			if (text.isEmpty()) {
				break;
			}
			graphics.drawString(font, text, x, y, part.color, false);
			x += font.width(text);
			if (truncated) {
				break;
			}
		}
	}

	private RestModels.LoadoutSlot renderInventory(GuiGraphics graphics,
			RestModels.LoadoutInventory inventory, InventoryGeometry geometry,
			int mouseX, int mouseY) {
		RestModels.LoadoutSlot[] slots = toSlotArray(inventory);
		int hoveredIndex = geometry.slotAt(mouseX, mouseY);
		for (int slotIndex = 0; slotIndex <= 40; slotIndex++) {
			RestModels.LoadoutSlot content = slots[slotIndex];
			boolean hovered = slotIndex == hoveredIndex;
			drawSlot(graphics, geometry.slotX[slotIndex], geometry.slotY[slotIndex],
					geometry.slotSize, content, hovered);
		}
		return hoveredIndex >= 0 ? slots[hoveredIndex] : null;
	}

	private record StatPart(String text, int color) {
	}

	private record TabEntry(int tabIndex, String label, int width) {
	}

	private record TabHit(int x, int y, int width, int height, int tabIndex, String label) {
	}

	private void drawSlot(GuiGraphics graphics, int x, int y, int slotSize,
			RestModels.LoadoutSlot content, boolean hovered) {
		graphics.fill(x, y, x + slotSize, y + slotSize, 0xFF0B0F16);
		graphics.renderOutline(x, y, slotSize, slotSize, hovered ? DuelTheme.GOLD : DuelTheme.BORDER);
		if (hovered) {
			graphics.fill(x + 1, y + 1, x + slotSize - 1, y + slotSize - 1, 0x22FFFFFF);
		}
		if (content == null) {
			return;
		}
		ItemStack stack = LoadoutRenderUtil.buildStack(content);
		if (stack.isEmpty()) {
			return;
		}
		if (content.damage != null && content.maxDamage != null && content.maxDamage > 0
				&& stack.isDamageableItem()) {
			int clamped = Math.max(0, Math.min(content.damage, content.maxDamage));
			stack.setDamageValue(clamped);
		}
		float scale = slotSize / 16.0F;
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.translate((float) x, (float) y);
		pose.scale(scale, scale);
		graphics.renderItem(stack, 0, 0);
		graphics.renderItemDecorations(font, stack, 0, 0);
		pose.popMatrix();
	}

	private static RestModels.LoadoutSlot[] toSlotArray(RestModels.LoadoutInventory inventory) {
		RestModels.LoadoutSlot[] slots = new RestModels.LoadoutSlot[41];
		if (inventory == null) {
			return slots;
		}
		if (inventory.armor != null) {
			putArmor(slots, inventory.armor, "helmet", 39);
			putArmor(slots, inventory.armor, "chestplate", 38);
			putArmor(slots, inventory.armor, "leggings", 37);
			putArmor(slots, inventory.armor, "boots", 36);
		}
		if (inventory.hotbar != null) {
			for (RestModels.LoadoutSlot slot : inventory.hotbar) {
				if (slot != null && slot.slot != null && slot.slot >= 0 && slot.slot <= 8) {
					slots[slot.slot] = slot;
				}
			}
		}
		if (inventory.inventory != null) {
			for (RestModels.LoadoutSlot slot : inventory.inventory) {
				if (slot != null && slot.slot != null && slot.slot >= 9 && slot.slot <= 35) {
					slots[slot.slot] = slot;
				}
			}
		}
		if (inventory.offhand != null) {
			slots[40] = inventory.offhand;
		}
		return slots;
	}

	private static void putArmor(RestModels.LoadoutSlot[] slots,
			Map<String, RestModels.LoadoutSlot> armor, String key, int index) {
		RestModels.LoadoutSlot slot = armor.get(key);
		if (slot != null) {
			slots[index] = slot;
		}
	}

	private static List<Component> buildTooltip(RestModels.LoadoutSlot slot) {
		List<Component> lines = new ArrayList<>();
		ItemStack stack = LoadoutRenderUtil.buildStack(slot);
		if (stack.isEmpty()) {
			return lines;
		}
		lines.add(stack.getHoverName().copy());
		if (slot.enchantments != null) {
			for (Map.Entry<String, Integer> entry : slot.enchantments.entrySet()) {
				if (entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0) {
					continue;
				}
				lines.add(Component.translatable(
						LoadoutRenderUtil.enchantmentTranslationKey(entry.getKey()))
						.append(" " + LoadoutRenderUtil.romanNumeral(entry.getValue()))
						.withStyle(ChatFormatting.GRAY));
			}
		}
		if (slot.maxDamage != null && slot.maxDamage > 0) {
			int damage = slot.damage == null ? 0 : Math.max(0, Math.min(slot.damage, slot.maxDamage));
			int remaining = Math.max(0, slot.maxDamage - damage);
			lines.add(Component.literal("Прочность: " + remaining + " / " + slot.maxDamage)
					.withStyle(ChatFormatting.GRAY));
		}
		return lines;
	}

	private static void drawWrappedCentered(GuiGraphics graphics, Font font, String text,
			int centerX, int startY, int maxWidth, int lineHeight, int color) {
		List<String> lines = new ArrayList<>();
		StringBuilder current = new StringBuilder();
		for (String word : text.split(" ")) {
			String candidate = current.length() == 0 ? word : current + " " + word;
			if (font.width(candidate) <= maxWidth || current.length() == 0) {
				current = new StringBuilder(candidate);
			} else {
				lines.add(current.toString());
				current = new StringBuilder(word);
			}
		}
		if (current.length() > 0) {
			lines.add(current.toString());
		}
		for (int i = 0; i < lines.size(); i++) {
			graphics.drawCenteredString(font, lines.get(i), centerX, startY + i * lineHeight, color);
		}
	}

	private static String usernameOf(RestModels.MatchParticipant participant) {
		if (participant == null || participant.username == null || participant.username.isBlank()) {
			return "—";
		}
		return participant.username;
	}

	private static String formatHp(Double hp) {
		if (hp == null) {
			return "—";
		}
		double clamped = Math.max(0.0, Math.min(20.0, hp));
		if (Math.abs(clamped - Math.rint(clamped)) < 0.05) {
			return Long.toString(Math.round(clamped));
		}
		return String.format(Locale.ROOT, "%.1f", clamped);
	}

	private static String formatDamage(Double damage) {
		if (damage == null) {
			return "—";
		}
		if (Math.abs(damage - Math.rint(damage)) < 0.05) {
			return Long.toString(Math.round(damage));
		}
		return String.format(Locale.ROOT, "%.1f", damage);
	}

	private static String valueOrDash(Number value) {
		return value == null ? "—" : value.toString();
	}

	private static String formatDateTime(String timestamp) {
		if (timestamp == null || timestamp.isBlank()) {
			return "—";
		}
		String trimmed = timestamp.trim();
		if (trimmed.length() >= 16) {
			return trimmed.substring(8, 10) + "." + trimmed.substring(5, 7) + "."
					+ trimmed.substring(0, 4) + " " + trimmed.substring(11, 16);
		}
		return trimmed;
	}

	private static final class InventoryGeometry {
		int slotSize;
		int gridX;
		int gridY;
		final int[] slotX = new int[41];
		final int[] slotY = new int[41];

		void compute(int colX, int colW, int panelY, int panelH, int gridTopY) {
			int widthBased = Math.max(9, (colW - 8) / 11);
			int availableH = Math.max(4 * 8, panelY + panelH - 6 - gridTopY);
			int heightBased = Math.max(8, availableH / 4);
			slotSize = Math.max(8, Math.min(MAX_SLOT_SIZE, Math.min(widthBased, heightBased)));
			int groupW = 11 * slotSize + 6;
			gridX = colX + (colW - groupW) / 2;
			gridY = gridTopY;
			int armorX = gridX + 9 * slotSize + 4;
			int offhandX = armorX + slotSize + 2;

			for (int row = 0; row < 3; row++) {
				for (int col = 0; col < 9; col++) {
					int index = 9 + row * 9 + col;
					slotX[index] = gridX + col * slotSize;
					slotY[index] = gridY + row * slotSize;
				}
			}
			for (int col = 0; col < 9; col++) {
				slotX[col] = gridX + col * slotSize;
				slotY[col] = gridY + 3 * slotSize;
			}
			int[] armorSlots = {39, 38, 37, 36};
			for (int row = 0; row < armorSlots.length; row++) {
				slotX[armorSlots[row]] = armorX;
				slotY[armorSlots[row]] = gridY + row * slotSize;
			}
			slotX[40] = offhandX;
			slotY[40] = gridY + 3 * slotSize;
		}

		int slotAt(double mouseX, double mouseY) {
			if (slotSize <= 0) {
				return -1;
			}
			for (int i = 0; i <= 40; i++) {
				if (mouseX >= slotX[i] && mouseX < slotX[i] + slotSize
						&& mouseY >= slotY[i] && mouseY < slotY[i] + slotSize) {
					return i;
				}
			}
			return -1;
		}
	}
}
