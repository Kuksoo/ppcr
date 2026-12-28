package net.project.ranked.client.gui;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.function.Predicate;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.project.ranked.client.model.RestModels;

/**
 * Cursor item state and swap/bind interactions for the loadout editor.
 */
final class LoadoutDragState {
	static final class Result {
		final boolean handled;
		final boolean clearStatus;
		final String error;

		private Result(boolean handled, boolean clearStatus, String error) {
			this.handled = handled;
			this.clearStatus = clearStatus;
			this.error = error;
		}

		static Result notHandled() {
			return new Result(false, false, null);
		}

		static Result handled() {
			return new Result(true, false, null);
		}

		static Result cleared() {
			return new Result(true, true, null);
		}

		static Result error(String message) {
			return new Result(true, false, message);
		}

		static Result blocked(String message) {
			return new Result(false, false, message);
		}
	}

	private RestModels.LoadoutSlot cursor;
	private int cursorSourceSlot = -1;
	private String cursorSourceArmor;

	RestModels.LoadoutSlot getCursor() {
		return cursor;
	}

	void clearCursor() {
		cursor = null;
		cursorSourceSlot = -1;
		cursorSourceArmor = null;
	}

	private void setCursor(RestModels.LoadoutSlot slot, int sourceSlot, String sourceArmor) {
		cursor = slot;
		cursorSourceSlot = sourceSlot;
		cursorSourceArmor = sourceArmor;
	}

	private void clearCursorItem() {
		cursor = null;
		cursorSourceSlot = -1;
		cursorSourceArmor = null;
	}

	/**
	 * Puts a held cursor item back into the slot it was picked from. Used when
	 * switching kit tabs or closing the editor so items never get lost.
	 */
	Result restoreCursor(LoadoutEditorScreen.LayoutState state) {
		if (cursor == null) {
			return Result.handled();
		}
		if (state == null) {
			return Result.notHandled();
		}
		if (cursorSourceArmor != null) {
			String key = cursorSourceArmor;
			if (state.armor.get(key) == null) {
				state.armor.put(key, cursor);
				clearCursorItem();
				return Result.cleared();
			}
		} else if (cursorSourceSlot >= 0 && cursorSourceSlot <= LoadoutSlotGrid.HOTBAR_SLOT
				&& (cursorSourceSlot < 36 || cursorSourceSlot == LoadoutSlotGrid.HOTBAR_SLOT)) {
			RestModels.LoadoutSlot existing = state.slots[cursorSourceSlot];
			if (existing == null) {
				cursor.slot = cursorSourceSlot;
				state.slots[cursorSourceSlot] = cursor;
				clearCursorItem();
				return Result.cleared();
			}
			if (LoadoutRenderUtil.sameStack(existing, cursor)) {
				int max = Math.min(maxStackOf(existing), maxStackOf(cursor));
				int existingCount = countOf(existing);
				int space = max - existingCount;
				if (space > 0) {
					int moved = Math.min(space, countOf(cursor));
					existing.count = existingCount + moved;
					int left = countOf(cursor) - moved;
					if (left <= 0) {
						clearCursorItem();
						return Result.cleared();
					}
					cursor = copyWithCount(cursor, left);
				}
			}
		}
		return placeCursor(state);
	}

	Result placeCursor(LoadoutEditorScreen.LayoutState state) {
		if (cursor == null) {
			return Result.handled();
		}
		for (int i = 0; i <= 8; i++) {
			if (state.slots[i] == null) {
				cursor.slot = i;
				state.slots[i] = cursor;
				clearCursorItem();
				return Result.handled();
			}
		}
		for (int i = 9; i <= 35; i++) {
			if (state.slots[i] == null) {
				cursor.slot = i;
				state.slots[i] = cursor;
				clearCursorItem();
				return Result.handled();
			}
		}
		if (state.slots[LoadoutSlotGrid.HOTBAR_SLOT] == null) {
			cursor.slot = LoadoutSlotGrid.HOTBAR_SLOT;
			state.slots[LoadoutSlotGrid.HOTBAR_SLOT] = cursor;
			clearCursorItem();
			return Result.handled();
		}
		for (String key : LoadoutSlotGrid.ARMOR_KEYS) {
			if (state.armor.get(key) == null && matchesArmorSlot(key, cursor)) {
				state.armor.put(key, cursor);
				clearCursorItem();
				return Result.handled();
			}
		}
		return Result.blocked("Верните предмет из курсора в слот");
	}

	Result clickArmor(LoadoutEditorScreen.LayoutState state, int armorIndex) {
		String key = LoadoutSlotGrid.ARMOR_KEYS[armorIndex];
		RestModels.LoadoutSlot current = state.armor.get(key);
		if (cursor == null) {
			if (current == null) {
				return Result.notHandled();
			}
			setCursor(current, -1, key);
			state.armor.remove(key);
		} else {
			if (!matchesArmorSlot(key, cursor)) {
				return Result.error("В слот " + armorSlotLabel(key) + " можно положить только подходящую броню");
			}
			if (current == null) {
				state.armor.put(key, cursor);
				clearCursorItem();
			} else {
				state.armor.put(key, cursor);
				setCursor(current, -1, key);
			}
		}
		return Result.cleared();
	}

	Result clickSlot(LoadoutEditorScreen.LayoutState state, int slot) {
		return clickSlot(state, slot, 0);
	}

	Result clickSlot(LoadoutEditorScreen.LayoutState state, int slot, int button) {
		if (state == null || slot < 0 || slot > LoadoutSlotGrid.HOTBAR_SLOT
				|| (slot >= 36 && slot != LoadoutSlotGrid.HOTBAR_SLOT)) {
			return Result.notHandled();
		}
		RestModels.LoadoutSlot current = state.slots[slot];
		boolean rightClick = button == 1;

		if (cursor == null) {
			if (current == null) {
				return Result.notHandled();
			}
			int count = countOf(current);
			if (rightClick && count > 1) {
				int take = (count + 1) / 2;
				int remain = count - take;
				RestModels.LoadoutSlot held = copyWithCount(current, take);
				state.slots[slot] = remain > 0 ? copyWithCount(current, remain) : null;
				setCursor(held, slot, null);
				return Result.cleared();
			}
			setCursor(current, slot, null);
			state.slots[slot] = null;
			return Result.cleared();
		}

		int cursorCount = countOf(cursor);
		boolean identical = current != null && LoadoutRenderUtil.sameStack(cursor, current);

		if (rightClick) {
			if (current == null) {
				int max = maxStackOf(cursor);
				int move = Math.min(1, Math.min(cursorCount, max));
				if (move <= 0) {
					return Result.blocked("Слот заполнен");
				}
				RestModels.LoadoutSlot placed = copyWithCount(cursor, move);
				placed.slot = slot;
				state.slots[slot] = placed;
				if (cursorCount - move <= 0) {
					clearCursorItem();
				} else {
					cursor = copyWithCount(cursor, cursorCount - move);
				}
				return Result.cleared();
			}
			if (identical) {
				int max = Math.min(maxStackOf(cursor), maxStackOf(current));
				int currentCount = countOf(current);
				if (currentCount >= max) {
					return Result.blocked("Слот заполнен");
				}
				current.count = currentCount + 1;
				if (cursorCount <= 1) {
					clearCursorItem();
				} else {
					cursor = copyWithCount(cursor, cursorCount - 1);
				}
				return Result.cleared();
			}
			return Result.notHandled();
		}

		if (current == null) {
			cursor.slot = slot;
			state.slots[slot] = cursor;
			clearCursorItem();
			return Result.cleared();
		}
		if (identical) {
			int max = Math.min(maxStackOf(cursor), maxStackOf(current));
			int currentCount = countOf(current);
			int space = max - currentCount;
			if (space <= 0) {
				return Result.blocked("Слот заполнен");
			}
			int moved = Math.min(space, cursorCount);
			current.count = currentCount + moved;
			int left = cursorCount - moved;
			if (left <= 0) {
				clearCursorItem();
			} else {
				cursor = copyWithCount(cursor, left);
			}
			return Result.cleared();
		}
		cursor.slot = slot;
		state.slots[slot] = cursor;
		current.slot = cursorSourceSlot >= 0 ? cursorSourceSlot : slot;
		setCursor(current, slot, null);
		return Result.cleared();
	}

	private static int countOf(RestModels.LoadoutSlot slot) {
		if (slot == null) {
			return 0;
		}
		return slot.count == null || slot.count < 1 ? 1 : slot.count;
	}

	private static int maxStackOf(RestModels.LoadoutSlot slot) {
		if (slot == null) {
			return 0;
		}
		int max = LoadoutRenderUtil.maxStackSize(slot);
		return max > 0 ? max : 64;
	}

	private static RestModels.LoadoutSlot copyWithCount(RestModels.LoadoutSlot source, int count) {
		RestModels.LoadoutSlot copy = new RestModels.LoadoutSlot();
		copy.slot = source.slot;
		copy.item = source.item;
		copy.count = Math.max(1, count);
		copy.customItem = source.customItem;
		copy.damage = source.damage;
		copy.maxDamage = source.maxDamage;
		if (source.enchantments != null) {
			copy.enchantments = new LinkedHashMap<>(source.enchantments);
		}
		return copy;
	}

	Result swapWithBoundSlot(LoadoutEditorScreen.LayoutState state, int hoveredSlot,
			int hoveredArmor, int targetSlot) {
		if (state == null) {
			return Result.notHandled();
		}
		if (hoveredArmor >= 0) {
			String armorKey = LoadoutSlotGrid.ARMOR_KEYS[hoveredArmor];
			RestModels.LoadoutSlot armorItem = state.armor.get(armorKey);
			RestModels.LoadoutSlot targetItem = state.slots[targetSlot];
			if (targetItem != null && !matchesArmorSlot(armorKey, targetItem)) {
				return Result.error("В слот " + armorSlotLabel(armorKey) + " можно положить только подходящую броню");
			}
			if (targetItem == null) {
				state.armor.remove(armorKey);
			} else {
				targetItem.slot = null;
				state.armor.put(armorKey, targetItem);
			}
			if (armorItem != null) {
				armorItem.slot = targetSlot;
			}
			state.slots[targetSlot] = armorItem;
			return Result.cleared();
		}
		if (hoveredSlot < 0) {
			return Result.notHandled();
		}
		if (hoveredSlot != targetSlot) {
			RestModels.LoadoutSlot moved = state.slots[hoveredSlot];
			state.slots[hoveredSlot] = state.slots[targetSlot];
			state.slots[targetSlot] = moved;
			if (state.slots[hoveredSlot] != null) {
				state.slots[hoveredSlot].slot = hoveredSlot;
			}
			if (state.slots[targetSlot] != null) {
				state.slots[targetSlot].slot = targetSlot;
			}
		}
		return Result.cleared();
	}

	int hotbarBindTarget(Minecraft mc, KeyEvent event) {
		return resolveHotbarBindTarget(mc, key -> key.matches(event));
	}

	int hotbarBindTarget(Minecraft mc, MouseButtonEvent event) {
		return resolveHotbarBindTarget(mc, key -> key.matchesMouse(event));
	}

	private static int resolveHotbarBindTarget(Minecraft mc, Predicate<KeyMapping> matches) {
		if (mc == null || mc.options == null) {
			return -1;
		}
		KeyMapping[] slots = mc.options.keyHotbarSlots;
		if (slots != null) {
			for (int i = 0; i < slots.length && i <= 8; i++) {
				if (slots[i] != null && matches.test(slots[i])) {
					return i;
				}
			}
		}
		if (mc.options.keySwapOffhand != null && matches.test(mc.options.keySwapOffhand)) {
			return LoadoutSlotGrid.HOTBAR_SLOT;
		}
		return -1;
	}

	private static boolean matchesArmorSlot(String armorKey, RestModels.LoadoutSlot slot) {
		if (slot == null || slot.item == null || slot.item.isBlank()) {
			return false;
		}
		String id = slot.item.trim().toLowerCase(Locale.ROOT);
		int colon = id.indexOf(':');
		if (colon >= 0) {
			id = id.substring(colon + 1);
		}
		return switch (armorKey) {
			case "helmet" -> id.endsWith("_helmet");
			case "chestplate" -> id.endsWith("_chestplate");
			case "leggings" -> id.endsWith("_leggings");
			case "boots" -> id.endsWith("_boots");
			default -> false;
		};
	}

	private static String armorSlotLabel(String armorKey) {
		return switch (armorKey) {
			case "helmet" -> "шлема";
			case "chestplate" -> "нагрудника";
			case "leggings" -> "поножей";
			case "boots" -> "ботинок";
			default -> "брони";
		};
	}
}
