package net.project.ranked.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.project.ranked.client.model.RestModels;

/**
 * Slot geometry, hit-testing and rendering for the loadout editor grid.
 */
final class LoadoutSlotGrid {
	static final int SLOT_SIZE = 18;
	static final int GRID_COLUMNS = 9;
	static final int HOTBAR_SLOT = 40;
	static final int ARMOR_COLUMN_GAP = 12;
	static final int ARMOR_PANEL_WIDTH = SLOT_SIZE * 2 + ARMOR_COLUMN_GAP;
	static final String[] ARMOR_KEYS = {"helmet", "chestplate", "leggings", "boots"};

	private final int[] slotX = new int[41];
	private final int[] slotY = new int[41];
	private final int[] armorSlotX = new int[4];
	private final int[] armorSlotY = new int[4];

	private int gridX;
	private int hotbarLabelY;
	private int rightX;
	private int armorLabelY;
	private int offhandX;
	private int offhandLabelY;

	void layout(int gridX, int gridY, int hotbarY, int hotbarLabelY, int rightX, int armorStartY,
			int offhandX, int offhandY, int armorLabelY, int offhandLabelY) {
		this.gridX = gridX;
		this.hotbarLabelY = hotbarLabelY;
		this.rightX = rightX;
		this.armorLabelY = armorLabelY;
		this.offhandX = offhandX;
		this.offhandLabelY = offhandLabelY;

		for (int row = 0; row < 3; row++) {
			for (int col = 0; col < GRID_COLUMNS; col++) {
				int index = 9 + row * GRID_COLUMNS + col;
				slotX[index] = gridX + col * SLOT_SIZE;
				slotY[index] = gridY + row * SLOT_SIZE;
			}
		}
		for (int col = 0; col < GRID_COLUMNS; col++) {
			slotX[col] = gridX + col * SLOT_SIZE;
			slotY[col] = hotbarY;
		}
		slotX[HOTBAR_SLOT] = offhandX;
		slotY[HOTBAR_SLOT] = offhandY;
		for (int i = 0; i < ARMOR_KEYS.length; i++) {
			armorSlotX[i] = rightX;
			armorSlotY[i] = armorStartY + i * SLOT_SIZE;
		}
	}

	int slotAt(double mouseX, double mouseY) {
		for (int i = 0; i <= HOTBAR_SLOT; i++) {
			if (i >= 36 && i < HOTBAR_SLOT) {
				continue;
			}
			if (mouseX >= slotX[i] && mouseX < slotX[i] + SLOT_SIZE
					&& mouseY >= slotY[i] && mouseY < slotY[i] + SLOT_SIZE) {
				return i;
			}
		}
		return -1;
	}

	int armorIndexAt(double mouseX, double mouseY) {
		for (int i = 0; i < armorSlotX.length; i++) {
			if (mouseX >= armorSlotX[i] && mouseX < armorSlotX[i] + SLOT_SIZE
					&& mouseY >= armorSlotY[i] && mouseY < armorSlotY[i] + SLOT_SIZE) {
				return i;
			}
		}
		return -1;
	}

	void render(GuiGraphics graphics, Font font, LoadoutEditorScreen.LayoutState state,
			int hoveredSlot, int hoveredArmor) {
		for (int i = 0; i <= HOTBAR_SLOT; i++) {
			if (i >= 36 && i < HOTBAR_SLOT) {
				continue;
			}
			RestModels.LoadoutSlot content = state == null ? null : state.slots[i];
			boolean hovered = state != null && hoveredSlot == i;
			drawSlot(graphics, font, slotX[i], slotY[i], content, hovered, false);
		}

		// Hotbar 1..9 labels
		for (int col = 0; col < GRID_COLUMNS; col++) {
			String label = String.valueOf(col + 1);
			int labelX = gridX + col * SLOT_SIZE + (SLOT_SIZE - font.width(label)) / 2;
			graphics.drawString(font, label, labelX, hotbarLabelY, DuelTheme.MUTED, false);
		}

		// Armor column (helmet, chestplate, leggings, boots) with offhand beside it
		UiWidgets.drawCentered(graphics, font, "Броня", rightX + SLOT_SIZE / 2,
				armorLabelY, ARMOR_PANEL_WIDTH, DuelTheme.MUTED);
		for (int i = 0; i < ARMOR_KEYS.length; i++) {
			RestModels.LoadoutSlot content = state == null ? null : state.armor.get(ARMOR_KEYS[i]);
			boolean hovered = hoveredArmor == i;
			drawSlot(graphics, font, armorSlotX[i], armorSlotY[i], content, hovered, false);
		}
		UiWidgets.drawCentered(graphics, font, "Офф.", offhandX + SLOT_SIZE / 2,
				offhandLabelY, ARMOR_PANEL_WIDTH, DuelTheme.MUTED);
	}

	void setTooltip(GuiGraphics graphics, Font font, LoadoutEditorScreen.LayoutState state,
			RestModels.LoadoutSlot cursor, int hoveredSlot, int hoveredArmor, int mouseX, int mouseY) {
		if (cursor != null) {
			setSlotTooltip(graphics, font, cursor, mouseX, mouseY);
		} else if (state != null && hoveredSlot >= 0 && state.slots[hoveredSlot] != null) {
			setSlotTooltip(graphics, font, state.slots[hoveredSlot], mouseX, mouseY);
		} else if (state != null && hoveredArmor >= 0) {
			RestModels.LoadoutSlot armor = state.armor.get(ARMOR_KEYS[hoveredArmor]);
			if (armor != null) {
				setSlotTooltip(graphics, font, armor, mouseX, mouseY);
			}
		}
	}

	private static void drawSlot(GuiGraphics graphics, Font font, int x, int y,
			RestModels.LoadoutSlot content, boolean hovered, boolean locked) {
		graphics.fill(x, y, x + SLOT_SIZE, y + SLOT_SIZE, locked ? 0xFF121722 : 0xFF0B0F16);
		int border = hovered ? (locked ? DuelTheme.MUTED : DuelTheme.GOLD)
				: (locked ? 0xFF3B465C : DuelTheme.BORDER);
		graphics.renderOutline(x, y, SLOT_SIZE, SLOT_SIZE, border);
		if (hovered && !locked) {
			graphics.fill(x + 1, y + 1, x + SLOT_SIZE - 1, y + SLOT_SIZE - 1, 0x22FFFFFF);
		}
		if (content != null) {
			ItemStack stack = LoadoutRenderUtil.buildStack(content, 1);
			if (!stack.isEmpty()) {
				graphics.renderItem(stack, x + 1, y + 1);
				graphics.renderItemDecorations(font, stack, x + 1, y + 1);
			}
		}
	}

	private static void setSlotTooltip(GuiGraphics graphics, Font font,
			RestModels.LoadoutSlot content, int mouseX, int mouseY) {
		ItemStack stack = LoadoutRenderUtil.buildStack(content, 1);
		if (stack.isEmpty()) {
			return;
		}
		List<Component> lines = new ArrayList<>();
		lines.add(stack.getHoverName().copy());
		if (content.enchantments != null) {
			for (Map.Entry<String, Integer> entry : content.enchantments.entrySet()) {
				if (entry.getKey() == null || entry.getValue() == null || entry.getValue() <= 0) {
					continue;
				}
				lines.add(Component.translatable(
						LoadoutRenderUtil.enchantmentTranslationKey(entry.getKey()))
						.append(" " + LoadoutRenderUtil.romanNumeral(entry.getValue()))
						.withStyle(ChatFormatting.GRAY));
			}
		}
		graphics.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
	}
}
