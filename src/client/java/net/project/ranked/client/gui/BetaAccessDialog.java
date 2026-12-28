package net.project.ranked.client.gui;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.project.ranked.client.state.DuelSession;

/**
 * Modal card shown when the API rejects authentication with
 * {@code BETA_ACCESS_REQUIRED}. Rendered entirely at the native 1.0 GUI font
 * scale using the shared {@link DuelTheme} / {@link UiWidgets} palette.
 */
public final class BetaAccessDialog {
	public static final String TITLE = "ЗАКРЫТАЯ АЛЬФА PPCR";
	public static final String DESCRIPTION_PRIMARY =
			"Доступ открыт только участникам закрытой альфы.";
	public static final String DESCRIPTION_SECONDARY =
			"Подайте заявку в Discord, чтобы получить слот тестера.";
	public static final String COPY_LABEL = "Скопировать Discord";
	public static final String CLOSE_LABEL = "Закрыть";
	public static final String COPY_TOAST = "Ссылка на Discord скопирована в буфер!";
	public static final String DEFAULT_DISCORD_URL = "https://discord.gg/9ezPMcgpXz";

	private static final int PADDING = 12;
	private static final int TITLE_HEIGHT = 10;
	private static final int LINE_HEIGHT = 10;
	private static final int BUTTON_HEIGHT = 18;
	private static final int BUTTON_GAP = 4;
	private static final int DESC_GAP = 3;

	private BetaAccessDialog() {
	}

	public static boolean isOpen(DuelSession session) {
		return session != null
				&& session.isBetaAccessRequired()
				&& !session.isAuthenticated()
				&& !session.isBetaAccessDialogDismissed();
	}

	public static void render(GuiGraphics graphics, Font font, Screen screen,
			int mouseX, int mouseY, DuelSession session) {
		if (graphics == null || font == null || screen == null || !isOpen(session)) {
			return;
		}
		Layout layout = computeLayout(font, screen.width, screen.height);
		graphics.fill(0, 0, screen.width, screen.height, 0x99000000);
		DuelTheme.drawCard(graphics, layout.x, layout.y, layout.width, layout.height);
		graphics.renderOutline(layout.x, layout.y, layout.width, layout.height, DuelTheme.GOLD);

		int centerX = layout.x + layout.width / 2;
		graphics.drawCenteredString(font, TITLE, centerX, layout.titleY, DuelTheme.GOLD);
		graphics.fill(layout.x + PADDING, layout.dividerY,
				layout.x + layout.width - PADDING, layout.dividerY + 1, DuelTheme.GOLD);

		for (int i = 0; i < layout.primaryLines.size(); i++) {
			graphics.drawCenteredString(font, layout.primaryLines.get(i), centerX,
					layout.primaryY + i * LINE_HEIGHT, DuelTheme.TEXT);
		}
		for (int i = 0; i < layout.secondaryLines.size(); i++) {
			graphics.drawCenteredString(font, layout.secondaryLines.get(i), centerX,
					layout.secondaryY + i * LINE_HEIGHT, DuelTheme.MUTED);
		}

		boolean copyHovered = inRect(mouseX, mouseY, layout.buttonX, layout.copyY,
				layout.buttonWidth, BUTTON_HEIGHT);
		boolean closeHovered = inRect(mouseX, mouseY, layout.buttonX, layout.closeY,
				layout.buttonWidth, BUTTON_HEIGHT);
		UiWidgets.drawStyledButton(graphics, font, layout.buttonX, layout.copyY,
				layout.buttonWidth, BUTTON_HEIGHT, COPY_LABEL, UiWidgets.ButtonStyle.PRIMARY,
				true, copyHovered, false);
		UiWidgets.drawStyledButton(graphics, font, layout.buttonX, layout.closeY,
				layout.buttonWidth, BUTTON_HEIGHT, CLOSE_LABEL, UiWidgets.ButtonStyle.SECONDARY,
				true, closeHovered, false);
	}

	/** Consumes every click while the dialog is open so nothing falls through. */
	public static boolean mouseClicked(Screen screen, MouseButtonEvent event, DuelSession session) {
		if (!isOpen(session)) {
			return false;
		}
		if (event != null && event.button() == 0 && screen != null) {
			Layout layout = computeLayout(screen.getFont(), screen.width, screen.height);
			if (inRect(event.x(), event.y(), layout.buttonX, layout.copyY,
					layout.buttonWidth, BUTTON_HEIGHT)) {
				String url = session.getBetaDiscordUrl();
				if (url == null || url.isBlank()) {
					url = DEFAULT_DISCORD_URL;
				}
				Minecraft minecraft = Minecraft.getInstance();
				if (minecraft != null && minecraft.keyboardHandler != null) {
					minecraft.keyboardHandler.setClipboard(url);
				}
				SystemToastOverlay.show(COPY_TOAST, SystemToastOverlay.Kind.SUCCESS);
				return true;
			}
			if (inRect(event.x(), event.y(), layout.buttonX, layout.closeY,
					layout.buttonWidth, BUTTON_HEIGHT)) {
				session.dismissBetaAccessDialog();
				return true;
			}
		}
		return true;
	}

	private static Layout computeLayout(Font font, int screenWidth, int screenHeight) {
		int width = Math.max(160, Math.min(320, Math.max(80, screenWidth - 16)));
		int innerWidth = Math.max(40, width - PADDING * 2);
		List<String> primaryLines = wrap(font, DESCRIPTION_PRIMARY, innerWidth);
		List<String> secondaryLines = wrap(font, DESCRIPTION_SECONDARY, innerWidth);
		int primaryBlockHeight = Math.max(1, primaryLines.size()) * LINE_HEIGHT;
		int secondaryBlockHeight = Math.max(1, secondaryLines.size()) * LINE_HEIGHT;
		int height = PADDING + TITLE_HEIGHT + 5 + 1 + 8
				+ primaryBlockHeight + DESC_GAP + secondaryBlockHeight + 10
				+ BUTTON_HEIGHT + BUTTON_GAP + BUTTON_HEIGHT + PADDING;
		int x = (screenWidth - width) / 2;
		int y = Math.max(0, (screenHeight - height) / 2);
		int titleY = y + PADDING;
		int dividerY = titleY + TITLE_HEIGHT + 5;
		int primaryY = dividerY + 1 + 8;
		int secondaryY = primaryY + primaryBlockHeight + DESC_GAP;
		int copyY = secondaryY + secondaryBlockHeight + 10;
		int closeY = copyY + BUTTON_HEIGHT + BUTTON_GAP;
		return new Layout(x, y, width, height, innerWidth, titleY, dividerY,
				primaryY, secondaryY, copyY, closeY, x + PADDING, innerWidth,
				primaryLines, secondaryLines);
	}

	private static List<String> wrap(Font font, String text, int maxWidth) {
		List<String> lines = new ArrayList<>();
		if (text == null || text.isBlank()) {
			lines.add("");
			return lines;
		}
		StringBuilder current = new StringBuilder();
		for (String word : text.trim().split("\\s+")) {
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
		if (lines.isEmpty()) {
			lines.add("");
		}
		return lines;
	}

	private static boolean inRect(double mx, double my, int x, int y, int width, int height) {
		return mx >= x && mx < x + width && my >= y && my < y + height;
	}

	private static final class Layout {
		final int x;
		final int y;
		final int width;
		final int height;
		final int innerWidth;
		final int titleY;
		final int dividerY;
		final int primaryY;
		final int secondaryY;
		final int copyY;
		final int closeY;
		final int buttonX;
		final int buttonWidth;
		final List<String> primaryLines;
		final List<String> secondaryLines;

		Layout(int x, int y, int width, int height, int innerWidth,
				int titleY, int dividerY, int primaryY, int secondaryY,
				int copyY, int closeY, int buttonX, int buttonWidth,
				List<String> primaryLines, List<String> secondaryLines) {
			this.x = x;
			this.y = y;
			this.width = width;
			this.height = height;
			this.innerWidth = innerWidth;
			this.titleY = titleY;
			this.dividerY = dividerY;
			this.primaryY = primaryY;
			this.secondaryY = secondaryY;
			this.copyY = copyY;
			this.closeY = closeY;
			this.buttonX = buttonX;
			this.buttonWidth = buttonWidth;
			this.primaryLines = primaryLines;
			this.secondaryLines = secondaryLines;
		}
	}
}
