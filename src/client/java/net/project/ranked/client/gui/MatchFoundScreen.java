package net.project.ranked.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.model.WsModels;
import net.project.ranked.client.state.DuelSession;
import net.project.ranked.client.util.TimeUtil;

/**
 * Modal shown on {@code MATCH_FOUND}: opponent info, accept countdown,
 * acceptance status and accept/decline actions.
 */
public final class MatchFoundScreen extends Screen {
	private final DuelSession session;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int titleY;
	private int metaY;
	private int opponentY;
	private int eloY;
	private int selfStatusY;
	private int opponentStatusY;
	private int countdownY;
	private int hintY;
	private int statusY;
	private int buttonHeight;
	private Button acceptButton;
	private Button declineButton;

	public MatchFoundScreen(DuelSession session) {
		super(Component.literal("Матч найден"));
		this.session = session;
		this.session.clearStatusMessage();
	}

	@Override
	protected void init() {
		int availableH = Math.max(120, height - 4);
		boolean compact = availableH < 196;
		cardW = Math.max(140, Math.min(320, width - 12));
		cardH = Math.min(availableH, compact ? 156 : 204);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;

		buttonHeight = compact ? 18 : 20;
		int contentX = cardX + 14;
		int contentW = Math.max(60, cardW - 28);
		int half = (contentW - 8) / 2;
		int buttonY = cardY + cardH - (compact ? 4 : 10) - buttonHeight;

		if (compact) {
			titleY = cardY + 8;
			metaY = cardY + 21;
			opponentY = cardY + 34;
			eloY = cardY + 47;
			selfStatusY = cardY + 60;
			opponentStatusY = cardY + 73;
			countdownY = cardY + 87;
			hintY = cardY + 101;
			statusY = cardY + 114;
		} else {
			titleY = cardY + 14;
			metaY = cardY + 30;
			opponentY = cardY + 48;
			eloY = cardY + 62;
			selfStatusY = cardY + 84;
			opponentStatusY = cardY + 98;
			countdownY = cardY + 116;
			hintY = cardY + 134;
			statusY = cardY + 152;
		}

		acceptButton = addRenderableWidget(UiWidgets.button(contentX, buttonY, half, buttonHeight,
				Component.literal("Принять"), UiWidgets.ButtonStyle.PRIMARY, button -> {
					session.sendMatchAccept(session.getMatchId());
					updateButtons();
				}));

		declineButton = addRenderableWidget(UiWidgets.button(contentX + half + 8, buttonY, half, buttonHeight,
				Component.literal("Отклонить"), UiWidgets.ButtonStyle.DANGER, button -> {
					session.sendMatchDecline(session.getMatchId());
					updateButtons();
				}));

		updateButtons();
	}

	@Override
	public void tick() {
		super.tick();

		DuelSession.State state = session.getState();
		if (state == DuelSession.State.IDLE || state == DuelSession.State.IN_QUEUE) {
			minecraft.setScreen(new DuelQueueScreen(session));
			return;
		}
		if (state == DuelSession.State.POST_MATCH && session.getLastFinished() != null) {
			minecraft.setScreen(new MatchResultScreen(session, session.getLastFinished()));
			return;
		}
		updateButtons();
	}

	@Override
	public boolean shouldCloseOnEsc() {
		return false;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (DuelInviteToastOverlay.mouseClicked(this, event, session)
				|| FriendRequestToastOverlay.mouseClicked(this, event, session)) {
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public void onClose() {
		// The modal must be resolved by accept/decline or a server event.
	}

	private void updateButtons() {
		if (acceptButton == null || declineButton == null) {
			return;
		}
		boolean hasMatch = session.getMatchId() != null && !session.getMatchId().isBlank();
		boolean selfAccepted = session.hasSelfAccepted();
		boolean allAccepted = session.isAllAccepted();
		boolean wsAvailable = session.isWebSocketConnected();

		acceptButton.setMessage(Component.literal(selfAccepted
				? "Принято"
				: (session.isAcceptActionPending() ? "Принятие..." : "Принять")));
		acceptButton.active = wsAvailable && hasMatch && !selfAccepted && !allAccepted
				&& !session.isAcceptActionPending();

		declineButton.setMessage(Component.literal(session.isDeclineActionPending() ? "Отклонение..." : "Отклонить"));
		declineButton.active = wsAvailable && hasMatch && !selfAccepted && !allAccepted
				&& !session.isDeclineActionPending();
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);

		int cx = width / 2;
		int contentW = Math.max(60, cardW - 28);

		graphics.drawCenteredString(font, "МАТЧ НАЙДЕН!", cx, titleY, DuelTheme.TITLE);

		WsModels.MatchFound found = session.getMatchFound();
		String kitId = found != null && found.kitId != null ? found.kitId : session.getSelectedKit();
		boolean ranked = found != null && found.isRanked != null ? found.isRanked : session.isSelectedRanked();
		String meta = "Кит: " + DuelTheme.kitLabel(kitId) + "  •  " + (ranked ? "Ranked" : "Unranked");
		UiWidgets.drawCentered(graphics, font, meta, cx, metaY, contentW, DuelTheme.TEXT);

		WsModels.Opponent opponent = session.getOpponent();
		if (opponent == null && found != null) {
			opponent = found.opponent;
		}
		String opponentName = opponent != null && opponent.username != null && !opponent.username.isBlank()
				? opponent.username
				: "Неизвестный игрок";
		String opponentLine = "Соперник: " + opponentName;
		if (opponent != null && opponent.elo != null) {
			opponentLine += "  (ELO " + opponent.elo + ")";
		}
		UiWidgets.drawCentered(graphics, font, opponentLine, cx, opponentY, contentW, DuelTheme.TEXT);

		RestModels.Rating rating = session.getRating(kitId);
		if (rating != null && rating.elo != null) {
			UiWidgets.drawCentered(graphics, font, "Ваш ELO: " + rating.elo, cx, eloY,
					contentW, DuelTheme.MUTED);
		}

		boolean selfAccepted = session.hasSelfAccepted();
		boolean opponentAccepted = session.isOpponentAccepted();
		boolean allAccepted = session.isAllAccepted();

		UiWidgets.drawStatusCentered(graphics, font, cx, selfStatusY,
				selfAccepted ? DuelTheme.GREEN : DuelTheme.YELLOW,
				selfAccepted ? "Вы подтвердили участие" : "Вы: ожидание подтверждения",
				contentW);
		UiWidgets.drawStatusCentered(graphics, font, cx, opponentStatusY,
				opponentAccepted ? DuelTheme.GREEN : DuelTheme.YELLOW,
				opponentAccepted ? "Соперник подтвердил участие" : "Соперник: ожидание подтверждения",
				contentW);

		long deadline = session.getAcceptDeadlineEpochMs();
		if (deadline <= 0 && found != null) {
			deadline = TimeUtil.parseEpochMs(found.acceptDeadlineAt);
		}
		long remaining = deadline > 0 ? deadline - System.currentTimeMillis() : -1L;
		if (deadline > 0) {
			if (remaining > 0) {
				String countdown = "До подтверждения: " + TimeUtil.formatCountdownSeconds(remaining) + " с";
				UiWidgets.drawCentered(graphics, font, countdown, cx, countdownY, contentW,
						remaining <= 5000L ? DuelTheme.RED : DuelTheme.GOLD);
			} else {
				UiWidgets.drawCentered(graphics, font, "Время подтверждения истекло", cx, countdownY,
						contentW, DuelTheme.RED);
			}
		}

		String hint = allAccepted
				? "Оба игрока подтвердили. Подключение к серверу матча..."
				: (selfAccepted ? "Ожидание подтверждения соперника..." : "Подтвердите участие, чтобы начать матч.");
		UiWidgets.drawCentered(graphics, font, hint, cx, hintY, contentW,
				allAccepted || selfAccepted ? DuelTheme.GREEN : DuelTheme.TEXT);

		String status = session.getStatusMessage();
		if (status != null && !status.isBlank()) {
			UiWidgets.drawCentered(graphics, font, status, cx, statusY, contentW, DuelTheme.RED);
		}

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
	}
}
