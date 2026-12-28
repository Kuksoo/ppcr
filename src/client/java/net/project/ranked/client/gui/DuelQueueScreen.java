package net.project.ranked.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Items;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.model.WsModels;
import net.project.ranked.client.state.DuelSession;
import net.project.ranked.client.util.TimeUtil;

/**
 * Main matchmaking screen: kit selection, ranked toggle, profile/ELO summary,
 * queue timer and queue enter/leave actions.
 */
public final class DuelQueueScreen extends Screen {
	private final DuelSession session;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private boolean compact;
	private int titleY;
	private int statusY;
	private int scheduleY;
	private int kitY;
	private int modeY;
	private int ratingY;
	private int ratingH;
	private int actionY;
	private int stateY;
	private int messageY;

	private Button swordButton;
	private Button uhcButton;
	private Button axeButton;
	private Button rankedButton;
	private Button unrankedButton;
	private UiWidgets.StyledButton actionButton;
	private final UiWidgets.ConfirmDialog confirmDialog = new UiWidgets.ConfirmDialog();

	public DuelQueueScreen(DuelSession session) {
		super(Component.literal("PPCR — Очередь"));
		this.session = session;
	}

	@Override
	protected void init() {
		session.ensureAuthenticatedAsync();
		if (session.isAuthenticated()) {
			session.refreshProfileAsync();
		}

		int availableH = Math.max(120, height - 4);
		compact = availableH < 200;
		int buttonHeight = compact ? 18 : 20;
		int bottomPad = compact ? 6 : 10;

		int titleOff;
		int statusOff;
		int scheduleOff;
		int kitOff;
		int modeOff;
		int ratingOff;
		int actionOff;
		int stateOff;
		int messageOff;
		if (compact) {
			titleOff = 7;
			statusOff = 18;
			scheduleOff = statusOff + 11;
			kitOff = scheduleOff + 11;
			modeOff = kitOff + 18 + 2;
			ratingOff = modeOff + 18 + 3;
			ratingH = 28;
			actionOff = ratingOff + ratingH + 3;
			stateOff = actionOff + buttonHeight + 3;
			messageOff = stateOff + 12;
		} else {
			titleOff = 10;
			statusOff = 23;
			scheduleOff = statusOff + 11;
			kitOff = scheduleOff + 11;
			modeOff = kitOff + 20 + 4;
			ratingOff = modeOff + 18 + 4;
			ratingH = 38;
			actionOff = ratingOff + ratingH + 5;
			stateOff = actionOff + buttonHeight + 6;
			messageOff = stateOff + 13;
		}

		String status = session.getStatusMessage();
		boolean reserveMessageRow = !compact && status != null && !status.isBlank();
		int contentBottomOff = (reserveMessageRow ? messageOff : stateOff) + 9;
		int preferredH = contentBottomOff + bottomPad;
		cardW = Math.max(140, Math.min(300, width - 12));
		cardH = Math.min(availableH, preferredH);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;

		int contentX = cardX + 14;
		int contentW = Math.max(60, cardW - 28);
		int half = (contentW - 6) / 2;
		int kitGap = 4;
		int kitWidth = Math.max(20, (contentW - kitGap * 2) / 3);

		titleY = cardY + titleOff;
		statusY = cardY + statusOff;
		scheduleY = cardY + scheduleOff;
		kitY = cardY + kitOff;
		modeY = cardY + modeOff;
		ratingY = cardY + ratingOff;
		actionY = cardY + actionOff;
		stateY = cardY + stateOff;
		messageY = cardY + messageOff;

		swordButton = addRenderableWidget(new UiWidgets.ItemButton(
				contentX, kitY, kitWidth, 18,
				Component.literal("Sword"),
				Items.DIAMOND_SWORD,
				() -> "sword".equals(session.getSelectedKit()),
				button -> {
					session.setSelectedKit("sword");
					updateButtons();
				}));
		uhcButton = addRenderableWidget(new UiWidgets.ItemButton(
				contentX + kitWidth + kitGap, kitY, kitWidth, 18,
				Component.literal("UHC"),
				Items.GOLDEN_APPLE,
				() -> "uhc".equals(session.getSelectedKit()),
				button -> {
					session.setSelectedKit("uhc");
					updateButtons();
				}));
		axeButton = addRenderableWidget(new UiWidgets.ItemButton(
				contentX + (kitWidth + kitGap) * 2, kitY, kitWidth, 18,
				Component.literal("Axe"),
				Items.DIAMOND_AXE,
				() -> "axe".equals(session.getSelectedKit()),
				button -> {
					session.setSelectedKit("axe");
					updateButtons();
				}));

		rankedButton = addRenderableWidget(new UiWidgets.ToggleButton(
				contentX, modeY, half, 18,
				Component.literal("Ranked"),
				session::isSelectedRanked,
				button -> {
					session.setSelectedRanked(true);
					updateButtons();
				}));
		unrankedButton = addRenderableWidget(new UiWidgets.ToggleButton(
				contentX + half + 6, modeY, half, 18,
				Component.literal("Unranked"),
				() -> !session.isSelectedRanked(),
				button -> {
					session.setSelectedRanked(false);
					updateButtons();
				}));

		actionButton = addRenderableWidget(UiWidgets.button(contentX, actionY, contentW, buttonHeight,
				Component.literal("Найти игру"), UiWidgets.ButtonStyle.PRIMARY, button -> onAction()));
		addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::onClose));

		updateButtons();
	}

	@Override
	public void tick() {
		super.tick();
		updateButtons();

		if (session.getState() == DuelSession.State.MATCH_FOUND
				&& minecraft.level == null
				&& !(minecraft.screen instanceof MatchFoundScreen)) {
			minecraft.setScreen(new MatchFoundScreen(session));
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (BetaAccessDialog.mouseClicked(this, event, session)) {
			return true;
		}
		if (confirmDialog.isOpen()) {
			confirmDialog.mouseClicked(this, event);
			return true;
		}
		if (DuelInviteToastOverlay.mouseClicked(this, event, session)
				|| FriendRequestToastOverlay.mouseClicked(this, event, session)) {
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public void onClose() {
		if (BetaAccessDialog.isOpen(session)) {
			session.dismissBetaAccessDialog();
			return;
		}
		if (confirmDialog.isOpen()) {
			confirmDialog.close();
			return;
		}
		if (session.getState() == DuelSession.State.IN_QUEUE) {
			confirmDialog.open("Отменить поиск игры и выйти?", "Выйти", "Остаться",
					this::leaveQueueAndExit);
			return;
		}
		exitScreen();
	}

	private void leaveQueueAndExit() {
		session.leaveQueue();
		exitScreen();
	}

	private void exitScreen() {
		if (minecraft != null) {
			minecraft.setScreen(minecraft.level == null ? new DuelHubScreen(session) : null);
		}
	}

	private void onAction() {
		if (!session.checkBetaAccess()) {
			return;
		}
		if (session.isAuthFailed()) {
			session.retryAuth();
			updateButtons();
			return;
		}
		if (!session.isAuthenticated()) {
			session.ensureAuthenticatedAsync();
			updateButtons();
			return;
		}

		DuelSession.State state = session.getState();
		switch (state) {
			case IDLE -> {
				if (session.isSelectedRanked() && !session.isRankedOpen()) {
					updateButtons();
					return;
				}
				session.enterQueue();
			}
			case IN_QUEUE -> session.leaveQueue();
			case MATCH_FOUND -> minecraft.setScreen(new MatchFoundScreen(session));
			case POST_MATCH -> {
				if (session.getLastFinished() != null) {
					minecraft.setScreen(new MatchResultScreen(session, session.getLastFinished()));
				}
			}
			default -> {
				// Connecting / in-match states have no queue action.
			}
		}
		updateButtons();
	}

	private void updateButtons() {
		if (swordButton == null || uhcButton == null || axeButton == null || rankedButton == null
				|| unrankedButton == null || actionButton == null) {
			return;
		}

		DuelSession.State state = session.getState();
		boolean idle = state == DuelSession.State.IDLE;

		swordButton.active = idle;
		uhcButton.active = idle;
		axeButton.active = idle;
		rankedButton.active = idle;
		unrankedButton.active = idle;

		if (session.isBetaAccessBlocked()) {
			actionButton.setMessage(Component.literal("Доступ к альфе"));
			actionButton.setStyle(UiWidgets.ButtonStyle.SECONDARY);
			actionButton.active = true;
			return;
		}
		if (session.isAuthFailed()) {
			actionButton.setMessage(Component.literal("Повторить вход"));
			actionButton.setStyle(UiWidgets.ButtonStyle.SECONDARY);
			actionButton.active = !session.isAuthInProgress();
			return;
		}
		if (!session.isAuthenticated()) {
			actionButton.setMessage(Component.literal(session.isAuthInProgress() ? "Авторизация..." : "Войти"));
			actionButton.setStyle(UiWidgets.ButtonStyle.SECONDARY);
			actionButton.active = !session.isAuthInProgress();
			return;
		}

		switch (state) {
			case IDLE -> {
				if (session.isSelectedRanked() && !session.isRankedOpen()) {
					actionButton.setMessage(Component.literal("Ранкед закрыт"));
					actionButton.setStyle(UiWidgets.ButtonStyle.SECONDARY);
					actionButton.active = false;
				} else {
					actionButton.setMessage(Component.literal("Найти игру"));
					actionButton.setStyle(UiWidgets.ButtonStyle.PRIMARY);
					actionButton.active = true;
				}
			}
			case IN_QUEUE -> {
				actionButton.setMessage(Component.literal("Отменить поиск"));
				actionButton.setStyle(UiWidgets.ButtonStyle.DANGER);
				actionButton.active = !session.isQueueActionPending();
			}
			case MATCH_FOUND -> {
				actionButton.setMessage(Component.literal("К матчу"));
				actionButton.setStyle(UiWidgets.ButtonStyle.SECONDARY);
				actionButton.active = true;
			}
			case CONNECTING -> {
				actionButton.setMessage(Component.literal("Подключение к матчу..."));
				actionButton.setStyle(UiWidgets.ButtonStyle.SECONDARY);
				actionButton.active = false;
			}
			case IN_MATCH -> {
				actionButton.setMessage(Component.literal("Матч идёт"));
				actionButton.setStyle(UiWidgets.ButtonStyle.SECONDARY);
				actionButton.active = false;
			}
			case POST_MATCH -> {
				actionButton.setMessage(Component.literal("Результаты матча"));
				actionButton.setStyle(UiWidgets.ButtonStyle.SECONDARY);
				actionButton.active = session.getLastFinished() != null;
			}
		}
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);

		int cx = width / 2;
		int contentX = cardX + 14;
		int contentW = Math.max(60, cardW - 28);

		graphics.drawCenteredString(font, "PPCR", cx, titleY, DuelTheme.TITLE);

		UiWidgets.ConnectionStatus conn = UiWidgets.connectionStatus(session);
		UiWidgets.drawStatusCentered(graphics, font, cx, statusY, conn.color, conn.text, contentW);

		// Ranked Hours caption at native 1.0 font scale. Closed status is always
		// visible; the schedule hint is shown while Ranked is selected.
		String schedule = session.getRankedSchedule();
		String rankedCaption = null;
		int rankedCaptionColor = DuelTheme.MUTED;
		if (!session.isRankedOpen()) {
			rankedCaption = schedule.isBlank() ? "Ранкед временно закрыт" : "Ранкед: " + schedule;
			rankedCaptionColor = DuelTheme.GOLD;
		} else if (session.isSelectedRanked() && !schedule.isBlank()) {
			rankedCaption = "Ранкед: " + schedule;
		}
		if (rankedCaption != null) {
			UiWidgets.drawCentered(graphics, font, rankedCaption, cx, scheduleY, contentW,
					rankedCaptionColor);
		}

		// Compact rating panel: ELO + calibration badge + winstreak only.
		int ratingX = contentX;
		int ratingPanelY = ratingY;
		DuelTheme.drawPanel(graphics, ratingX, ratingPanelY, contentW, ratingH);
		RestModels.ProfileResponse profile = session.getProfile();
		RestModels.Rating rating = session.getRating(session.getSelectedKit());
		boolean rankedMode = session.isSelectedRanked();
		if (rating != null) {
			if (!rankedMode) {
				// Unranked hides ELO and calibration: show neutral status plus
				// the separate unranked winstreak instead.
				UiWidgets.drawLeft(graphics, font, "Без рейтинга", ratingX + 10,
						ratingPanelY + (compact ? 5 : 8), contentW - 20, DuelTheme.MUTED);
				String winstreakText = "Серия побед: " + valueOrDash(rating.unrankedWinstreak);
				UiWidgets.drawLeft(graphics, font, winstreakText, ratingX + 10,
						ratingPanelY + (compact ? 16 : 23), contentW - 20, DuelTheme.TEXT);
			} else {
				String eloText = DuelTheme.formatElo(rating.elo);
				int eloX = ratingX + 10;
				int eloValueX = eloX + font.width("ELO ");
				int panelRight = ratingX + contentW - 8;
				String winstreakText = "Серия побед: " + valueOrDash(rating.currentWinstreak);
				boolean calibrating = !Boolean.TRUE.equals(rating.isCalibrated);
				String badge = calibrating ? DuelTheme.calibrationBadge(rating) : "";
				int badgeW = calibrating ? DuelTheme.badgeWidth(font, badge) : 0;
				int badgeX = Math.max(ratingX + 4, panelRight - badgeW);
				int winstreakMaxWidth = contentW - (10 + font.width("ELO ")
						+ font.width(eloText) + 6) - 10;

				if (calibrating) {
					int badgeY = ratingPanelY + (compact ? 2 : 4);
					DuelTheme.drawBadge(graphics, font, badgeX, badgeY, badge, DuelTheme.GOLD);
				}
				int eloY = ratingPanelY + (compact ? 16 : 21);
				graphics.drawString(font, "ELO", eloX, eloY, DuelTheme.MUTED, false);
				graphics.drawString(font, eloText, eloValueX, eloY, DuelTheme.GOLD, false);
				if (winstreakMaxWidth > 12) {
					UiWidgets.drawRight(graphics, font, winstreakText,
							ratingX + contentW - 10, eloY, winstreakMaxWidth, DuelTheme.TEXT);
				}
			}
		} else {
			String text;
			int color;
			if (profile == null) {
				text = session.isProfileLoading() ? "Загрузка профиля..." : "Профиль недоступен";
				color = session.isProfileLoading() ? DuelTheme.MUTED : DuelTheme.RED;
			} else {
				text = rankedMode ? "ELO —" : "Без рейтинга";
				color = DuelTheme.MUTED;
			}
			UiWidgets.drawLeft(graphics, font, text, ratingX + 10, ratingPanelY + (ratingH - 9) / 2,
					contentW - 20, color);
		}

		// Queue state / timer indicator.
		String stateText;
		int stateColor;
		DuelSession.State state = session.getState();
		String kitLabel = DuelTheme.kitLabel(session.getSelectedKit());
		String modeLabel = session.isSelectedRanked() ? "Ranked" : "Unranked";
		if (state == DuelSession.State.IN_QUEUE) {
			long enteredAt = session.getQueueEnteredAtMs();
			WsModels.QueueStatus queueStatus = session.getQueueStatus();
			if (enteredAt <= 0 && queueStatus != null) {
				enteredAt = TimeUtil.parseEpochMs(queueStatus.queuedAt);
			}
			long elapsedSeconds = enteredAt > 0
					? Math.max(0L, (System.currentTimeMillis() - enteredAt) / 1000L)
					: 0L;
			stateText = buildInQueueText(queueStatus, elapsedSeconds, session.isSelectedRanked());
			stateColor = DuelTheme.YELLOW;
		} else if (state == DuelSession.State.IDLE) {
			if (!session.isRankedOpen() && session.isSelectedRanked()) {
				stateText = "Ранкед закрыт — доступен Unranked";
				stateColor = DuelTheme.GOLD;
			} else {
				stateText = "Готов к поиску: " + kitLabel + "  •  " + modeLabel;
				stateColor = DuelTheme.TEXT;
			}
		} else if (state == DuelSession.State.MATCH_FOUND) {
			stateText = "Матч найден! Подтвердите участие.";
			stateColor = DuelTheme.GOLD;
		} else if (state == DuelSession.State.CONNECTING) {
			stateText = "Подключение к серверу матча...";
			stateColor = DuelTheme.YELLOW;
		} else if (state == DuelSession.State.IN_MATCH) {
			stateText = "Вы находитесь в матче.";
			stateColor = DuelTheme.GREEN;
		} else {
			stateText = "Матч завершён.";
			stateColor = DuelTheme.GOLD;
		}
		if (session.isBetaAccessBlocked()) {
			stateText = "Доступ ограничен: закрытая альфа";
			stateColor = DuelTheme.RED;
		}
		UiWidgets.drawCentered(graphics, font, stateText, cx, stateY, contentW, stateColor);

		String status = session.getStatusMessage();
		if (!compact && status != null && !status.isBlank() && messageY + 9 <= cardY + cardH - 2) {
			UiWidgets.drawCentered(graphics, font, status, cx, messageY, contentW, DuelTheme.YELLOW);
		}

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		BetaAccessDialog.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		confirmDialog.render(graphics, font, this, mouseX, mouseY);
	}

	private String buildInQueueText(WsModels.QueueStatus queueStatus, long elapsedSeconds, boolean ranked) {
		String timer = TimeUtil.formatDurationSeconds(elapsedSeconds);
		if (!ranked) {
			return "В очереди: " + timer + " · Без учёта ELO";
		}
		if (queueStatus != null && queueStatus.currentDeltaElo != null) {
			return "В очереди: " + timer + " · Разброс: ±" + queueStatus.currentDeltaElo + " ELO";
		}
		if (queueStatus != null) {
			return "В очереди: " + timer + " · Любой ELO";
		}
		return "В очереди: " + timer;
	}

	private static String valueOrDash(Number value) {
		return value == null ? "—" : value.toString();
	}
}
