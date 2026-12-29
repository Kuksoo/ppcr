package net.project.ranked.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.model.WsModels;
import net.project.ranked.client.state.DuelSession;
import net.project.ranked.client.util.TimeUtil;
import static net.project.ranked.client.gui.UiWidgets.valueOrDash;

/**
 * Post-match summary shown after {@code MATCH_FINISHED} and disconnect from
 * the match server: result, ELO change and re-queue action.
 */
public final class MatchResultScreen extends Screen {
	private static final long RANK_ANIMATION_PAUSE_MS = 350L;
	private static final long RANK_ANIMATION_DURATION_MS = 650L;

	private enum RankChange {
		PROMOTE,
		DEMOTE,
		UNCHANGED,
		CALIBRATION,
		UNKNOWN
	}

	private record RankView(RankChange change, RankTier oldTier, RankTier newTier, int newElo,
			int matchesPlayed) {
	}

	private final DuelSession session;
	private final WsModels.MatchFinished finished;
	private final long openedAtMs = System.currentTimeMillis();
	private boolean rankSoundPlayed;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int titleY;
	private int metaY;
	private int eloY;
	private int rankCaptionY;
	private int rankSlotY;
	private int rankSlotHeight;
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
		boolean compact = availableH < 216;
		boolean showElo = finished != null && !Boolean.FALSE.equals(finished.isRanked);
		int buttonHeight = compact ? 18 : 20;
		int buttonGap = compact ? 4 : 6;
		int bottomPad = compact ? 4 : 6;
		int lineStep = compact ? 13 : 16;

		int titleOff = compact ? 8 : 14;
		int metaOff = titleOff + lineStep;
		int eloOff = metaOff + lineStep;
		int rankCaptionOff = eloOff + lineStep;
		int rankSlotOff = rankCaptionOff + 10;
		int slotHeight = compact ? 24 : 28;
		int opponentOff = showElo
				? rankSlotOff + slotHeight + (compact ? 5 : 7)
				: metaOff + lineStep;
		int durationOff = opponentOff + lineStep;
		int statusOff = durationOff + lineStep;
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
		rankCaptionY = cardY + rankCaptionOff;
		rankSlotY = cardY + rankSlotOff;
		rankSlotHeight = slotHeight;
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

	private RankView resolveRankView(WsModels.Participant self) {
		RestModels.Rating cached = finished == null || finished.kitId == null
				? null
				: session.getRating(finished.kitId);
		Integer matchesPlayed = cached == null ? null : cached.matchesPlayed;
		if (matchesPlayed != null && matchesPlayed < DuelTheme.CALIBRATION_MATCHES) {
			return new RankView(RankChange.CALIBRATION, null, null, 0,
					Math.max(0, matchesPlayed));
		}
		Integer before = self == null ? null : self.eloBefore;
		Integer after = self == null ? null : self.eloAfter;
		if (before == null && after == null) {
			return new RankView(RankChange.UNKNOWN, null, null, 0, 0);
		}
		int oldElo = before != null ? before : after;
		int newElo = after != null ? after : before;
		RankTier oldTier = RankTier.fromElo(oldElo);
		RankTier newTier = RankTier.fromElo(newElo);
		if (newTier.ordinal() > oldTier.ordinal()) {
			return new RankView(RankChange.PROMOTE, oldTier, newTier, newElo, matchesPlayed == null ? 0 : matchesPlayed);
		}
		if (newTier.ordinal() < oldTier.ordinal()) {
			return new RankView(RankChange.DEMOTE, oldTier, newTier, newElo, matchesPlayed == null ? 0 : matchesPlayed);
		}
		return new RankView(RankChange.UNCHANGED, oldTier, newTier, newElo, matchesPlayed == null ? 0 : matchesPlayed);
	}

	private void renderRankSlot(GuiGraphics graphics, int contentX, int contentW, RankView view) {
		int slotX = contentX;
		int slotY = rankSlotY;
		int slotH = rankSlotHeight;
		int centerX = slotX + contentW / 2;
		DuelTheme.drawPanel(graphics, slotX, slotY, contentW, slotH);

		if (view.change() == RankChange.PROMOTE) {
			UiWidgets.drawCentered(graphics, font, "ПОВЫШЕНИЕ РАНГА", centerX, rankCaptionY,
					contentW, DuelTheme.GOOD);
		} else if (view.change() == RankChange.DEMOTE) {
			UiWidgets.drawCentered(graphics, font, "ПОНИЖЕНИЕ РАНГА", centerX, rankCaptionY,
					contentW, DuelTheme.BAD);
		}

		int clipLeft = slotX + 1;
		int clipTop = slotY + 1;
		int clipRight = slotX + contentW - 1;
		int clipBottom = slotY + slotH - 1;
		if (clipRight <= clipLeft || clipBottom <= clipTop) {
			return;
		}
		graphics.enableScissor(clipLeft, clipTop, clipRight, clipBottom);
		try {
			switch (view.change()) {
				case CALIBRATION -> {
					int rowY = slotY + Math.max(1, (slotH - 21) / 2);
					graphics.drawCenteredString(font, "Калибровка", centerX, rowY, DuelTheme.GOLD);
					float progress = Math.max(0.0F, Math.min(1.0F,
							view.matchesPlayed() / (float) DuelTheme.CALIBRATION_MATCHES));
					UiWidgets.drawProgressBar(graphics, slotX + 10, slotY + slotH - 6,
							Math.max(0, contentW - 20), 3, progress, DuelTheme.GOLD);
				}
				case UNKNOWN -> {
					int rowY = slotY + Math.max(0, (slotH - 8) / 2);
					graphics.drawCenteredString(font, "—", centerX, rowY, DuelTheme.MUTED);
				}
				case UNCHANGED -> {
					int rowY = slotY + Math.max(1, (slotH - 21) / 2);
					drawRankRow(graphics, view.newTier(), centerX, rowY, 1.0F);
					if (view.newTier() != null) {
						UiWidgets.drawProgressBar(graphics, slotX + 10, slotY + slotH - 6,
								Math.max(0, contentW - 20), 3,
								view.newTier().progressToNext(view.newElo()), view.newTier().color());
					}
				}
				case PROMOTE, DEMOTE -> {
					long elapsed = Math.max(0L, System.currentTimeMillis() - openedAtMs);
					float raw = elapsed <= RANK_ANIMATION_PAUSE_MS
							? 0.0F
							: Math.min(1.0F, (elapsed - RANK_ANIMATION_PAUSE_MS)
									/ (float) RANK_ANIMATION_DURATION_MS);
					float eased = 1.0F - (float) Math.pow(1.0F - raw, 3.0);
					if (elapsed >= RANK_ANIMATION_PAUSE_MS) {
						playRankSoundOnce(view.change() == RankChange.PROMOTE);
					}
					boolean promote = view.change() == RankChange.PROMOTE;
					int rowBase = slotY + (slotH - 16) / 2;
					int offset = Math.round(eased * slotH);
					int oldY = promote ? rowBase + offset : rowBase - offset;
					int newY = promote ? rowBase - (slotH - offset) : rowBase + (slotH - offset);
					drawRankRow(graphics, view.oldTier(), centerX, oldY, 1.0F - eased);
					drawRankRow(graphics, view.newTier(), centerX, newY, eased);
				}
			}
		} finally {
			graphics.disableScissor();
		}
	}

	private void drawRankRow(GuiGraphics graphics, RankTier tier, int centerX, int rowY, float alpha) {
		if (tier == null || alpha <= 0.0F) {
			return;
		}
		float clamped = Math.max(0.0F, Math.min(1.0F, alpha));
		String label = tier.displayName();
		int totalW = 16 + 5 + font.width(label);
		int startX = centerX - totalW / 2;
		graphics.renderItem(new ItemStack(tier.iconItem()), startX, rowY);
		if (clamped < 0.999F) {
			int maskAlpha = Math.round((1.0F - clamped) * 255.0F);
			int maskColor = (maskAlpha << 24) | (DuelTheme.PANEL_BG & 0x00FFFFFF);
			graphics.fill(startX, rowY, startX + 16, rowY + 16, maskColor);
		}
		graphics.drawString(font, label, startX + 21, rowY + 4,
				withAlpha(tier.color(), clamped), false);
	}

	private void playRankSoundOnce(boolean promote) {
		if (rankSoundPlayed) {
			return;
		}
		rankSoundPlayed = true;
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.getSoundManager() == null) {
			return;
		}
		if (promote) {
			client.getSoundManager().play(
					SimpleSoundInstance.forUI(SoundEvents.PLAYER_LEVELUP, 1.0F, 0.35F));
		} else {
			client.getSoundManager().play(
					SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.65F, 0.30F));
		}
	}

	private static int withAlpha(int argb, float alpha) {
		float clamped = Math.max(0.0F, Math.min(1.0F, alpha));
		int baseAlpha = (argb >>> 24) & 0xFF;
		int resolvedAlpha = Math.round(baseAlpha * clamped);
		return (resolvedAlpha << 24) | (argb & 0x00FFFFFF);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);

		int cx = width / 2;
		int contentX = cardX + 14;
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
				renderRankSlot(graphics, contentX, contentW, resolveRankView(self));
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

	private static String shortId(String id) {
		if (id == null || id.isBlank()) {
			return "—";
		}
		String trimmed = id.trim();
		return trimmed.length() > 8 ? trimmed.substring(0, 8) : trimmed;
	}
}
