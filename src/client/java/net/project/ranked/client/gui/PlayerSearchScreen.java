package net.project.ranked.client.gui;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.network.ApiClient;
import net.project.ranked.client.state.DuelSession;

/**
 * Player search with live debounced autocomplete
 * ({@code GET /api/v1/players/search?q=...}) and quick friend/duel actions.
 */
public final class PlayerSearchScreen extends Screen {
	private static final int DEBOUNCE_MS = 250;
	private static final int MAX_ROWS = 6;
	private static final int BUTTON_GAP = 6;
	private static final String SELF_LABEL = "(Вы)";

	private final DuelSession session;
	private final Screen parent;

	private EditBox searchBox;
	private volatile RestModels.PlayerSearchResponse data;
	private volatile String error;
	private volatile boolean loading;
	private volatile boolean authWait;
	private volatile String lastRequestedQuery;
	private int requestSeq;

	private String savedQuery = "";
	private String lastSeenInput = "";
	private long lastInputChangeMs;
	private final Set<String> pendingFriendActions = ConcurrentHashMap.newKeySet();
	private final Set<String> pendingBlocks = ConcurrentHashMap.newKeySet();
	private final UiWidgets.ConfirmDialog confirmDialog = new UiWidgets.ConfirmDialog();

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int contentX;
	private int contentW;
	private int titleY;
	private int searchY;
	private int searchH;
	private int headerY;
	private int separatorY;
	private int rowsTop;
	private int footerY;
	private int rowHeight;
	private int buttonSize;
	private int maxVisibleRows;

	public PlayerSearchScreen(DuelSession session) {
		this(session, null);
	}

	public PlayerSearchScreen(DuelSession session, Screen parent) {
		super(Component.literal("Поиск игроков"));
		this.session = session;
		this.parent = parent;
	}

	@Override
	protected void init() {
		session.ensureAuthenticatedAsync();

		int availableH = Math.max(120, height - 4);
		cardW = Math.max(220, Math.min(400, width - 10));
		cardH = Math.min(availableH, 214);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;
		contentX = cardX + 12;
		contentW = Math.max(60, cardW - 24);

		titleY = cardY + 9;
		searchY = cardY + 23;
		searchH = 16;
		headerY = searchY + searchH + 6;
		separatorY = headerY + 11;
		rowsTop = separatorY + 3;
		footerY = cardY + cardH - 14;
		rowHeight = 22;
		buttonSize = 20;
		int tableH = Math.max(rowHeight, footerY - 4 - rowsTop);
		maxVisibleRows = Math.max(1, Math.min(MAX_ROWS, tableH / rowHeight));

		searchBox = new EditBox(font, contentX, searchY, contentW, searchH,
				Component.literal("Поиск игрока"));
		searchBox.setHint(Component.literal("Поиск игрока по нику..."));
		searchBox.setMaxLength(16);
		searchBox.setTextColor(DuelTheme.TEXT);
		if (!savedQuery.isEmpty()) {
			searchBox.setValue(savedQuery);
		}
		addRenderableWidget(searchBox);
		setInitialFocus(searchBox);

		addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::onClose));
		lastSeenInput = searchBox.getValue() == null ? "" : searchBox.getValue().trim();
		lastInputChangeMs = System.currentTimeMillis();
	}

	@Override
	public void tick() {
		super.tick();
		if (searchBox == null) {
			return;
		}
		String raw = searchBox.getValue();
		String query = raw == null ? "" : raw.trim();
		long now = System.currentTimeMillis();
		if (!query.equals(lastSeenInput)) {
			lastSeenInput = query;
			savedQuery = query;
			lastInputChangeMs = now;
			synchronized (this) {
				requestSeq++;
				loading = false;
				error = null;
				lastRequestedQuery = null;
				data = null;
			}
		}

		if (authWait && !loading && session.isAuthenticated()) {
			authWait = false;
			if (query.length() >= 2) {
				triggerSearch(query);
			}
			return;
		}

		if (query.length() >= 2
				&& !loading
				&& !query.equals(lastRequestedQuery)
				&& now - lastInputChangeMs >= DEBOUNCE_MS) {
			triggerSearch(query);
		}
	}

	private void triggerSearch(String query) {
		synchronized (this) {
			String token = session.getJwt();
			if (token == null || token.isBlank()) {
				loading = false;
				requestSeq++;
				lastRequestedQuery = null;
				authWait = true;
				error = session.isAuthInProgress() ? "Авторизация..." : "Требуется авторизация";
				session.ensureAuthenticatedAsync();
				return;
			}
			authWait = false;
			loading = true;
			error = null;
			lastRequestedQuery = query;
			int seq = ++requestSeq;
			CompletableFuture<RestModels.PlayerSearchResponse> future;
			try {
				future = session.searchPlayers(query);
			} catch (RuntimeException e) {
				loading = false;
				data = null;
				error = describeError(ApiClient.unwrap(e), "Ошибка поиска игроков");
				session.showSystemToast(error, SystemToastOverlay.Kind.ERROR);
				return;
			}
			future.whenComplete((response, throwable) -> {
				synchronized (this) {
					if (seq != requestSeq) {
						return;
					}
					loading = false;
					if (throwable != null) {
						data = null;
						error = describeError(ApiClient.unwrap(throwable), "Ошибка поиска игроков");
						session.showSystemToast(error, SystemToastOverlay.Kind.ERROR);
					} else {
						RestModels.PlayerSearchResponse safe = response;
						if (safe == null) {
							safe = new RestModels.PlayerSearchResponse();
							safe.players = List.of();
						}
						data = safe;
						error = null;
					}
				}
			});
		}
	}

	private boolean isSelf(RestModels.PlayerSearchEntry entry) {
		if (entry == null || entry.uuid == null || entry.uuid.isBlank()) {
			return false;
		}
		String myUuid = session.getSelfUuid();
		return myUuid != null && !myUuid.isBlank()
				&& entry.uuid.trim().equalsIgnoreCase(myUuid.trim());
	}

	private static String friendStatus(RestModels.PlayerSearchEntry entry) {
		if (entry == null) {
			return "NONE";
		}
		if (entry.friendStatus != null && !entry.friendStatus.isBlank()) {
			return entry.friendStatus.trim().toUpperCase(Locale.ROOT);
		}
		return Boolean.TRUE.equals(entry.isFriend) ? "ACCEPTED" : "NONE";
	}

	private void toggleFriend(RestModels.PlayerSearchEntry entry) {
		if (entry == null || entry.uuid == null || entry.uuid.isBlank() || isSelf(entry)) {
			return;
		}
		String status = friendStatus(entry);
		String uuid = entry.uuid;
		if ("ACCEPTED".equals(status)) {
			String username = entry.username == null || entry.username.isBlank()
					? "игрока"
					: entry.username;
			confirmDialog.open("Удалить " + username + " из друзей?", "Удалить", "Отмена",
					() -> requestRemoveFriend(uuid));
			return;
		}
		String fallback;
		String nextStatus;
		boolean nextFriend;
		CompletableFuture<RestModels.OkResponse> request;
		switch (status) {
			case "INCOMING" -> {
				fallback = "Не удалось принять заявку";
				nextStatus = "ACCEPTED";
				nextFriend = true;
				request = session.acceptFriendRequest(uuid);
			}
			case "NONE" -> {
				fallback = "Не удалось отправить заявку";
				nextStatus = "OUTGOING";
				nextFriend = false;
				request = session.addFriend(uuid);
			}
			default -> {
				return;
			}
		}
		if (!pendingFriendActions.add(uuid)) {
			return;
		}
		final String targetStatus = nextStatus;
		final boolean targetFriend = nextFriend;
		request.whenComplete((response, throwable) -> {
			pendingFriendActions.remove(uuid);
			if (throwable != null) {
				session.showSystemToast(describeError(ApiClient.unwrap(throwable), fallback),
						SystemToastOverlay.Kind.ERROR);
				return;
			}
			synchronized (this) {
				RestModels.PlayerSearchResponse snapshot = data;
				if (snapshot != null && snapshot.players != null) {
					for (RestModels.PlayerSearchEntry item : snapshot.players) {
						if (item != null && item.uuid != null && item.uuid.equalsIgnoreCase(uuid)) {
							item.isFriend = targetFriend;
							item.friendStatus = targetStatus;
						}
					}
					data = snapshot;
				}
			}
		});
	}

	private void requestBlockPlayer(RestModels.PlayerSearchEntry entry) {
		if (entry == null || entry.uuid == null || entry.uuid.isBlank() || isSelf(entry)) {
			return;
		}
		String uuid = entry.uuid;
		if (!pendingBlocks.add(uuid)) {
			return;
		}
		session.blockPlayer(uuid).whenComplete((response, throwable) -> {
			pendingBlocks.remove(uuid);
			if (throwable != null) {
				session.showSystemToast(
						describeError(ApiClient.unwrap(throwable), "Не удалось заблокировать игрока"),
						SystemToastOverlay.Kind.ERROR);
				return;
			}
			synchronized (this) {
				RestModels.PlayerSearchResponse snapshot = data;
				if (snapshot != null && snapshot.players != null) {
					for (RestModels.PlayerSearchEntry item : snapshot.players) {
						if (item != null && item.uuid != null && item.uuid.equalsIgnoreCase(uuid)) {
							item.isFriend = false;
							item.friendStatus = "NONE";
						}
					}
					data = snapshot;
				}
			}
			session.showTransientNotice("Игрок добавлен в игнор", false);
		});
	}

	private void requestRemoveFriend(String uuid) {
		if (uuid == null || uuid.isBlank()) {
			return;
		}
		if (!pendingFriendActions.add(uuid)) {
			return;
		}
		session.removeFriend(uuid).whenComplete((response, throwable) -> {
			pendingFriendActions.remove(uuid);
			if (throwable != null) {
				session.showSystemToast(
						describeError(ApiClient.unwrap(throwable), "Не удалось удалить друга"),
						SystemToastOverlay.Kind.ERROR);
				return;
			}
			synchronized (this) {
				RestModels.PlayerSearchResponse snapshot = data;
				if (snapshot != null && snapshot.players != null) {
					for (RestModels.PlayerSearchEntry item : snapshot.players) {
						if (item != null && item.uuid != null && item.uuid.equalsIgnoreCase(uuid)) {
							item.isFriend = false;
							item.friendStatus = "NONE";
						}
					}
					data = snapshot;
				}
			}
		});
	}

	private void openInvite(RestModels.PlayerSearchEntry entry) {
		if (entry == null || entry.uuid == null || entry.uuid.isBlank() || isSelf(entry)
				|| minecraft == null) {
			return;
		}
		if (!session.checkBetaAccess()) {
			return;
		}
		minecraft.setScreen(new InviteKitScreen(session, entry.uuid, entry.username, this));
	}

	@Override
	public void onClose() {
		if (confirmDialog.isOpen()) {
			confirmDialog.close();
			return;
		}
		if (minecraft == null) {
			return;
		}
		if (parent != null) {
			minecraft.setScreen(parent);
		} else {
			minecraft.setScreen(new DuelHubScreen(session));
		}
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
		if (super.mouseClicked(event, doubleClick)) {
			return true;
		}
		if (event.button() != 0 || searchBox != null && searchBox.isMouseOver(event.x(), event.y())) {
			return false;
		}
		int row = rowIndexAt(event.x(), event.y());
		RestModels.PlayerSearchResponse snapshot = data;
		if (row < 0 || snapshot == null || snapshot.players == null || row >= snapshot.players.size()) {
			return false;
		}
		RestModels.PlayerSearchEntry entry = snapshot.players.get(row);
		if (entry == null) {
			return false;
		}
		int rowTop = rowsTop + row * rowHeight;
		int buttonY = rowTop + (rowHeight - buttonSize) / 2;
		int duelX = contentX + contentW - buttonSize;
		int blockX = duelX - BUTTON_GAP - buttonSize;
		int friendX = blockX - BUTTON_GAP - buttonSize;
		if (isSelf(entry)) {
			if (inRect(event.x(), event.y(), friendX, buttonY,
					duelX + buttonSize - friendX, buttonSize)) {
				return true;
			}
		} else {
			if (inRect(event.x(), event.y(), friendX, buttonY, buttonSize, buttonSize)) {
				if (!pendingFriendActions.contains(entry.uuid) && !pendingBlocks.contains(entry.uuid)) {
					toggleFriend(entry);
				}
				return true;
			}
			if (inRect(event.x(), event.y(), blockX, buttonY, buttonSize, buttonSize)) {
				if (!pendingBlocks.contains(entry.uuid)) {
					confirmDialog.open(
							"Заблокировать игрока? Он будет удалён из списка друзей и не сможет отправлять вам вызовы.",
							"Подтвердить", "Отмена", () -> requestBlockPlayer(entry));
				}
				return true;
			}
			if (inRect(event.x(), event.y(), duelX, buttonY, buttonSize, buttonSize)) {
				openInvite(entry);
				return true;
			}
		}
		if (entry.uuid != null && !entry.uuid.isBlank() && minecraft != null) {
			minecraft.setScreen(new ProfileScreen(session, entry.uuid, this));
			return true;
		}
		return false;
	}

	private int rowIndexAt(double mouseX, double mouseY) {
		if (mouseX < contentX || mouseX >= contentX + contentW || mouseY < rowsTop) {
			return -1;
		}
		RestModels.PlayerSearchResponse snapshot = data;
		if (snapshot == null || snapshot.players == null || snapshot.players.isEmpty()) {
			return -1;
		}
		int row = (int) Math.floor((mouseY - rowsTop) / (double) rowHeight);
		if (row < 0 || row >= Math.min(maxVisibleRows, snapshot.players.size())) {
			return -1;
		}
		return row;
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);
		int cx = width / 2;
		graphics.drawCenteredString(font, "ПОИСК ИГРОКА", cx, titleY, DuelTheme.TITLE);

		graphics.drawString(font, "Игрок", contentX + 2, headerY, DuelTheme.MUTED, false);
		UiWidgets.drawRight(graphics, font, "Действия", contentX + contentW, headerY, contentW / 2,
				DuelTheme.MUTED);
		UiWidgets.drawSeparator(graphics, contentX, separatorY, contentW);

		String query = searchBox == null || searchBox.getValue() == null
				? ""
				: searchBox.getValue().trim();
		RestModels.PlayerSearchResponse snapshot = data;
		List<RestModels.PlayerSearchEntry> players = snapshot == null ? null : snapshot.players;
		int count = players == null ? 0 : Math.min(maxVisibleRows, players.size());
		int hoverRow = rowIndexAt(mouseX, mouseY);

		if (count > 0) {
			for (int i = 0; i < count; i++) {
				RestModels.PlayerSearchEntry entry = players.get(i);
				if (entry == null) {
					continue;
				}
				int rowTop = rowsTop + i * rowHeight;
				int textY = rowTop + (rowHeight - 8) / 2;
				UiWidgets.drawRowBackground(graphics, contentX, rowTop, contentW, rowHeight, i,
						i == hoverRow);

				boolean online = Boolean.TRUE.equals(entry.isOnline);
				int dotColor = online ? DuelTheme.GREEN : DuelTheme.MUTED;
				int dotY = rowTop + (rowHeight - 5) / 2;
				graphics.fill(contentX + 3, dotY, contentX + 8, dotY + 5, dotColor);

				boolean self = isSelf(entry);
				int duelX = contentX + contentW - buttonSize;
				int blockX = duelX - BUTTON_GAP - buttonSize;
				int friendX = blockX - BUTTON_GAP - buttonSize;
				int nameX = contentX + 11;
				int selfLabelW = font.width(SELF_LABEL);
				int nameMaxW = self
						? Math.max(8, contentX + contentW - selfLabelW - 5 - nameX)
						: Math.max(8, friendX - 5 - nameX);
				String username = entry.username == null || entry.username.isBlank() ? "—" : entry.username;
				UiWidgets.drawLeft(graphics, font, username, nameX, textY, nameMaxW,
						online ? DuelTheme.TEXT : DuelTheme.SILVER);

				if (self) {
					UiWidgets.drawRight(graphics, font, SELF_LABEL, contentX + contentW, textY,
							selfLabelW + 2, DuelTheme.MUTED);
					continue;
				}

				int buttonY = rowTop + (rowHeight - buttonSize) / 2;
				boolean friendHovered = inRect(mouseX, mouseY, friendX, buttonY, buttonSize, buttonSize);
				boolean blockHovered = inRect(mouseX, mouseY, blockX, buttonY, buttonSize, buttonSize);
				boolean duelHovered = inRect(mouseX, mouseY, duelX, buttonY, buttonSize, buttonSize);
				boolean blockPending = entry.uuid != null && pendingBlocks.contains(entry.uuid);
				boolean pending = entry.uuid != null
						&& (pendingFriendActions.contains(entry.uuid) || blockPending);
				String status = friendStatus(entry);
				String friendLabel;
				String friendTooltip;
				int friendColor;
				boolean friendDisabled = pending;
				boolean friendDanger = false;
				switch (status) {
					case "ACCEPTED" -> {
						friendLabel = "✕";
						friendTooltip = "Удалить из друзей";
						friendColor = DuelTheme.DANGER;
						friendDanger = true;
					}
					case "OUTGOING" -> {
						friendLabel = "…";
						friendTooltip = "Заявка отправлена";
						friendColor = DuelTheme.MUTED;
						friendDisabled = true;
					}
					case "INCOMING" -> {
						friendLabel = "✔";
						friendTooltip = "Принять заявку";
						friendColor = DuelTheme.GOLD;
					}
					default -> {
						friendLabel = "+";
						friendTooltip = "Добавить в друзья";
						friendColor = DuelTheme.GOLD;
					}
				}
				drawIconButton(graphics, friendX, buttonY, buttonSize, buttonSize, friendLabel,
						friendColor, friendHovered, friendDisabled, friendDanger, mouseX, mouseY,
						friendTooltip);
				drawIconButton(graphics, blockX, buttonY, buttonSize, buttonSize, "⊘",
						DuelTheme.MUTED, blockHovered, blockPending, false, mouseX, mouseY,
						"Заблокировать игрока (в игнор)");
				drawIconButton(graphics, duelX, buttonY, buttonSize, buttonSize, "⚔", DuelTheme.GOLD,
						duelHovered, false, false, mouseX, mouseY, "Вызов на дуэль");
			}
		} else if (loading || (query.length() >= 2 && error == null && snapshot == null
				&& lastRequestedQuery == null)) {
			UiWidgets.drawCentered(graphics, font, "Поиск...", cx, rowsTop + 28, contentW, DuelTheme.YELLOW);
		} else if (error != null) {
			UiWidgets.drawCentered(graphics, font, error, cx, rowsTop + 28, contentW, DuelTheme.RED);
		} else if (query.length() < 2) {
			UiWidgets.drawCentered(graphics, font, "Введите минимум 2 символа", cx, rowsTop + 28,
					contentW, DuelTheme.MUTED);
		} else {
			UiWidgets.drawCentered(graphics, font, "Игроки не найдены", cx, rowsTop + 28, contentW,
					DuelTheme.MUTED);
		}

		if (loading) {
			UiWidgets.drawCentered(graphics, font, "Поиск...", cx, footerY, contentW,
					DuelTheme.YELLOW);
		}

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		confirmDialog.render(graphics, font, this, mouseX, mouseY);
	}

	private void drawIconButton(GuiGraphics graphics, int x, int y, int width, int height,
			String symbol, int symbolColor, boolean hovered, boolean disabled, boolean danger,
			int mouseX, int mouseY, String tooltip) {
		boolean highlight = hovered && !disabled;
		int fill;
		int border;
		if (disabled) {
			fill = 0xFF151C27;
			border = danger ? 0xFF4A252B : 0xFF232D3D;
		} else if (danger) {
			fill = highlight ? 0xFF3A1E26 : 0xFF261A20;
			border = highlight ? DuelTheme.DANGER : 0xFF7A2C34;
		} else {
			fill = highlight ? DuelTheme.ROW_HOVER : DuelTheme.PANEL_BG;
			border = highlight ? DuelTheme.GOLD : DuelTheme.BORDER;
		}
		graphics.fill(x, y, x + width, y + height, fill);
		graphics.renderOutline(x, y, width, height, border);
		int color;
		if (disabled) {
			color = DuelTheme.MUTED;
		} else if (danger) {
			color = highlight ? DuelTheme.TITLE : DuelTheme.DANGER;
		} else {
			color = symbolColor;
		}
		int maxSymbolWidth = Math.max(0, width - 4);
		String fitted = font.width(symbol) <= maxSymbolWidth
				? symbol
				: font.plainSubstrByWidth(symbol, maxSymbolWidth);
		graphics.drawCenteredString(font, fitted, x + width / 2, y + Math.max(0, (height - 8) / 2),
				color);
		if (hovered) {
			graphics.setComponentTooltipForNextFrame(font, List.of(Component.literal(tooltip)),
					mouseX, mouseY);
		}
	}

	private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private static String describeError(Throwable cause, String fallback) {
		String message = cause == null ? null : cause.getMessage();
		return message == null || message.isBlank() ? fallback : message;
	}
}
