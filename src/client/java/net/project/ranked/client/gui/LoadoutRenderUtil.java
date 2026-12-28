package net.project.ranked.client.gui;

import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.project.ranked.client.model.RestModels;

/**
 * Shared rendering helpers for loadout slots used by the loadout editor and
 * match summary screens.
 */
final class LoadoutRenderUtil {
	private LoadoutRenderUtil() {
	}

	static ItemStack buildStack(RestModels.LoadoutSlot slot) {
		return buildStack(slot, 1);
	}

	static ItemStack buildStack(RestModels.LoadoutSlot slot, int defaultCount) {
		if (slot == null || slot.item == null || slot.item.isBlank()) {
			return ItemStack.EMPTY;
		}
		Identifier id = Identifier.tryParse(slot.item.trim());
		if (id == null) {
			return ItemStack.EMPTY;
		}
		Optional<Item> item = BuiltInRegistries.ITEM.getOptional(id);
		if (item.isEmpty() || item.get() == Items.AIR) {
			return ItemStack.EMPTY;
		}
		int maxStack = new ItemStack(item.get()).getMaxStackSize();
		int count = slot.count == null ? defaultCount : slot.count;
		count = Math.max(1, Math.min(Math.max(1, maxStack), count));
		ItemStack stack = new ItemStack(item.get(), count);
		if ("golden_head".equals(slot.customItem)) {
			stack.set(DataComponents.CUSTOM_NAME,
					Component.literal("Golden Head").withStyle(ChatFormatting.GOLD));
			Identifier model = Identifier.tryParse("duelranked:golden_head");
			if (model != null) {
				stack.set(DataComponents.ITEM_MODEL, model);
			}
		}
		if (slot.enchantments != null && !slot.enchantments.isEmpty()) {
			stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
		}
		return stack;
	}

	static int maxStackSize(RestModels.LoadoutSlot slot) {
		if (slot == null || slot.item == null || slot.item.isBlank()) {
			return 0;
		}
		Identifier id = Identifier.tryParse(slot.item.trim());
		if (id == null) {
			return 0;
		}
		Optional<Item> item = BuiltInRegistries.ITEM.getOptional(id);
		if (item.isEmpty() || item.get() == Items.AIR) {
			return 0;
		}
		return Math.max(1, new ItemStack(item.get()).getMaxStackSize());
	}

	static boolean sameStack(RestModels.LoadoutSlot first, RestModels.LoadoutSlot second) {
		if (first == null || second == null) {
			return false;
		}
		String firstItem = normalizeItemId(first.item);
		String secondItem = normalizeItemId(second.item);
		if (firstItem.isEmpty() || !firstItem.equals(secondItem)) {
			return false;
		}
		if (!Objects.equals(first.customItem, second.customItem)) {
			return false;
		}
		if (!Objects.equals(normalizeEnchantments(first.enchantments),
				normalizeEnchantments(second.enchantments))) {
			return false;
		}
		if (!Objects.equals(first.damage, second.damage)) {
			return false;
		}
		return Objects.equals(first.maxDamage, second.maxDamage);
	}

	private static String normalizeItemId(String raw) {
		if (raw == null) {
			return "";
		}
		String trimmed = raw.trim().toLowerCase(Locale.ROOT);
		if (trimmed.isEmpty()) {
			return "";
		}
		return trimmed.indexOf(':') >= 0 ? trimmed : "minecraft:" + trimmed;
	}

	private static Map<String, Integer> normalizeEnchantments(Map<String, Integer> enchantments) {
		if (enchantments == null || enchantments.isEmpty()) {
			return Map.of();
		}
		return enchantments;
	}

	static String enchantmentTranslationKey(String rawKey) {
		String key = rawKey == null ? "" : rawKey.trim();
		if (key.startsWith("enchantment.")) {
			return key;
		}
		if (!key.contains(":")) {
			key = "minecraft:" + key;
		}
		int colon = key.indexOf(':');
		if (colon < 0 || colon + 1 >= key.length()) {
			return "enchantment.minecraft." + key;
		}
		return "enchantment." + key.substring(0, colon) + "." + key.substring(colon + 1);
	}

	static String romanNumeral(int value) {
		return switch (value) {
			case 1 -> "I";
			case 2 -> "II";
			case 3 -> "III";
			case 4 -> "IV";
			case 5 -> "V";
			case 6 -> "VI";
			case 7 -> "VII";
			case 8 -> "VIII";
			case 9 -> "IX";
			case 10 -> "X";
			default -> Integer.toString(value);
		};
	}
}
