package net.project.ranked.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.project.ranked.client.state.DuelSession;

/**
 * Recent matches of the current player
 * ({@code GET /api/v1/matches/history}) rendered as a table with kit filter,
 * hover highlight, pagination and click-through to the match details screen.
 */
public final class MatchHistoryScreen extends Screen {
	private final DuelSession session;
	private final MatchHistoryPanel panel;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int contentX;
	private int contentW;
	private int titleY;
	private int panelY;
	private int panelH;

	public MatchHistoryScreen(DuelSession session) {
		super(Component.literal("История матчей"));
		this.session = session;
		this.panel = new MatchHistoryPanel(session, this);
	}

	@Override
	protected void init() {
		session.ensureAuthenticatedAsync();
		if (session.isAuthenticated()) {
			session.refreshProfileAsync();
		}

		int availableH = Math.max(120, height - 4);
		cardW = Math.max(220, Math.min(400, width - 10));
		cardH = Math.min(availableH, 218);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;
		contentX = cardX + 12;
		contentW = Math.max(60, cardW - 24);

		boolean compact = cardH < 206;
		titleY = cardY + (compact ? 8 : 10);
		panelY = cardY + (compact ? 21 : 24);
		panelH = Math.max(20, cardY + cardH - 6 - panelY);
		panel.setBounds(contentX, panelY, contentW, panelH);

		addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::onClose));
		panel.ensureLoaded();
	}

	@Override
	public void tick() {
		super.tick();
		panel.tick(true);
	}

	@Override
	public void onClose() {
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
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		return panel.mouseClicked(event);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);

		int cx = width / 2;
		graphics.drawCenteredString(font, "ИСТОРИЯ МАТЧЕЙ", cx, titleY, DuelTheme.TITLE);

		panel.setBounds(contentX, panelY, contentW, panelH);
		panel.render(graphics, font, mouseX, mouseY);

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
	}
}
