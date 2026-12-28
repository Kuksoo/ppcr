package net.project.ranked.client.gui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.network.ApiClient;
import net.project.ranked.client.state.DuelSession;

import static net.project.ranked.client.gui.LoadoutSlotGrid.ARMOR_COLUMN_GAP;
import static net.project.ranked.client.gui.LoadoutSlotGrid.ARMOR_KEYS;
import static net.project.ranked.client.gui.LoadoutSlotGrid.ARMOR_PANEL_WIDTH;
import static net.project.ranked.client.gui.LoadoutSlotGrid.GRID_COLUMNS;
import static net.project.ranked.client.gui.LoadoutSlotGrid.HOTBAR_SLOT;
import static net.project.ranked.client.gui.LoadoutSlotGrid.SLOT_SIZE;

/**
 * Per-kit loadout editor ({@code GET/PUT/DELETE /api/v1/loadouts/{kit_id}}).
 * Players may rearrange the kit's existing items between armor, hotbar,
 * inventory and offhand slots. Armor slots accept only matching armor types.
 */
public final class LoadoutEditorScreen extends Screen {
	private static final int PANEL_GAP = 8;

	private final DuelSession session;
	private final Map<String, LayoutState> states = new HashMap<>();
	private final Map<String, LayoutState> baselines = new HashMap<>();
	private final LoadoutSlotGrid grid = new LoadoutSlotGrid();
	private final LoadoutDragState drag = new LoadoutDragState();
	private final UiWidgets.ConfirmDialog confirmDialog = new UiWidgets.ConfirmDialog();

	private String kitId = "sword";
	private volatile LayoutState layout;
	private final Set<String> loadingKits = new HashSet<>();
	private final Set<String> savingKits = new HashSet<>();
	private final Set<String> resettingKits = new HashSet<>();
	private final Map<String, Integer> requestSeqByKit = new HashMap<>();
	private volatile boolean authWait;
	private volatile String statusMessage;
	private volatile boolean statusError;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int statusY;
	private int contentW;
	private int titleY;
	private double lastMouseX = -1;
	private double lastMouseY = -1;

	private Button swordTab;
	private Button uhcTab;
	private Button axeTab;
	private Button saveButton;
	private Button resetButton;

	public LoadoutEditorScreen(DuelSession session) {
		super(Component.literal("Редактор наборов"));
		this.session = session;
	}

	@Override
	protected void init() {
		session.ensureAuthenticatedAsync();

		int availableH = Math.max(120, height - 4);
		boolean compact = availableH < 196;
		cardW = Math.max(240, Math.min(340, width - 10));
		cardH = Math.min(availableH, compact ? 176 : 196);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;
		int contentX = cardX + 14;
		contentW = Math.max(60, cardW - 28);

		int tabsY;
		int gridY;
		if (compact) {
			titleY = cardY + 8;
			tabsY = cardY + 20;
			gridY = cardY + 44;
		} else {
			titleY = cardY + 10;
			tabsY = cardY + 24;
			gridY = cardY + 52;
		}
		int hotbarY = gridY + 3 * SLOT_SIZE + 4;
		int hotbarLabelY = hotbarY + SLOT_SIZE + 1;
		statusY = hotbarLabelY + 10;

		int gridWidth = GRID_COLUMNS * SLOT_SIZE;
		int groupWidth = gridWidth + PANEL_GAP + ARMOR_PANEL_WIDTH;
		int gridX = cardX + (cardW - groupWidth) / 2;
		int rightX = gridX + gridWidth + PANEL_GAP;
		int armorLabelY = gridY;
		int armorStartY = gridY + 10;
		int offhandLabelY = armorLabelY;
		int offhandX = rightX + SLOT_SIZE + ARMOR_COLUMN_GAP;
		int offhandY = armorStartY;
		grid.layout(gridX, gridY, hotbarY, hotbarLabelY, rightX, armorStartY,
				offhandX, offhandY, armorLabelY, offhandLabelY);

		int tabGap = 4;
		int tabWidth = Math.max(20, (contentW - tabGap * 2) / 3);
		swordTab = addRenderableWidget(new UiWidgets.ItemButton(
				contentX, tabsY, tabWidth, 18,
				Component.literal("Sword"),
				DuelTheme.kitIcon("sword"),
				() -> "sword".equals(kitId),
				button -> selectKit("sword")));
		uhcTab = addRenderableWidget(new UiWidgets.ItemButton(
				contentX + tabWidth + tabGap, tabsY, tabWidth, 18,
				Component.literal("UHC"),
				DuelTheme.kitIcon("uhc"),
				() -> "uhc".equals(kitId),
				button -> selectKit("uhc")));
		axeTab = addRenderableWidget(new UiWidgets.ItemButton(
				contentX + (tabWidth + tabGap) * 2, tabsY, tabWidth, 18,
				Component.literal("Axe"),
				DuelTheme.kitIcon("axe"),
				() -> "axe".equals(kitId),
				button -> selectKit("axe")));

		int buttonHeight = compact ? 18 : 20;
		int bottomPad = compact ? 6 : 10;
		int buttonY = cardY + cardH - bottomPad - buttonHeight;
		int half = Math.max(30, (contentW - 8) / 2);
		saveButton = addRenderableWidget(UiWidgets.button(contentX, buttonY, half, buttonHeight,
				Component.literal("Сохранить"), UiWidgets.ButtonStyle.PRIMARY,
				button -> onSave()));
		resetButton = addRenderableWidget(UiWidgets.button(contentX + half + 8, buttonY, half, buttonHeight,
				Component.literal("Сбросить"), UiWidgets.ButtonStyle.SECONDARY,
				button -> onReset()));
		addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::onBackRequested));

		if (session.getJwt() != null && !session.getJwt().isBlank()) {
			authWait = false;
			LayoutState cached = states.get(kitId);
			if (cached != null) {
				layout = cached;
			} else if (!isLoading(kitId)) {
				loadCurrentKit();
			}
		} else {
			authWait = true;
			session.ensureAuthenticatedAsync();
		}
		updateButtons();
	}

	@Override
	public void tick() {
		super.tick();
		if (authWait && session.isAuthenticated() && !isLoading(kitId)) {
			authWait = false;
			if (!states.containsKey(kitId)) {
				loadCurrentKit();
			}
		}
		if (authWait && session.isAuthFailed() && statusMessage == null) {
			String error = session.getAuthError();
			setStatusError(error == null || error.isBlank() ? "Ошибка авторизации" : error);
		}
		updateButtons();
	}

	@Override
	public void onClose() {
		if (confirmDialog.isOpen()) {
			confirmDialog.close();
			return;
		}
		onBackRequested();
	}

	private void onBackRequested() {
		LayoutState state = layout;
		if (state != null) {
			applyDragResult(drag.restoreCursor(state));
		}
		if (hasUnsavedChanges()) {
			confirmDialog.open("Есть несохранённые изменения. Выйти без сохранения?",
					"Выйти", "Остаться", this::exitToHub);
			return;
		}
		exitToHub();
	}

	private void exitToHub() {
		if (minecraft != null) {
			minecraft.setScreen(new DuelHubScreen(session));
		}
	}

	private boolean hasUnsavedChanges() {
		LayoutState current = layout;
		if (current == null) {
			return false;
		}
		LayoutState baseline;
		synchronized (this) {
			baseline = baselines.get(kitId);
		}
		if (baseline == null) {
			return false;
		}
		return !layoutsEqual(current, baseline);
	}

	private void runOnClient(Runnable task) {
		Minecraft client = this.minecraft;
		if (client == null) {
			client = Minecraft.getInstance();
		}
		if (client != null) {
			client.execute(task);
		}
	}

	// ------------------------------------------------------------------
	// Kit tabs and REST actions
	// ------------------------------------------------------------------

	private int nextRequestSeq(String kit) {
		synchronized (this) {
			int seq = requestSeqByKit.getOrDefault(kit, 0) + 1;
			requestSeqByKit.put(kit, seq);
			return seq;
		}
	}

	private boolean isCurrentSeq(String kit, int seq) {
		synchronized (this) {
			return requestSeqByKit.getOrDefault(kit, 0) == seq;
		}
	}

	private boolean isLoading(String kit) {
		synchronized (this) {
			return loadingKits.contains(kit);
		}
	}

	private boolean isSaving(String kit) {
		synchronized (this) {
			return savingKits.contains(kit);
		}
	}

	private boolean isResetting(String kit) {
		synchronized (this) {
			return resettingKits.contains(kit);
		}
	}

	private boolean isBusy(String kit) {
		synchronized (this) {
			return loadingKits.contains(kit) || savingKits.contains(kit) || resettingKits.contains(kit);
		}
	}

	private void selectKit(String kit) {
		if (kit.equals(kitId)) {
			return;
		}
		LayoutState previous = layout;
		if (previous != null) {
			applyDragResult(drag.restoreCursor(previous));
		}
		LayoutState cached;
		synchronized (this) {
			kitId = kit;
			drag.clearCursor();
			statusMessage = null;
			statusError = false;
			cached = states.get(kit);
			layout = cached;
		}
		if (cached == null && !isLoading(kit)) {
			if (session.getJwt() != null && !session.getJwt().isBlank()) {
				loadCurrentKit();
			} else {
				authWait = true;
				session.ensureAuthenticatedAsync();
			}
		}
		updateButtons();
	}

	private void loadCurrentKit() {
		final String requestedKit;
		final int seq;
		synchronized (this) {
			if (session.getJwt() == null || session.getJwt().isBlank()) {
				authWait = true;
				session.ensureAuthenticatedAsync();
				return;
			}
			requestedKit = kitId;
			if (loadingKits.contains(requestedKit) || savingKits.contains(requestedKit)
					|| resettingKits.contains(requestedKit)) {
				return;
			}
			authWait = false;
			loadingKits.add(requestedKit);
			if (requestedKit.equals(kitId)) {
				statusMessage = null;
				statusError = false;
			}
			seq = nextRequestSeq(requestedKit);
		}
		session.fetchLoadoutAsync(requestedKit).whenComplete((response, throwable) -> {
			final Throwable failure = throwable;
			final LayoutState parsed = failure == null
					? parseLayout(response == null ? null : response.inventory)
					: null;
			runOnClient(() -> {
				synchronized (this) {
					if (!isCurrentSeq(requestedKit, seq)) {
						return;
					}
					loadingKits.remove(requestedKit);
					if (failure != null) {
						if (requestedKit.equals(kitId)) {
							Throwable cause = ApiClient.unwrap(failure);
							setStatusError(cause.getMessage() == null || cause.getMessage().isBlank()
									? "Ошибка загрузки набора"
									: cause.getMessage());
							layout = null;
						}
						updateButtons();
						return;
					}
					states.put(requestedKit, parsed);
					baselines.put(requestedKit, copyLayout(parsed));
					if (requestedKit.equals(kitId)) {
						layout = parsed;
						statusMessage = null;
						statusError = false;
					}
				}
				updateButtons();
			});
		});
		updateButtons();
	}

	private void onSave() {
		final String requestedKit;
		final RestModels.LoadoutUpdate update;
		final int seq;
		synchronized (this) {
			requestedKit = kitId;
			LayoutState state = layout;
			if (state == null || isBusy(requestedKit)) {
				return;
			}
			if (session.getJwt() == null || session.getJwt().isBlank()) {
				authWait = true;
				session.ensureAuthenticatedAsync();
				return;
			}
			if (!applyDragResult(drag.placeCursor(state))) {
				return;
			}
			savingKits.add(requestedKit);
			statusMessage = "Сохранение...";
			statusError = false;
			seq = nextRequestSeq(requestedKit);
			update = buildUpdate(state);
		}
		session.saveLoadoutAsync(requestedKit, update).whenComplete((response, throwable) -> {
			final Throwable failure = throwable;
			final LayoutState saved = failure == null
					? parseLayout(response == null ? null : response.inventory)
					: null;
			runOnClient(() -> {
				synchronized (this) {
					if (!isCurrentSeq(requestedKit, seq)) {
						savingKits.remove(requestedKit);
						updateButtons();
						return;
					}
					savingKits.remove(requestedKit);
					if (failure != null) {
						if (requestedKit.equals(kitId)) {
							Throwable cause = ApiClient.unwrap(failure);
							setStatusError(cause.getMessage() == null || cause.getMessage().isBlank()
									? "Ошибка сохранения набора"
									: cause.getMessage());
						}
						updateButtons();
						return;
					}
					states.put(requestedKit, saved);
					baselines.put(requestedKit, copyLayout(saved));
					if (requestedKit.equals(kitId)) {
						layout = saved;
						statusMessage = "Сохранено!";
						statusError = false;
					}
				}
				updateButtons();
			});
		});
		updateButtons();
	}

	private void onReset() {
		final String requestedKit;
		final int seq;
		synchronized (this) {
			requestedKit = kitId;
			LayoutState state = layout;
			if (state == null || isBusy(requestedKit)) {
				return;
			}
			if (session.getJwt() == null || session.getJwt().isBlank()) {
				authWait = true;
				session.ensureAuthenticatedAsync();
				return;
			}
			drag.clearCursor();
			resettingKits.add(requestedKit);
			statusMessage = "Сброс...";
			statusError = false;
			seq = nextRequestSeq(requestedKit);
		}
		session.resetLoadoutAsync(requestedKit).whenComplete((response, throwable) -> {
			final Throwable failure = throwable;
			final LayoutState reset = failure == null
					? parseLayout(response == null ? null : response.inventory)
					: null;
			runOnClient(() -> {
				synchronized (this) {
					if (!isCurrentSeq(requestedKit, seq)) {
						resettingKits.remove(requestedKit);
						updateButtons();
						return;
					}
					resettingKits.remove(requestedKit);
					if (failure != null) {
						if (requestedKit.equals(kitId)) {
							Throwable cause = ApiClient.unwrap(failure);
							setStatusError(cause.getMessage() == null || cause.getMessage().isBlank()
									? "Ошибка сброса набора"
									: cause.getMessage());
						}
						updateButtons();
						return;
					}
					states.put(requestedKit, reset);
					baselines.put(requestedKit, copyLayout(reset));
					if (requestedKit.equals(kitId)) {
						layout = reset;
						statusMessage = "Набор сброшен к стандартному";
						statusError = false;
					}
				}
				updateButtons();
			});
		});
		updateButtons();
	}

	private void updateButtons() {
		if (saveButton == null || resetButton == null || swordTab == null
				|| uhcTab == null || axeTab == null) {
			return;
		}
		String current = kitId;
		boolean loading = isLoading(current);
		boolean saving = isSaving(current);
		boolean resetting = isResetting(current);
		boolean busy = loading || saving || resetting;
		swordTab.active = true;
		uhcTab.active = true;
		axeTab.active = true;
		saveButton.setMessage(Component.literal(saving ? "Сохранение..." : "Сохранить"));
		resetButton.setMessage(Component.literal(resetting ? "Сброс..." : "Сбросить"));
		saveButton.active = !busy && layout != null;
		resetButton.active = !busy && layout != null;
	}

	private void setStatusError(String message) {
		statusMessage = message;
		statusError = true;
		session.showSystemToast(message, SystemToastOverlay.Kind.ERROR);
	}

	private boolean applyDragResult(LoadoutDragState.Result result) {
		if (result == null) {
			return false;
		}
		if (result.error != null) {
			setStatusError(result.error);
		} else if (result.clearStatus) {
			statusMessage = null;
			statusError = false;
		}
		return result.handled;
	}

	// ------------------------------------------------------------------
	// Layout model conversion
	// ------------------------------------------------------------------

	static final class LayoutState {
		final RestModels.LoadoutSlot[] slots = new RestModels.LoadoutSlot[41];
		final Map<String, RestModels.LoadoutSlot> armor = new LinkedHashMap<>();
	}

	private static LayoutState parseLayout(RestModels.LoadoutInventory inventory) {
		LayoutState state = new LayoutState();
		if (inventory == null) {
			return state;
		}
		if (inventory.armor != null) {
			for (Map.Entry<String, RestModels.LoadoutSlot> entry : inventory.armor.entrySet()) {
				if (entry.getKey() != null && entry.getValue() != null) {
					state.armor.put(entry.getKey(), copySlot(entry.getValue(), null));
				}
			}
		}
		if (inventory.hotbar != null) {
			for (RestModels.LoadoutSlot slot : inventory.hotbar) {
				if (slot != null && slot.slot != null && slot.slot >= 0 && slot.slot <= 8) {
					state.slots[slot.slot] = copySlot(slot, slot.slot);
				}
			}
		}
		if (inventory.inventory != null) {
			for (RestModels.LoadoutSlot slot : inventory.inventory) {
				if (slot != null && slot.slot != null && slot.slot >= 9 && slot.slot <= 35) {
					state.slots[slot.slot] = copySlot(slot, slot.slot);
				}
			}
		}
		if (inventory.offhand != null) {
			state.slots[HOTBAR_SLOT] = copySlot(inventory.offhand, HOTBAR_SLOT);
		}
		return state;
	}

	private static LayoutState copyLayout(LayoutState source) {
		LayoutState copy = new LayoutState();
		if (source == null) {
			return copy;
		}
		for (int i = 0; i <= HOTBAR_SLOT; i++) {
			RestModels.LoadoutSlot slot = source.slots[i];
			if (slot != null) {
				copy.slots[i] = copySlot(slot, slot.slot);
			}
		}
		for (Map.Entry<String, RestModels.LoadoutSlot> entry : source.armor.entrySet()) {
			if (entry.getKey() != null && entry.getValue() != null) {
				copy.armor.put(entry.getKey(), copySlot(entry.getValue(), null));
			}
		}
		return copy;
	}

	private static boolean layoutsEqual(LayoutState first, LayoutState second) {
		if (first == second) {
			return true;
		}
		if (first == null || second == null) {
			return false;
		}
		for (int i = 0; i <= HOTBAR_SLOT; i++) {
			if (!slotsEqual(first.slots[i], second.slots[i])) {
				return false;
			}
		}
		Set<String> armorKeys = new HashSet<>(first.armor.keySet());
		armorKeys.addAll(second.armor.keySet());
		for (String key : armorKeys) {
			if (!slotsEqual(first.armor.get(key), second.armor.get(key))) {
				return false;
			}
		}
		return true;
	}

	private static boolean slotsEqual(RestModels.LoadoutSlot a, RestModels.LoadoutSlot b) {
		if (a == b) {
			return true;
		}
		if (a == null || b == null) {
			return false;
		}
		return Objects.equals(a.slot, b.slot)
				&& Objects.equals(a.item, b.item)
				&& Objects.equals(a.count, b.count)
				&& Objects.equals(a.customItem, b.customItem)
				&& Objects.equals(a.damage, b.damage)
				&& Objects.equals(a.maxDamage, b.maxDamage)
				&& Objects.equals(a.enchantments, b.enchantments);
	}

	private static RestModels.LoadoutSlot copySlot(RestModels.LoadoutSlot source, Integer slot) {
		RestModels.LoadoutSlot copy = new RestModels.LoadoutSlot();
		copy.slot = slot;
		copy.item = source.item;
		copy.count = source.count;
		copy.customItem = source.customItem;
		copy.damage = source.damage;
		copy.maxDamage = source.maxDamage;
		if (source.enchantments != null) {
			copy.enchantments = new LinkedHashMap<>(source.enchantments);
		}
		return copy;
	}

	private static RestModels.LoadoutUpdate buildUpdate(LayoutState state) {
		RestModels.LoadoutUpdate update = new RestModels.LoadoutUpdate();
		update.armor = new LinkedHashMap<>();
		for (String key : ARMOR_KEYS) {
			RestModels.LoadoutSlot armorSlot = state.armor.get(key);
			if (armorSlot == null) {
				update.armor.put(key, null);
			} else {
				RestModels.LoadoutSlot copy = copySlot(armorSlot, null);
				if (copy.count == null) {
					copy.count = 1;
				}
				update.armor.put(key, copy);
			}
		}
		update.hotbar = new ArrayList<>();
		for (int i = 0; i <= 8; i++) {
			if (state.slots[i] != null) {
				update.hotbar.add(copySlot(state.slots[i], i));
			}
		}
		update.inventory = new ArrayList<>();
		for (int i = 9; i <= 35; i++) {
			if (state.slots[i] != null) {
				update.inventory.add(copySlot(state.slots[i], i));
			}
		}
		update.offhand = state.slots[HOTBAR_SLOT] == null
				? null
				: copySlot(state.slots[HOTBAR_SLOT], null);
		return update;
	}

	// ------------------------------------------------------------------
	// Interaction
	// ------------------------------------------------------------------

	@Override
	public void mouseMoved(double mouseX, double mouseY) {
		lastMouseX = mouseX;
		lastMouseY = mouseY;
		super.mouseMoved(mouseX, mouseY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (handleKeyHotkey(event)) {
			return true;
		}
		return super.keyPressed(event);
	}

	private boolean handleKeyHotkey(KeyEvent event) {
		Minecraft mc = this.minecraft;
		if (mc == null || mc.options == null) {
			return false;
		}
		int target = drag.hotbarBindTarget(mc, event);
		if (target < 0) {
			return false;
		}
		int slot = lastMouseX >= 0 ? grid.slotAt(lastMouseX, lastMouseY) : -1;
		int armor = lastMouseX >= 0 ? grid.armorIndexAt(lastMouseX, lastMouseY) : -1;
		if (slot < 0 && armor < 0) {
			return false;
		}
		LayoutState state = layout;
		if (state == null || isBusy(kitId)) {
			return false;
		}
		return applyDragResult(drag.swapWithBoundSlot(state, slot, armor, target));
	}

	private boolean handleMouseHotkey(MouseButtonEvent event) {
		Minecraft mc = this.minecraft;
		if (mc == null || mc.options == null) {
			return false;
		}
		int target = drag.hotbarBindTarget(mc, event);
		if (target < 0) {
			return false;
		}
		int slot = grid.slotAt(event.x(), event.y());
		int armor = grid.armorIndexAt(event.x(), event.y());
		if (slot < 0 && armor < 0) {
			return false;
		}
		LayoutState state = layout;
		if (state == null || isBusy(kitId)) {
			return false;
		}
		return applyDragResult(drag.swapWithBoundSlot(state, slot, armor, target));
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (confirmDialog.isOpen()) {
			confirmDialog.mouseClicked(this, event);
			return true;
		}
		if (DuelInviteToastOverlay.mouseClicked(this, event, session)
				|| FriendRequestToastOverlay.mouseClicked(this, event, session)) {
			return true;
		}
		if (handleMouseHotkey(event)) {
			return true;
		}
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (event.button() != 0 && event.button() != 1) {
			return false;
		}
		LayoutState state = layout;
		if (state == null || isBusy(kitId)) {
			return false;
		}
		int armorIndex = grid.armorIndexAt(event.x(), event.y());
		if (armorIndex >= 0) {
			return applyDragResult(drag.clickArmor(state, armorIndex));
		}
		int slot = grid.slotAt(event.x(), event.y());
		if (slot < 0) {
			return false;
		}
		return applyDragResult(drag.clickSlot(state, slot, event.button()));
	}

	// ------------------------------------------------------------------
	// Rendering
	// ------------------------------------------------------------------

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		lastMouseX = mouseX;
		lastMouseY = mouseY;
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);

		int cx = width / 2;
		graphics.drawCenteredString(font, "РЕДАКТОР НАБОРОВ", cx, titleY, DuelTheme.TITLE);

		LayoutState state = layout;
		int hoveredSlot = grid.slotAt(mouseX, mouseY);
		int hoveredArmor = state == null ? -1 : grid.armorIndexAt(mouseX, mouseY);
		grid.render(graphics, font, state, hoveredSlot, hoveredArmor);

		if (state == null) {
			String message;
			int color;
			if (isLoading(kitId)) {
				message = "Загрузка набора...";
				color = DuelTheme.YELLOW;
			} else if (statusMessage != null && !statusMessage.isBlank()) {
				message = statusMessage;
				color = statusError ? DuelTheme.RED : DuelTheme.MUTED;
			} else {
				message = session.isAuthInProgress() ? "Авторизация..." : "Требуется авторизация";
				color = session.isAuthInProgress() ? DuelTheme.MUTED : DuelTheme.RED;
			}
			UiWidgets.drawCentered(graphics, font, message, cx, statusY, contentW, color);
		} else if (statusMessage != null && !statusMessage.isBlank()) {
			boolean pending = isSaving(kitId) || isResetting(kitId);
			UiWidgets.drawCentered(graphics, font, statusMessage, cx, statusY, contentW,
					statusError ? DuelTheme.RED : (pending ? DuelTheme.YELLOW : DuelTheme.GREEN));
		}

		// Hover tooltip (set before super.render so Screen renders it on top).
		grid.setTooltip(graphics, font, state, drag.getCursor(), hoveredSlot, hoveredArmor,
				mouseX, mouseY);

		super.render(graphics, mouseX, mouseY, delta);

		// Item held by the cursor, drawn under the mouse on top of all widgets.
		RestModels.LoadoutSlot cursor = drag.getCursor();
		if (cursor != null) {
			ItemStack stack = LoadoutRenderUtil.buildStack(cursor, 1);
			if (!stack.isEmpty()) {
				graphics.renderItem(stack, mouseX - 8, mouseY - 8);
				graphics.renderItemDecorations(font, stack, mouseX - 8, mouseY - 8);
			}
		}
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		confirmDialog.render(graphics, font, this, mouseX, mouseY);
	}
}
