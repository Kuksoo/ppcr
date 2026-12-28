package net.project.ranked.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.project.ranked.client.model.WsModels;
import net.project.ranked.client.state.DuelSession;
import net.project.ranked.client.util.TimeUtil;

/**
 * Post-match summary shown after {@code MATCH_FINISHED} and disconnect from
 * the match server: result, ELO change and re-queue action.
 */
public final class MatchResultScreen extends Screen {
	private final DuelSession session;
	private final WsModels.MatchFinished finished;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int titleY;
	private int metaY;
	private int eloY;
	private int opponentY;
	private int durationY;
	private int statusY;

	public MatchResultScreen(DuelSession session, WsModels.MatchFinished finished) {
		super(Component.literal("Результат матча"));
		this.session = session;
		this.finished = finished;
	}

	@Override
	protected void init() {
		int availableH = Math.max(120, height - 4);
		boolean compact = availableH < 190;
		boolean showElo = finished != null && !Boolean.FALSE.equals(finished.isRanked);
		int buttonHeight = compact ? 18 : 20;
		int buttonGap = compact ? 4 : 6;
		int bottomPad = compact ? 4 : 6;

		int titleOff = compact ? 8 : 14;
		int metaOff = titleOff + (compact ? 13 : 16);
		int eloOff = metaOff + (compact ? 13 : 16);
		int opponentOff = showElo
				? eloOff + (compact ? 13 : 16)
				: metaOff + (compact ? 13 : 16);
		int durationOff = opponentOff + (compact ? 13 : 16);
		int statusOff = durationOff + (compact ? 13 : 16);
		int contentBottom = statusOff + 9;
		int buttonBlock = buttonHeight * 2 + buttonGap;
		int gapAboveButtons = compact ? 6 : 8;
		int desiredH = contentBottom + gapAboveButtons + buttonBlock + bottomPad;

		cardW = Math.max(140, Math.min(300, width - 12));
		cardH = Math.min(availableH, desiredH);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;

		int contentX = cardX + 14;
		int contentW = Math.max(60, cardW - 28);
		int secondY = cardY + cardH - bottomPad - buttonHeight;
		int firstY = secondY - buttonGap - buttonHeight;

		titleY = cardY + titleOff;
		metaY = cardY + metaOff;
		eloY = cardY + eloOff;
		opponentY = cardY + opponentOff;
		durationY = cardY + durationOff;
		statusY = cardY + statusOff;

		addRenderableWidget(UiWidgets.button(contentX, firstY, contentW, buttonHeight,
				Component.literal("Назад в очередь"), UiWidgets.ButtonStyle.PRIMARY, button -> {
					session.dismissPostMatch();
					minecraft.setScreen(new DuelQueueScreen(session));
				}));

		addRenderableWidget(UiWidgets.button(contentX, secondY, contentW, buttonHeight,
				Component.literal("В главное меню"), UiWidgets.ButtonStyle.SECONDARY, button -> {
					session.dismissPostMatch();
					minecraft.setScreen(new DuelHubScreen(session));
				}));
	}

	@Override
	public void onClose() {
		session.dismissPostMatch();
		if (minecraft != null) {
			minecraft.setScreen(new DuelHubScreen(session));
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (DuelInviteToastOverlay.mouseClicked(this, event, session)
				|| FriendRequestToastOverlay.mouseClicked(this, event, session)) {
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	private String resolveSelfUuid() {
		String selfUuid = session.getSelfUuid();
		if (selfUuid != null && !selfUuid.isBlank()) {
			return selfUuid;
		}
		Minecraft client = Minecraft.getInstance();
		if (client != null && client.getUser() != null && client.getUser().getProfileId() != null) {
			return client.getUser().getProfileId().toString();
		}
		return null;
	}

	private WsModels.Participant findSelfParticipant() {
		if (finished == null || finished.participants == null) {
			return null;
		}
		String selfUuid = resolveSelfUuid();
		if (selfUuid == null) {
			return null;
		}
		for (WsModels.Participant participant : finished.participants) {
			if (participant != null && participant.playerUuid != null
					&& participant.playerUuid.equalsIgnoreCase(selfUuid)) {
				return participant;
			}
		}
		return null;
	}

	private WsModels.Participant findOpponentParticipant() {
		if (finished == null || finished.participants == null) {
			return null;
		}
		String selfUuid = resolveSelfUuid();
		for (WsModels.Participant participant : finished.participants) {
			if (participant == null) {
				continue;
			}
			if (selfUuid == null || participant.playerUuid == null
					|| !participant.playerUuid.equalsIgnoreCase(selfUuid)) {
				return participant;
			}
		}
		return null;
	}

	private String resolveOutcome(WsModels.Participant self) {
		if (self != null && self.result != null && !self.result.isBlank()) {
			return self.result;
		}
		if (finished == null) {
			return null;
		}
		String selfUuid = resolveSelfUuid();
		if (selfUuid == null) {
			return null;
		}
		if (selfUuid.equalsIgnoreCase(finished.winnerUuid)) {
			return "WIN";
		}
		if (selfUuid.equalsIgnoreCase(finished.loserUuid)) {
			return "LOSS";
		}
		return null;
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);

		int cx = width / 2;
		int contentW = Math.max(60, cardW - 28);

		WsModels.Participant self = findSelfParticipant();
		String outcome = resolveOutcome(self);

		String title;
		int titleColor;
		if ("WIN".equalsIgnoreCase(outcome)) {
			title = "ПОБЕДА";
			titleColor = DuelTheme.GREEN;
		} else if ("LOSS".equalsIgnoreCase(outcome)) {
			title = "ПОРАЖЕНИЕ";
			titleColor = DuelTheme.RED;
		} else {
			title = "МАТЧ ЗАВЕРШЁН";
			titleColor = DuelTheme.GOLD;
		}
		graphics.drawCenteredString(font, title, cx, titleY, titleColor);

		if (finished == null) {
			UiWidgets.drawCentered(graphics, font, "Нет данных о матче", cx, metaY + 16,
					contentW, DuelTheme.MUTED);
		} else {
			String kitLabel = DuelTheme.kitLabel(finished.kitId);
			boolean ranked = !Boolean.FALSE.equals(finished.isRanked);
			String meta = "Кит: " + kitLabel + "  •  " + (ranked ? "Ranked" : "Unranked");
			UiWidgets.drawCentered(graphics, font, meta, cx, metaY, contentW, DuelTheme.TEXT);

			// ELO change (ranked matches only).
			if (ranked) {
				String eloLine;
				int eloColor = DuelTheme.GOLD;
				Integer before = self == null ? null : self.eloBefore;
				Integer after = self == null ? null : self.eloAfter;
				Integer change = self == null ? null : self.eloChange;
				if (before != null || after != null) {
					if (change == null && before != null && after != null) {
						change = after - before;
					}
					eloLine = "ELO: " + valueOrDash(before) + " -> " + valueOrDash(after)
							+ (change != null ? "  (" + TimeUtil.formatSigned(change) + ")" : "");
					if (change != null) {
						eloColor = change >= 0 ? DuelTheme.GREEN : DuelTheme.RED;
					}
				} else {
					eloLine = "ELO: —";
				}
				UiWidgets.drawCentered(graphics, font, eloLine, cx, eloY, contentW, eloColor);
			}

			// Opponent name only.
			WsModels.Participant opponent = findOpponentParticipant();
			if (opponent != null) {
				String oppName = opponent.username != null && !opponent.username.isBlank()
						? opponent.username
						: shortId(opponent.playerUuid);
				UiWidgets.drawCentered(graphics, font, "Соперник: " + oppName, cx, opponentY,
						contentW, DuelTheme.TEXT);
			}

			if (finished.durationSeconds != null) {
				String duration = "Длительность: " + TimeUtil.formatDuration(finished.durationSeconds);
				UiWidgets.drawCentered(graphics, font, duration, cx, durationY, contentW, DuelTheme.MUTED);
			}
		}

		String status = session.getStatusMessage();
		if (status != null && !status.isBlank()) {
			UiWidgets.drawCentered(graphics, font, status, cx, statusY, contentW, DuelTheme.YELLOW);
		}

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
	}

	private static String valueOrDash(Number value) {
		return value == null ? "—" : value.toString();
	}

	private static String shortId(String id) {
		if (id == null || id.isBlank()) {
			return "—";
		}
		String trimmed = id.trim();
		return trimmed.length() > 8 ? trimmed.substring(0, 8) : trimmed;
	}
}
