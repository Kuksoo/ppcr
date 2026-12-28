package net.project.ranked.client.gui;

import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.util.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.project.ranked.client.ClientLog;
import net.project.ranked.client.config.ClientSettings;
import net.project.ranked.client.state.DuelSession;

/**
 * Client preferences screen: notification toasts, duel invite policy,
 * notification sound, hub node ping, opt-in error reports and logs shortcut.
 * All text is rendered at the native 1.0 font scale.
 */
public final class SettingsScreen extends Screen {
	private final DuelSession session;
	private final Screen parent;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int contentX;
	private int contentW;
	private int titleY;
	private int toastsY;
	private int invitesY;
	private int soundY;
	private int pingY;
	private int telemetryY;
	private int captionY;
	private int statusY;
	private int logsY;
	private int labelMaxWidth;

	private String statusMessage;
	private boolean statusError;

	public SettingsScreen(DuelSession session, Screen parent) {
		super(Component.literal("Настройки"));
		this.session = session;
		this.parent = parent;
	}

	@Override
	protected void init() {
		ClientSettings settings = ClientSettings.get();
		int availableH = Math.max(120, height - 4);
		cardW = Math.max(160, Math.min(360, width - 12));
		int horizontalPad = 14;
		contentW = Math.max(80, cardW - horizontalPad * 2);

		int topOff = 30;
		int rowGap = 4;
		int captionHeight = 11;
		int statusHeight = 10;
		int logsGap = 3;
		int logsHeight = 16;
		int bottomPad = 10;
		int toastsOff = topOff;
		int invitesOff = toastsOff + 20 + rowGap;
		int soundOff = invitesOff + 20 + rowGap;
		int pingOff = soundOff + 20 + 1;
		int telemetryOff = pingOff + 20 + 1;
		int captionOff = telemetryOff + 20 + 1;
		int statusOff = captionOff + captionHeight;
		int logsOff = statusOff + statusHeight + logsGap;
		int desiredH = logsOff + logsHeight + bottomPad;
		if (availableH < desiredH) {
			rowGap = 2;
			captionHeight = 10;
			statusHeight = 9;
			logsGap = 2;
			bottomPad = 6;
			topOff = 26;
			toastsOff = topOff;
			invitesOff = toastsOff + 20 + rowGap;
			soundOff = invitesOff + 20 + rowGap;
			pingOff = soundOff + 20;
			telemetryOff = pingOff + 20;
			captionOff = telemetryOff + 20;
			statusOff = captionOff + captionHeight;
			logsOff = statusOff + statusHeight + logsGap;
			desiredH = logsOff + logsHeight + bottomPad;
		}

		cardH = Math.min(availableH, desiredH);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;
		contentX = cardX + horizontalPad;
		titleY = cardY + 10;
		toastsY = cardY + toastsOff;
		invitesY = cardY + invitesOff;
		soundY = cardY + soundOff;
		pingY = cardY + pingOff;
		telemetryY = cardY + telemetryOff;
		captionY = cardY + captionOff;
		statusY = cardY + statusOff;
		logsY = cardY + logsOff;

		int choiceW = Math.max(64, Math.min(110,
				Math.max(font.width("Не в бою"), font.width("От друзей")) + 18));
		int choiceH = 16;
		labelMaxWidth = Math.max(20, contentW - choiceW - 8);

		addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::onClose));

		addRenderableWidget(UiWidgets.button(
				contentX + contentW - choiceW, toastsY + (20 - choiceH) / 2, choiceW, choiceH,
				Component.literal(toastsLabel(settings.getToastsMode())),
				UiWidgets.ButtonStyle.SECONDARY,
				button -> {
					settings.setToastsMode(settings.getToastsMode().next());
					button.setMessage(Component.literal(toastsLabel(settings.getToastsMode())));
				}));
		addRenderableWidget(UiWidgets.button(
				contentX + contentW - choiceW, invitesY + (20 - choiceH) / 2, choiceW, choiceH,
				Component.literal(inviteLabel(settings.getInvitePolicy())),
				UiWidgets.ButtonStyle.SECONDARY,
				button -> {
					settings.setInvitePolicy(settings.getInvitePolicy().next());
					button.setMessage(Component.literal(inviteLabel(settings.getInvitePolicy())));
				}));

		addRenderableWidget(new UiWidgets.CheckboxRow(
				contentX, soundY, contentW, 20,
				Component.literal("Звук уведомлений"),
				settings::isSoundEnabled,
				button -> settings.setSoundEnabled(!settings.isSoundEnabled())));
		addRenderableWidget(new UiWidgets.CheckboxRow(
				contentX, pingY, contentW, 20,
				Component.literal("Показывать пинг игровой ноды в хабе"),
				settings::isShowNodePing,
				button -> settings.setShowNodePing(!settings.isShowNodePing())));
		addRenderableWidget(new UiWidgets.CheckboxRow(
				contentX, telemetryY, contentW, 20,
				Component.literal("Отправлять отчёты об ошибках"),
				settings::isTelemetryEnabled,
				button -> settings.setTelemetryEnabled(!settings.isTelemetryEnabled())));

		int logsW = Math.min(contentW,
				Math.max(100, font.width("Открыть папку логов") + 24));
		int logsX = contentX + (contentW - logsW) / 2;
		addRenderableWidget(UiWidgets.button(
				logsX, logsY, logsW, logsHeight,
				Component.literal("Открыть папку логов"),
				UiWidgets.ButtonStyle.SECONDARY,
				button -> openLogsFolder()));
	}

	private static String toastsLabel(ClientSettings.ToastsMode mode) {
		if (mode == null) {
			return "Все";
		}
		return switch (mode) {
			case ALL -> "Все";
			case NOT_IN_MATCH -> "Не в бою";
			case OFF -> "Выкл";
		};
	}

	private static String inviteLabel(ClientSettings.InvitePolicy policy) {
		if (policy == null) {
			return "От всех";
		}
		return switch (policy) {
			case ALL -> "От всех";
			case FRIENDS -> "От друзей";
			case NONE -> "Ни от кого";
		};
	}

	private void openLogsFolder() {
		Path logsDir;
		try {
			logsDir = FabricLoader.getInstance().getGameDir().resolve("logs");
		} catch (Throwable t) {
			logsDir = null;
		}
		if (logsDir == null) {
			statusMessage = "Не удалось определить папку логов";
			statusError = true;
			session.showSystemToast(statusMessage, SystemToastOverlay.Kind.ERROR);
			return;
		}
		try {
			Files.createDirectories(logsDir);
			Util.getPlatform().openPath(logsDir);
			statusMessage = "Открыто: " + logsDir;
			statusError = false;
			session.showSystemToast(statusMessage, SystemToastOverlay.Kind.SUCCESS);
		} catch (Throwable t) {
			statusMessage = "Не удалось открыть. Путь: " + logsDir;
			statusError = true;
			session.showSystemToast(statusMessage, SystemToastOverlay.Kind.ERROR);
			ClientLog.warn("SETTINGS", "Could not open logs folder " + logsDir + ": "
					+ t.getMessage());
		}
	}

	@Override
	public void onClose() {
		if (minecraft != null) {
			minecraft.setScreen(parent != null ? parent : new DuelHubScreen(session));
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

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);
		int cx = width / 2;
		graphics.drawCenteredString(font, "НАСТРОЙКИ", cx, titleY, DuelTheme.TITLE);

		UiWidgets.drawLeft(graphics, font, "Уведомления (тосты)", contentX + 2, toastsY + 6,
				labelMaxWidth, DuelTheme.TEXT);
		UiWidgets.drawLeft(graphics, font, "Вызовы на дуэль", contentX + 2, invitesY + 6,
				labelMaxWidth, DuelTheme.TEXT);
		UiWidgets.drawLeft(graphics, font,
				"Только технические ошибки мода, без личных данных. По умолчанию выключено.",
				contentX + 20, captionY, Math.max(20, contentW - 20), DuelTheme.MUTED);

		if (statusMessage != null && !statusMessage.isBlank()) {
			UiWidgets.drawCentered(graphics, font, statusMessage, cx, statusY, contentW,
					statusError ? DuelTheme.RED : DuelTheme.GOOD);
		}

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
	}
}
