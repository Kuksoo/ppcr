package net.project.ranked.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.project.ranked.client.state.DuelSession;

/**
 * Direct duel invite kit picker opened from player search, friends or another
 * player's profile. Selecting a kit highlights it; the invite is only sent
 * after pressing "Отправить вызов".
 */
public final class InviteKitScreen extends Screen {
	private static final int CARD_DESIRED_HEIGHT = 124;

	private final DuelSession session;
	private final String targetUuid;
	private final String targetUsername;
	private final Screen parent;

	private String selectedKit;
	private boolean showHp;
	private String statusMessage;
	private boolean statusError;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int contentX;
	private int contentW;
	private int titleY;
	private int targetY;
	private int kitsY;
	private int hpY;
	private int statusY;
	private int buttonY;
	private int buttonHeight;

	private UiWidgets.ItemButton swordButton;
	private UiWidgets.ItemButton uhcButton;
	private UiWidgets.ItemButton axeButton;
	private UiWidgets.CheckboxRow hpToggle;
	private Button sendButton;

	public InviteKitScreen(DuelSession session, String targetUuid, String targetUsername, Screen parent) {
		super(Component.literal("Вызов на дуэль"));
		this.session = session;
		this.targetUuid = targetUuid == null ? "" : targetUuid.trim();
		this.targetUsername = targetUsername == null || targetUsername.isBlank() ? "—" : targetUsername;
		this.parent = parent;
	}

	@Override
	protected void init() {
		int availableH = Math.max(100, height - 4);
		cardW = Math.max(170, Math.min(260, width - 12));
		cardH = Math.min(availableH, CARD_DESIRED_HEIGHT);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;
		contentX = cardX + 14;
		contentW = Math.max(60, cardW - 28);

		titleY = cardY + 10;
		targetY = cardY + 24;
		kitsY = cardY + 38;
		hpY = cardY + 62;
		statusY = cardY + 86;
		buttonHeight = 18;
		buttonY = cardY + 98;

		int gap = 4;
		int kitWidth = Math.max(20, (contentW - gap * 2) / 3);
		int kitsRowWidth = kitWidth * 3 + gap * 2;
		int kitsX = contentX + Math.max(0, (contentW - kitsRowWidth) / 2);
		swordButton = addRenderableWidget(new UiWidgets.ItemButton(
				kitsX, kitsY, kitWidth, 18,
				Component.literal("Sword"),
				DuelTheme.kitIcon("sword"),
				() -> "sword".equals(selectedKit),
				button -> selectKit("sword")));
		uhcButton = addRenderableWidget(new UiWidgets.ItemButton(
				kitsX + kitWidth + gap, kitsY, kitWidth, 18,
				Component.literal("UHC"),
				DuelTheme.kitIcon("uhc"),
				() -> "uhc".equals(selectedKit),
				button -> selectKit("uhc")));
		axeButton = addRenderableWidget(new UiWidgets.ItemButton(
				kitsX + (kitWidth + gap) * 2, kitsY, kitWidth, 18,
				Component.literal("Axe"),
				DuelTheme.kitIcon("axe"),
				() -> "axe".equals(selectedKit),
				button -> selectKit("axe")));

		hpToggle = addRenderableWidget(new UiWidgets.CheckboxRow(
				contentX, hpY, contentW, 20,
				Component.literal("Показывать ХП над головой"),
				() -> showHp,
				button -> toggleHp()));

		sendButton = addRenderableWidget(UiWidgets.button(contentX, buttonY, contentW, buttonHeight,
				Component.literal("Отправить вызов"), UiWidgets.ButtonStyle.PRIMARY,
				button -> sendInvite()));

		addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::onClose));
		updateButtons();
	}

	private void selectKit(String kitId) {
		selectedKit = kitId;
		statusMessage = null;
		statusError = false;
		updateButtons();
	}

	private void toggleHp() {
		showHp = !showHp;
		statusMessage = null;
		statusError = false;
		updateButtons();
	}

	private void sendInvite() {
		if (!session.checkBetaAccess()) {
			return;
		}
		if (selectedKit == null) {
			return;
		}
		if (targetUuid.isBlank()) {
			showError("Некорректный игрок");
			return;
		}
		if (!session.sendDuelInvite(targetUuid, selectedKit, showHp)) {
			statusMessage = "Вызов не отправлен";
			statusError = true;
			updateButtons();
			return;
		}
		String name = targetUsername == null || targetUsername.isBlank() || "—".equals(targetUsername)
				? ""
				: targetUsername;
		String notice = name.isEmpty()
				? "Вызов отправлен игроку..."
				: "Вызов отправлен игроку " + name;
		session.showTransientNotice(notice, false);
		if (minecraft != null) {
			minecraft.setScreen(parent != null ? parent : new DuelHubScreen(session));
		}
	}

	private void showError(String message) {
		statusMessage = message;
		statusError = true;
		session.showSystemToast(message, SystemToastOverlay.Kind.ERROR);
	}

	private void updateButtons() {
		boolean active = !targetUuid.isBlank();
		if (swordButton != null) {
			swordButton.active = active;
		}
		if (uhcButton != null) {
			uhcButton.active = active;
		}
		if (axeButton != null) {
			axeButton.active = active;
		}
		if (hpToggle != null) {
			hpToggle.active = active;
		}
		if (sendButton != null) {
			sendButton.active = active && selectedKit != null && session.isWebSocketConnected()
					&& session.getState() != DuelSession.State.IN_MATCH;
		}
	}

	@Override
	public void tick() {
		super.tick();
		updateButtons();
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
		if (minecraft != null) {
			if (parent != null) {
				minecraft.setScreen(parent);
			} else {
				minecraft.setScreen(new DuelHubScreen(session));
			}
		}
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);
		int cx = width / 2;
		graphics.drawCenteredString(font, "ВЫЗОВ НА ДУЭЛЬ", cx, titleY, DuelTheme.TITLE);

		String opponentLabel = "Соперник: ";
		graphics.drawString(font, opponentLabel, contentX, targetY, DuelTheme.MUTED, false);
		int nameX = contentX + font.width(opponentLabel);
		int nameMaxWidth = Math.max(0, contentX + contentW - nameX);
		graphics.drawString(font, UiWidgets.fit(font, targetUsername, nameMaxWidth), nameX, targetY,
				DuelTheme.TITLE, false);

		String status = null;
		int statusColor = DuelTheme.MUTED;
		if (statusMessage != null && !statusMessage.isBlank()) {
			status = statusMessage;
			statusColor = statusError ? DuelTheme.RED : DuelTheme.GREEN;
		} else if (targetUuid.isBlank()) {
			status = "Некорректный игрок";
			statusColor = DuelTheme.RED;
		} else if (selectedKit != null && !session.isWebSocketConnected()) {
			status = "Нет соединения с сервером матчмейкинга";
			statusColor = DuelTheme.RED;
		} else if (session.getState() == DuelSession.State.IN_MATCH) {
			status = "Нельзя вызвать на дуэль во время матча";
			statusColor = DuelTheme.RED;
		} else if (selectedKit != null) {
			status = "Выбран кит: " + DuelTheme.kitLabel(selectedKit);
			statusColor = DuelTheme.GREEN;
		}
		if (status != null) {
			UiWidgets.drawCentered(graphics, font, status, cx, statusY, contentW, statusColor);
		}

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
	}
}
