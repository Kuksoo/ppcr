package net.project.ranked.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.project.ranked.client.state.DuelSession;

/**
 * Reusable widgets and drawing helpers built on top of {@link DuelTheme}.
 * All helpers truncate text to the available width so layouts stay stable at
 * any GUI scale or window size.
 */
public final class UiWidgets {
	private UiWidgets() {
	}

	// ------------------------------------------------------------------
	// Text helpers
	// ------------------------------------------------------------------

	public static String fit(Font font, String text, int maxWidth) {
		if (text == null) {
			return "";
		}
		if (maxWidth <= 0) {
			return "";
		}
		if (font.width(text) <= maxWidth) {
			return text;
		}
		String ellipsis = "...";
		int available = Math.max(0, maxWidth - font.width(ellipsis));
		return font.plainSubstrByWidth(text, available) + ellipsis;
	}

	public static void drawCentered(GuiGraphics graphics, Font font, String text, int centerX, int y,
			int maxWidth, int color) {
		graphics.drawCenteredString(font, fit(font, text, maxWidth), centerX, y, color);
	}

	public static void drawRight(GuiGraphics graphics, Font font, String text, int rightX, int y,
			int maxWidth, int color) {
		String fitted = fit(font, text, maxWidth);
		graphics.drawString(font, fitted, rightX - font.width(fitted), y, color, false);
	}

	public static void drawLeft(GuiGraphics graphics, Font font, String text, int x, int y,
			int maxWidth, int color) {
		graphics.drawString(font, fit(font, text, maxWidth), x, y, color, false);
	}

	// ------------------------------------------------------------------
	// Surfaces / table helpers
	// ------------------------------------------------------------------

	/**
	 * Computes column boundaries from relative weights. Returns {@code weights.length + 1}
	 * coordinates: the first is {@code x}, the last is {@code x + width}.
	 */
	public static int[] tableColumns(int x, int width, int... weights) {
		int total = 0;
		for (int weight : weights) {
			total += weight;
		}
		int[] columns = new int[weights.length + 1];
		columns[0] = x;
		int accumulated = 0;
		for (int i = 0; i < weights.length; i++) {
			accumulated += weights[i];
			columns[i + 1] = x + Math.round(accumulated * (float) width / (float) Math.max(1, total));
		}
		columns[weights.length] = x + width;
		return columns;
	}

	public static void drawRowBackground(GuiGraphics graphics, int x, int y, int width, int height,
			int rowIndex, boolean hovered) {
		if (hovered) {
			graphics.fill(x, y, x + width, y + height, DuelTheme.ROW_HOVER);
		} else if ((rowIndex & 1) == 1) {
			graphics.fill(x, y, x + width, y + height, DuelTheme.ROW_ALT);
		}
	}

	public static void drawSeparator(GuiGraphics graphics, int x, int y, int width) {
		graphics.fill(x, y, x + width, y + 1, DuelTheme.BORDER);
	}

	public static void drawProgressBar(GuiGraphics graphics, int x, int y, int width, int height,
			float progress, int color) {
		graphics.fill(x, y, x + width, y + height, 0xFF0B0F16);
		int innerWidth = Math.max(0, width - 2);
		int innerHeight = Math.max(0, height - 2);
		int filled = Math.round(innerWidth * Math.max(0.0F, Math.min(1.0F, progress)));
		if (filled > 0 && innerHeight > 0) {
			graphics.fill(x + 1, y + 1, x + 1 + filled, y + 1 + innerHeight, color);
		}
		graphics.renderOutline(x, y, width, height, DuelTheme.BORDER);
	}

	public static void drawStatCard(GuiGraphics graphics, Font font, int x, int y, int width, int height,
			String label, String value, int valueColor) {
		DuelTheme.drawPanel(graphics, x, y, width, height);
		int labelY;
		int valueY;
		if (height >= 32) {
			labelY = y + 6;
			valueY = y + height - 15;
		} else {
			labelY = y + Math.max(1, (height - 18) / 2);
			valueY = labelY + 9;
		}
		drawCentered(graphics, font, label, x + width / 2, labelY, width - 6, DuelTheme.MUTED);
		drawCentered(graphics, font, value, x + width / 2, valueY, width - 6, valueColor);
	}

	/** Draws a 5x5 status dot followed by text; returns total width. */
	public static int drawStatus(GuiGraphics graphics, Font font, int x, int y, int color, String text) {
		graphics.fill(x, y + 2, x + 5, y + 7, color);
		String label = text == null ? "" : text;
		graphics.drawString(font, label, x + 9, y, color, false);
		return 9 + font.width(label);
	}

	public static void drawStatusCentered(GuiGraphics graphics, Font font, int centerX, int y,
			int color, String text, int maxWidth) {
		String label = fit(font, text, Math.max(0, maxWidth - 14));
		int totalWidth = 9 + font.width(label);
		int startX = Math.max(0, centerX - totalWidth / 2);
		graphics.fill(startX, y + 2, startX + 5, y + 7, color);
		graphics.drawString(font, label, startX + 9, y, color, false);
	}

	// ------------------------------------------------------------------
	// Connection status
	// ------------------------------------------------------------------

	public static final class ConnectionStatus {
		public final String text;
		public final int color;

		public ConnectionStatus(String text, int color) {
			this.text = text;
			this.color = color;
		}
	}

	public static ConnectionStatus connectionStatus(DuelSession session) {
		if (session.isAuthFailed()) {
			String error = session.getAuthError();
			String text = error == null || error.isBlank() ? "Ошибка авторизации" : error;
			return new ConnectionStatus(text, DuelTheme.RED);
		}
		if (!session.isAuthenticated()) {
			String text = session.isAuthInProgress() ? "Авторизация..." : "Не авторизован";
			return new ConnectionStatus(text, DuelTheme.RED);
		}
		if (session.isWebSocketConnected()) {
			return new ConnectionStatus("Подключено", DuelTheme.GREEN);
		}
		return new ConnectionStatus("Нет соединения", DuelTheme.RED);
	}

	// ------------------------------------------------------------------
	// Reusable widgets
	// ------------------------------------------------------------------

	public enum ButtonStyle {
		PRIMARY,
		SECONDARY,
		DANGER,
		CHIP,
		TAB
	}

	private static final int DISABLED_SELECTED_FILL = 0xFF241F16;
	private static final int DISABLED_SELECTED_TEXT = 0xFFF3D9A4;

	private static boolean isSelectableStyle(ButtonStyle style) {
		return style == ButtonStyle.CHIP || style == ButtonStyle.TAB;
	}

	/**
	 * Draws a flat, 1px-bordered button surface in the current Duel Ranked
	 * palette. No vanilla GUI sprites are used.
	 */
	private static void drawButtonSurface(GuiGraphics graphics, int x, int y, int width, int height,
			ButtonStyle style, boolean enabled, boolean hovered, boolean selected) {
		if (enabled && style == ButtonStyle.PRIMARY) {
			int topFill = hovered ? DuelTheme.PRIMARY_HOVER : DuelTheme.PRIMARY_TOP;
			int bottomFill = hovered ? DuelTheme.PRIMARY : DuelTheme.PRIMARY_BOTTOM;
			int splitY = y + Math.max(1, height / 2);
			graphics.fill(x, y, x + width, splitY, topFill);
			graphics.fill(x, splitY, x + width, y + height, bottomFill);
			graphics.renderOutline(x, y, width, height, DuelTheme.PRIMARY_BORDER);
			return;
		}
		int fill;
		int border;
		if (!enabled) {
			if (selected && isSelectableStyle(style)) {
				// Keep the active choice legible while locked during matchmaking,
				// but without any hover response so the disabled state is obvious.
				fill = DISABLED_SELECTED_FILL;
				border = DuelTheme.GOLD;
			} else {
				fill = 0xFF151C27;
				border = style == ButtonStyle.DANGER ? 0xFF4A252B : 0xFF232D3D;
			}
		} else {
			switch (style) {
				case PRIMARY -> {
					fill = DuelTheme.PRIMARY;
					border = DuelTheme.PRIMARY_BORDER;
				}
				case SECONDARY -> {
					fill = hovered ? DuelTheme.HOVER_BG : DuelTheme.PANEL_BG;
					border = hovered ? DuelTheme.PRIMARY : DuelTheme.BORDER;
				}
				case DANGER -> {
					fill = hovered ? 0xFF3A1E26 : 0xFF261A20;
					border = hovered ? DuelTheme.DANGER : 0xFF7A2C34;
				}
				case CHIP, TAB -> {
					if (selected) {
						fill = hovered ? 0xFF3A2F1C : 0xFF2A2318;
						border = DuelTheme.GOLD;
					} else {
						fill = hovered ? DuelTheme.HOVER_BG : DuelTheme.PANEL_BG;
						border = hovered ? 0xFF3B4A63 : DuelTheme.BORDER;
					}
				}
				default -> {
					fill = DuelTheme.PANEL_BG;
					border = DuelTheme.BORDER;
				}
			}
		}
		graphics.fill(x, y, x + width, y + height, fill);
		graphics.renderOutline(x, y, width, height, border);
	}

	private static int resolveButtonTextColor(ButtonStyle style, boolean enabled, boolean hovered,
			boolean selected) {
		if (!enabled) {
			if (selected && isSelectableStyle(style)) {
				return DISABLED_SELECTED_TEXT;
			}
			return 0xFF556275;
		}
		return switch (style) {
			case PRIMARY -> DuelTheme.TITLE;
			case SECONDARY -> hovered ? DuelTheme.TITLE : DuelTheme.TEXT;
			case DANGER -> hovered ? DuelTheme.TITLE : DuelTheme.BAD;
			case CHIP, TAB -> selected ? DuelTheme.GOLD
					: (hovered ? DuelTheme.TEXT : DuelTheme.MUTED);
		};
	}

	public static void drawStyledButton(GuiGraphics graphics, Font font, int x, int y, int width,
			int height, String label, ButtonStyle style, boolean enabled, boolean hovered,
			boolean selected) {
		drawButtonSurface(graphics, x, y, width, height, style, enabled, hovered, selected);
		String fitted = fit(font, label == null ? "" : label, Math.max(0, width - 6));
		int textX = x + Math.max(2, (width - font.width(fitted)) / 2);
		int textY = y + Math.max(1, (height - 8) / 2);
		int textColor = resolveButtonTextColor(style, enabled, hovered, selected);
		graphics.drawString(font, fitted, textX, textY, textColor, false);
	}

	/** Factory for a custom-styled button with a flat border and no vanilla texture. */
	public static StyledButton button(int x, int y, int width, int height, Component message,
			ButtonStyle style, Button.OnPress onPress) {
		return new StyledButton(x, y, width, height, message, style, onPress);
	}

	/** Base custom button matching the Duel Ranked surface and accent palette. */
	public static class StyledButton extends Button {
		private ButtonStyle style;
		private final BooleanSupplier selected;

		public StyledButton(int x, int y, int width, int height, Component message, ButtonStyle style,
				OnPress onPress) {
			this(x, y, width, height, message, style, null, onPress);
		}

		public StyledButton(int x, int y, int width, int height, Component message, ButtonStyle style,
				BooleanSupplier selected, OnPress onPress) {
			super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
			this.style = style == null ? ButtonStyle.SECONDARY : style;
			this.selected = selected;
		}

		public void setStyle(ButtonStyle style) {
			this.style = style == null ? ButtonStyle.SECONDARY : style;
		}

		@Override
		protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
			Font font = Minecraft.getInstance().font;
			boolean isSelected = selected != null && selected.getAsBoolean();
			drawStyledButton(graphics, font, getX(), getY(), getWidth(), getHeight(),
					getMessage().getString(), style, active, isHoveredOrFocused(), isSelected);
		}
	}

	/** Fixed geometry for the shared top-left back button across all menus. */
	public static final int BACK_BUTTON_WIDTH = 54;
	public static final int BACK_BUTTON_HEIGHT = 16;
	public static final int BACK_BUTTON_MARGIN = 6;

	/** Compact "← Назад" button anchored to the top-left corner of the card. */
	public static Button backButton(int cardX, int cardY, Runnable onPress) {
		return new StyledButton(cardX + BACK_BUTTON_MARGIN, cardY + BACK_BUTTON_MARGIN,
				BACK_BUTTON_WIDTH, BACK_BUTTON_HEIGHT, Component.literal("← Назад"),
				ButtonStyle.SECONDARY, button -> onPress.run());
	}

	/**
	 * Reusable centered confirmation modal with two action buttons. Call
	 * {@link #render} after the screen's own content and {@link #mouseClicked}
	 * before the underlying widgets while {@link #isOpen()} is true.
	 */
	public static final class ConfirmDialog {
		private boolean open;
		private String message = "";
		private String confirmLabel = "ОК";
		private String cancelLabel = "Отмена";
		private Runnable onConfirm;
		private Runnable onCancel;

		public boolean isOpen() {
			return open;
		}

		public void open(String message, String confirmLabel, String cancelLabel,
				Runnable onConfirm) {
			open(message, confirmLabel, cancelLabel, onConfirm, null);
		}

		public void open(String message, String confirmLabel, String cancelLabel,
				Runnable onConfirm, Runnable onCancel) {
			this.message = message == null ? "" : message;
			this.confirmLabel = confirmLabel == null || confirmLabel.isBlank() ? "ОК" : confirmLabel;
			this.cancelLabel = cancelLabel == null || cancelLabel.isBlank() ? "Отмена" : cancelLabel;
			this.onConfirm = onConfirm;
			this.onCancel = onCancel;
			this.open = true;
		}

		public void close() {
			open = false;
			onConfirm = null;
			onCancel = null;
		}

		public void render(GuiGraphics graphics, Font font, Screen screen,
				int mouseX, int mouseY) {
			if (!open || screen == null) {
				return;
			}
			DialogLayout layout = computeLayout(font, screen.width, screen.height);
			graphics.fill(0, 0, screen.width, screen.height, 0x99000000);
			DuelTheme.drawCard(graphics, layout.x, layout.y, layout.width, layout.height);
			graphics.renderOutline(layout.x, layout.y, layout.width, layout.height, DuelTheme.GOLD);

			for (int i = 0; i < layout.lines.size(); i++) {
				String line = fit(font, layout.lines.get(i), layout.width - 16);
				graphics.drawCenteredString(font, line, layout.x + layout.width / 2,
						layout.y + 12 + i * 10, DuelTheme.TEXT);
			}

			boolean confirmHovered = inDialogRect(mouseX, mouseY, layout.confirmX, layout.buttonY,
					layout.buttonWidth, layout.buttonHeight);
			boolean cancelHovered = inDialogRect(mouseX, mouseY, layout.cancelX, layout.buttonY,
					layout.buttonWidth, layout.buttonHeight);
			drawStyledButton(graphics, font, layout.cancelX, layout.buttonY, layout.buttonWidth,
					layout.buttonHeight, cancelLabel, ButtonStyle.SECONDARY, true, cancelHovered, false);
			drawStyledButton(graphics, font, layout.confirmX, layout.buttonY, layout.buttonWidth,
					layout.buttonHeight, confirmLabel, ButtonStyle.PRIMARY, true, confirmHovered, false);
		}

		/** Returns true whenever the modal is open so clicks never fall through. */
		public boolean mouseClicked(Screen screen, MouseButtonEvent event) {
			if (!open) {
				return false;
			}
			if (event.button() == 0 && screen != null) {
				DialogLayout layout = computeLayout(screen.getFont(), screen.width, screen.height);
				if (inDialogRect(event.x(), event.y(), layout.confirmX, layout.buttonY,
						layout.buttonWidth, layout.buttonHeight)) {
					Runnable callback = onConfirm;
					close();
					if (callback != null) {
						callback.run();
					}
					return true;
				}
				if (inDialogRect(event.x(), event.y(), layout.cancelX, layout.buttonY,
						layout.buttonWidth, layout.buttonHeight)) {
					Runnable callback = onCancel;
					close();
					if (callback != null) {
						callback.run();
					}
					return true;
				}
			}
			return true;
		}

		private DialogLayout computeLayout(Font font, int screenWidth, int screenHeight) {
			int width = Math.max(140, Math.min(260, Math.max(80, screenWidth - 16)));
			int innerWidth = Math.max(40, width - 20);
			List<String> lines = wrapLines(font, message, innerWidth);
			int textHeight = Math.max(10, lines.size() * 10);
			int height = 12 + textHeight + 8 + 18 + 10;
			int x = (screenWidth - width) / 2;
			int y = (screenHeight - height) / 2;
			int buttonGap = 8;
			int buttonWidth = Math.max(36, (innerWidth - buttonGap) / 2);
			int buttonHeight = 18;
			int buttonY = y + height - 10 - buttonHeight;
			int cancelX = x + 10;
			int confirmX = cancelX + buttonWidth + buttonGap;
			return new DialogLayout(x, y, width, height, lines, cancelX, confirmX, buttonY,
					buttonWidth, buttonHeight);
		}

		private static List<String> wrapLines(Font font, String text, int maxWidth) {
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

		private static boolean inDialogRect(double mx, double my, int x, int y,
				int width, int height) {
			return mx >= x && mx < x + width && my >= y && my < y + height;
		}

		private static final class DialogLayout {
			final int x;
			final int y;
			final int width;
			final int height;
			final List<String> lines;
			final int cancelX;
			final int confirmX;
			final int buttonY;
			final int buttonWidth;
			final int buttonHeight;

			DialogLayout(int x, int y, int width, int height, List<String> lines,
					int cancelX, int confirmX, int buttonY, int buttonWidth, int buttonHeight) {
				this.x = x;
				this.y = y;
				this.width = width;
				this.height = height;
				this.lines = lines;
				this.cancelX = cancelX;
				this.confirmX = confirmX;
				this.buttonY = buttonY;
				this.buttonWidth = buttonWidth;
				this.buttonHeight = buttonHeight;
			}
		}
	}

	/**
	 * Prominent button with a main label and a caption line underneath (both
	 * rendered at the native 1.0 font scale) used for the primary hub action.
	 */
	public static final class SubtitleButton extends Button {
		private static final int LINE_HEIGHT = 9;
		private static final int LINE_GAP = 3;
		private static final int TEXT_BLOCK_HEIGHT = LINE_HEIGHT * 2 + LINE_GAP;
		private static final int SUBTITLE_COLOR = 0xFFD1FAE5;
		private final ButtonStyle style;
		private final String subtitle;
		private final ItemStack icon;

		public SubtitleButton(int x, int y, int width, int height, Component message,
				String subtitle, ButtonStyle style, OnPress onPress) {
			super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
			this.style = style == null ? ButtonStyle.PRIMARY : style;
			this.subtitle = subtitle == null ? "" : subtitle;
			this.icon = new ItemStack(Items.DIAMOND_SWORD);
		}

		@Override
		protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
			Font font = Minecraft.getInstance().font;
			boolean hovered = isHoveredOrFocused();
			int x = getX();
			int y = getY();
			int width = getWidth();
			int height = getHeight();
			drawButtonSurface(graphics, x, y, width, height, style, active, hovered, false);
			int centerX = x + width / 2;
			int titleColor = active ? DuelTheme.WHITE
					: resolveButtonTextColor(style, false, hovered, false);
			String label = fit(font, getMessage().getString(), Math.max(0, width - 16));
			if (subtitle.isBlank()) {
				int labelY = y + Math.max(1, (height - LINE_HEIGHT) / 2);
				graphics.drawCenteredString(font, label, centerX, labelY, titleColor);
				return;
			}
			String sub = fit(font, subtitle, Math.max(0, width - 16));
			if (sub.isBlank()) {
				int labelY = y + Math.max(1, (height - LINE_HEIGHT) / 2);
				graphics.drawCenteredString(font, label, centerX, labelY, titleColor);
				return;
			}
			int maxTextWidth = Math.max(font.width(label), font.width(sub));
			if (active && style == ButtonStyle.PRIMARY && !icon.isEmpty()) {
				int iconX = x + 10;
				int textLeft = centerX - maxTextWidth / 2;
				if (textLeft >= iconX + 16 + 6) {
					graphics.renderItem(icon, iconX, y + (height - 16) / 2);
				}
			}
			int subColor = active ? (style == ButtonStyle.PRIMARY ? SUBTITLE_COLOR : DuelTheme.MUTED)
					: 0xFF556275;
			int labelY = y + (height - TEXT_BLOCK_HEIGHT) / 2;
			int subY = labelY + LINE_HEIGHT + LINE_GAP;
			graphics.drawCenteredString(font, label, centerX, labelY, titleColor);
			graphics.drawCenteredString(font, sub, centerX, subY, subColor);
		}
	}

	/** Small square button with a centered 16x16 item icon and a tooltip. */
	public static final class IconButton extends Button {
		private final ItemStack icon;

		public IconButton(int x, int y, int width, int height, Component message, Item icon,
				Component tooltip, OnPress onPress) {
			super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
			this.icon = new ItemStack(icon);
			if (tooltip != null) {
				setTooltip(Tooltip.create(tooltip));
			}
		}

		@Override
		protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
			drawButtonSurface(graphics, getX(), getY(), getWidth(), getHeight(),
					ButtonStyle.SECONDARY, active, isHoveredOrFocused(), false);
			int iconX = getX() + (getWidth() - 16) / 2;
			int iconY = getY() + (getHeight() - 16) / 2;
			graphics.renderItem(icon, iconX, iconY);
		}
	}

	/** Wide toggle/tab button with a leading item icon and gold selected state. */
	public static final class ItemButton extends Button {
		private final ItemStack icon;
		private final BooleanSupplier selected;

		public ItemButton(int x, int y, int width, int height, Component message, Item icon,
				BooleanSupplier selected, OnPress onPress) {
			super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
			this.icon = new ItemStack(icon);
			this.selected = selected;
		}

		@Override
		protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
			Font font = Minecraft.getInstance().font;
			boolean isSelected = selected != null && selected.getAsBoolean();
			boolean hovered = isHoveredOrFocused();
			drawButtonSurface(graphics, getX(), getY(), getWidth(), getHeight(),
					ButtonStyle.CHIP, active, hovered, isSelected);
			int iconX = getX() + 5;
			int iconY = getY() + (getHeight() - 16) / 2;
			graphics.renderItem(icon, iconX, iconY);

			int color = resolveButtonTextColor(ButtonStyle.CHIP, active, hovered, isSelected);
			String label = fit(font, getMessage().getString(), getWidth() - 30);
			int textY = getY() + (getHeight() - 8) / 2;
			graphics.drawString(font, label, getX() + 25, textY, color, false);
		}
	}

	/** Text-only toggle/tab button highlighted in gold when selected. */
	public static final class ToggleButton extends StyledButton {
		public ToggleButton(int x, int y, int width, int height, Component message,
				BooleanSupplier selected, OnPress onPress) {
			super(x, y, width, height, message, ButtonStyle.CHIP, selected, onPress);
		}
	}

	/**
	 * Compact checkbox row: a 12x12 checkbox with a checkmark and label to the
	 * right. The entire row width is clickable and at least 20px tall.
	 */
	public static final class CheckboxRow extends Button {
		private final BooleanSupplier checked;

		public CheckboxRow(int x, int y, int width, int height, Component message,
				BooleanSupplier checked, OnPress onPress) {
			super(x, y, width, Math.max(20, height), message, onPress, DEFAULT_NARRATION);
			this.checked = checked;
		}

		@Override
		protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
			Font font = Minecraft.getInstance().font;
			boolean isChecked = checked != null && checked.getAsBoolean();
			boolean hovered = isHoveredOrFocused();
			int x = getX();
			int y = getY();
			int width = getWidth();
			int height = getHeight();

			if (hovered && active) {
				graphics.fill(x, y, x + width, y + height, DuelTheme.HOVER_BG);
			}

			int boxX = x + 2;
			int boxY = y + (height - 12) / 2;
			int boxFill = isChecked ? DuelTheme.PRIMARY : DuelTheme.PANEL_BG;
			int boxBorder = isChecked ? DuelTheme.PRIMARY_HOVER : DuelTheme.BORDER;
			graphics.fill(boxX, boxY, boxX + 12, boxY + 12, boxFill);
			graphics.renderOutline(boxX, boxY, 12, 12, boxBorder);
			if (isChecked) {
				graphics.drawCenteredString(font, "✓", boxX + 6, boxY + 2, DuelTheme.TITLE);
			}

			int labelX = boxX + 12 + 6;
			int textColor = !active ? DuelTheme.MUTED
					: (isChecked ? DuelTheme.TITLE : DuelTheme.MUTED);
			String label = fit(font, getMessage().getString(),
					Math.max(0, x + width - 4 - labelX));
			int textY = y + Math.max(1, (height - 8) / 2);
			graphics.drawString(font, label, labelX, textY, textColor, false);
		}
	}
}
