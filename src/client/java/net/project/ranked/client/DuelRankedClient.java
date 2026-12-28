package net.project.ranked.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;
import net.project.ranked.client.config.ClientConfig;
import net.project.ranked.client.config.ClientSettings;
import net.project.ranked.client.gui.BetaAccessDialog;
import net.project.ranked.client.gui.DuelHubScreen;
import net.project.ranked.client.gui.DuelInviteToastOverlay;
import net.project.ranked.client.gui.FriendRequestToastOverlay;
import net.project.ranked.client.gui.SystemToastOverlay;
import net.project.ranked.client.gui.UiWidgets;
import net.project.ranked.client.network.AuthPayload;
import net.project.ranked.client.state.DuelSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class DuelRankedClient implements ClientModInitializer {
	public static final String MOD_ID = "duel-ranked";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
	private static final String DUEL_BUTTON_TOOLTIP = "PPuchaRanked";
	private static final String MULTIPLAYER_LABEL = Component.translatable("menu.multiplayer").getString();

	private static volatile DuelSession session;

	@Override
	public void onInitializeClient() {
		installUncaughtExceptionLogger();
		try {
			initializeClient();
		} catch (RuntimeException | Error e) {
			ClientLog.error("INIT", "Duel Ranked client initialization failed", e);
			throw e;
		}
	}

	private void initializeClient() {
		ClientConfig config = ClientConfig.load();
		ClientSettings.load();
		session = new DuelSession(config);

		PayloadTypeRegistry.playC2S().register(AuthPayload.TYPE, AuthPayload.STREAM_CODEC);

		HudElementRegistry.attachElementAfter(VanillaHudElements.SUBTITLES,
				Identifier.fromNamespaceAndPath("duel-ranked", "toasts"),
				DuelRankedClient::renderHudToasts);

		ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> runSafely("onClientJoin",
				() -> {
					DuelSession current = session;
					if (current != null) {
						current.onClientJoin(client);
					}
				}));

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> runSafely("onClientDisconnect",
				() -> {
					DuelSession current = session;
					if (current != null) {
						current.onClientDisconnect(client);
					}
				}));

		ClientTickEvents.END_CLIENT_TICK.register(client -> runSafely("onClientTick", () -> {
			SystemToastOverlay.tick();
			DuelSession current = session;
			if (current != null) {
				current.onClientTick(client);
			}
		}));

		ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> runSafely("screenInit",
				() -> onScreenInit(client, screen)));
	}

	private static void onScreenInit(net.minecraft.client.Minecraft client,
			net.minecraft.client.gui.screens.Screen screen) {
		if (!(screen instanceof TitleScreen)) {
			return;
		}
		DuelSession current = session;
		if (current == null) {
			return;
		}
		current.onTitleScreen();

		ScreenEvents.afterRender(screen).register((scr, graphics, mouseX, mouseY, tickDelta) ->
				runSafely("titleRender", () -> {
					DuelSession active = session;
					if (active != null) {
						DuelInviteToastOverlay.render(graphics, scr.getFont(), scr, mouseX, mouseY, active);
						FriendRequestToastOverlay.render(graphics, scr.getFont(), scr, mouseX, mouseY, active);
						BetaAccessDialog.render(graphics, scr.getFont(), scr, mouseX, mouseY, active);
						SystemToastOverlay.render(graphics, scr.getFont(), scr, mouseX, mouseY, active);
					}
				}));
		ScreenMouseEvents.allowMouseClick(screen).register((scr, context) -> {
			try {
				DuelSession active = session;
				if (active == null) {
					return true;
				}
				if (BetaAccessDialog.mouseClicked(scr, context, active)) {
					return false;
				}
				return !DuelInviteToastOverlay.mouseClicked(scr, context, active)
						&& !FriendRequestToastOverlay.mouseClicked(scr, context, active);
			} catch (Throwable t) {
				ClientLog.error("CLIENT", "Title screen mouse click handler failed", t);
				return true;
			}
		});

		for (AbstractWidget widget : Screens.getButtons(screen)) {
			if (widget instanceof UiWidgets.IconButton) {
				return;
			}
		}

		int size = 20;
		int x = screen.width - size - 6;
		int y = 6;
		for (AbstractWidget widget : Screens.getButtons(screen)) {
			if (widget instanceof Button button
					&& MULTIPLAYER_LABEL.equals(button.getMessage().getString())) {
				int candidateX = button.getX() + button.getWidth() + 4;
				if (candidateX + size <= screen.width - 4) {
					x = candidateX;
					y = button.getY();
				}
				break;
			}
		}
		Screens.getButtons(screen).add(new UiWidgets.IconButton(
				x,
				y,
				size,
				size,
				Component.literal(DUEL_BUTTON_TOOLTIP),
				Items.DIAMOND_SWORD,
				Component.literal(DUEL_BUTTON_TOOLTIP),
				button -> runSafely("openHub",
						() -> client.setScreen(new DuelHubScreen(current)))));
	}

	private static void renderHudToasts(GuiGraphics graphics, net.minecraft.client.DeltaTracker tickCounter) {
		runSafely("hudToasts", () -> {
			Minecraft client = Minecraft.getInstance();
			DuelSession active = session;
			if (client == null || active == null || graphics == null || client.screen != null) {
				return;
			}
			if (!active.shouldShowToastOverlay(client)) {
				return;
			}
			int screenWidth = client.getWindow().getGuiScaledWidth();
			int mouseX = (int) client.mouseHandler.getScaledXPos(client.getWindow());
			int mouseY = (int) client.mouseHandler.getScaledYPos(client.getWindow());
			Font font = client.font;
			DuelInviteToastOverlay.render(graphics, font, screenWidth, mouseX, mouseY, active);
			FriendRequestToastOverlay.render(graphics, font, screenWidth, mouseX, mouseY, active);
			SystemToastOverlay.render(graphics, font, screenWidth, mouseX, mouseY, active);
		});
	}

	/** Routes left clicks on the in-game HUD toast buttons (no Screen present). */
	public static boolean handleHudMouseClick(double mouseX, double mouseY, MouseButtonInfo buttonInfo) {
		DuelSession active = session;
		Minecraft client = Minecraft.getInstance();
		if (active == null || client == null || buttonInfo == null || client.screen != null) {
			return false;
		}
		if (client.level == null && client.player == null) {
			return false;
		}
		if (!active.shouldShowToastOverlay(client)) {
			return false;
		}
		int screenWidth = client.getWindow().getGuiScaledWidth();
		Font font = client.font;
		return DuelInviteToastOverlay.mouseClicked(screenWidth, font, mouseX, mouseY,
				buttonInfo.button(), active)
				|| FriendRequestToastOverlay.mouseClicked(screenWidth, font, mouseX, mouseY,
						buttonInfo.button(), active);
	}

	private static void runSafely(String context, Runnable task) {
		try {
			task.run();
		} catch (Throwable t) {
			ClientLog.error("CLIENT", context + " failed", t);
		}
	}

	private static void installUncaughtExceptionLogger() {
		Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
			ClientLog.error("UNCAUGHT", "Uncaught exception in thread " + thread.getName(), throwable);
			if (previous != null) {
				previous.uncaughtException(thread, throwable);
			}
		});
	}

	public static DuelSession getSession() {
		return session;
	}
}
