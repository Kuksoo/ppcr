package net.project.ranked.client.gui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.network.ApiClient;
import net.project.ranked.client.state.DuelSession;

/**
 * Friends and incoming friend requests ({@code GET /api/v1/friends},
 * {@code GET /api/v1/friends/requests}) with sorting, stats and quick actions.
 */
public final class FriendsScreen extends Screen {
	private static final int ACTION_GAP = 8;
	private static final int TAB_GAP = 4;
	private static final int SORT_GAP = 4;

	private enum ViewMode {
		FRIENDS,
		REQUESTS,
		BLOCKS
	}

	private enum SortMode {
		ONLINE("Онлайн"),
		MATCHES("Матчи"),
		WINS("Победы"),
		WINRATE("Винрейт");

		final String label;

		SortMode(String label) {
			this.label = label;
		}
	}

	private final DuelSession session;
	private final Screen parent;

	private volatile RestModels.FriendsResponse data;
	private volatile RestModels.FriendRequestsResponse requestsData;
	private volatile RestModels.BlocksResponse blocksData;
	private volatile String error;
	private volatile String requestsError;
	private volatile String blocksError;
	private volatile boolean loading;
	private volatile boolean requestsLoading;
	private volatile boolean blocksLoading;
	private volatile boolean authWait;
	private volatile boolean needsReload;
	private long lastFriendRemovedRevision;
	private int requestSeq;
	private int requestsSeq;
	private int blocksSeq;
	private ViewMode viewMode = ViewMode.FRIENDS;
	private SortMode sortMode = SortMode.ONLINE;
	private List<RestModels.FriendEntry> cachedFriends;
	private List<RestModels.FriendRequestEntry> cachedRequests;
	private int scrollOffset;
	private final Set<String> pendingRemovals = ConcurrentHashMap.newKeySet();
	private final Set<String> pendingBlocks = ConcurrentHashMap.newKeySet();
	private final Set<String> pendingRequestActions = ConcurrentHashMap.newKeySet();
	private final Set<String> pendingUnblocks = ConcurrentHashMap.newKeySet();
	private final List<Button> sortButtons = new ArrayList<>();
	private final UiWidgets.ConfirmDialog confirmDialog = new UiWidgets.ConfirmDialog();

	private Button requestsTabButton;
	private Button blocksTabButton;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int contentX;
	private int contentW;
	private int titleY;
	private int tabsY;
	private int sortY;
	private int friendsHeaderY;
	private int friendsSeparatorY;
	private int friendsRowsTop;
	private int requestsHeaderY;
	private int requestsSeparatorY;
	private int requestsRowsTop;
	private int blocksHeaderY;
	private int blocksSeparatorY;
	private int blocksRowsTop;
	private int footerY;
	private int rowHeight;
	private int buttonSize;
	private int visibleRowsFriends;
	private int visibleRowsRequests;
	private int visibleRowsBlocks;

	public FriendsScreen(DuelSession session) {
		this(session, null);
	}

	public FriendsScreen(DuelSession session, Screen parent) {
		super(Component.literal("Друзья"));
		this.session = session;
		this.parent = parent;
	}

	@Override
	protected void init() {
		session.ensureAuthenticatedAsync();
		lastFriendRemovedRevision = session.getFriendRemovedRevision();

		int availableH = Math.max(120, height - 4);
		cardW = Math.max(220, Math.min(400, width - 10));
		cardH = Math.min(availableH, 240);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;
		contentX = cardX + 12;
		contentW = Math.max(60, cardW - 24);

		titleY = cardY + 9;
		tabsY = cardY + 22;
		sortY = tabsY + 20;
		friendsHeaderY = sortY + 20;
		friendsSeparatorY = friendsHeaderY + 11;
		friendsRowsTop = friendsSeparatorY + 3;
		requestsHeaderY = sortY;
		requestsSeparatorY = requestsHeaderY + 11;
		requestsRowsTop = requestsSeparatorY + 3;
		blocksHeaderY = sortY;
		blocksSeparatorY = blocksHeaderY + 11;
		blocksRowsTop = blocksSeparatorY + 3;
		footerY = cardY + cardH - 14;
		rowHeight = 22;
		buttonSize = 20;
		visibleRowsFriends = Math.max(1, (footerY - 4 - friendsRowsTop) / rowHeight);
		visibleRowsRequests = Math.max(1, (footerY - 4 - requestsRowsTop) / rowHeight);
		visibleRowsBlocks = Math.max(1, (footerY - 4 - blocksRowsTop) / rowHeight);

		int tabsSpace = Math.max(54, contentW - TAB_GAP * 2);
		int friendsTabWidth = Math.max(18, tabsSpace * 26 / 100);
		int requestsTabWidth = Math.max(18, tabsSpace * 40 / 100);
		int blocksTabWidth = Math.max(18, tabsSpace - friendsTabWidth - requestsTabWidth);
		int tabsOverflow = friendsTabWidth + requestsTabWidth + blocksTabWidth - tabsSpace;
		if (tabsOverflow > 0) {
			requestsTabWidth = Math.max(18, requestsTabWidth - tabsOverflow);
		}
		int requestsTabX = contentX + friendsTabWidth + TAB_GAP;
		int blocksTabX = requestsTabX + requestsTabWidth + TAB_GAP;
		addRenderableWidget(new UiWidgets.ToggleButton(
				contentX, tabsY, friendsTabWidth, 18,
				Component.literal("Друзья"),
				() -> viewMode == ViewMode.FRIENDS,
				button -> selectView(ViewMode.FRIENDS)));
		requestsTabButton = addRenderableWidget(new UiWidgets.ToggleButton(
				requestsTabX, tabsY, requestsTabWidth, 18,
				Component.literal("Входящие заявки"),
				() -> viewMode == ViewMode.REQUESTS,
				button -> selectView(ViewMode.REQUESTS)));
		blocksTabButton = addRenderableWidget(new UiWidgets.ToggleButton(
				blocksTabX, tabsY, blocksTabWidth, 18,
				Component.literal("Игнор (ЧС)"),
				() -> viewMode == ViewMode.BLOCKS,
				button -> selectView(ViewMode.BLOCKS)));

		int sortWidth = Math.max(16, (contentW - SORT_GAP * 3) / 4);
		int lastSortWidth = Math.max(16, contentW - (sortWidth + SORT_GAP) * 3);
		int sortX = contentX;
		sortButtons.add(addRenderableWidget(new UiWidgets.ToggleButton(
				sortX, sortY, sortWidth, 18,
				Component.literal(SortMode.ONLINE.label),
				() -> sortMode == SortMode.ONLINE,
				button -> selectSort(SortMode.ONLINE))));
		sortButtons.add(addRenderableWidget(new UiWidgets.ToggleButton(
				sortX + sortWidth + SORT_GAP, sortY, sortWidth, 18,
				Component.literal(SortMode.MATCHES.label),
				() -> sortMode == SortMode.MATCHES,
				button -> selectSort(SortMode.MATCHES))));
		sortButtons.add(addRenderableWidget(new UiWidgets.ToggleButton(
				sortX + (sortWidth + SORT_GAP) * 2, sortY, sortWidth, 18,
				Component.literal(SortMode.WINS.label),
				() -> sortMode == SortMode.WINS,
				button -> selectSort(SortMode.WINS))));
		sortButtons.add(addRenderableWidget(new UiWidgets.ToggleButton(
				sortX + (sortWidth + SORT_GAP) * 3, sortY, lastSortWidth, 18,
				Component.literal(SortMode.WINRATE.label),
				() -> sortMode == SortMode.WINRATE,
				button -> selectSort(SortMode.WINRATE))));

		addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::onClose));
		updateTabs();
		load();
	}

	private void selectView(ViewMode mode) {
		if (mode == viewMode) {
			return;
		}
		viewMode = mode;
		scrollOffset = 0;
		updateTabs();
	}

	private void selectSort(SortMode mode) {
		if (mode == sortMode) {
			return;
		}
		synchronized (this) {
			sortMode = mode;
			cachedFriends = null;
		}
		scrollOffset = 0;
	}

	private void updateTabs() {
		int count = requestCount();
		if (requestsTabButton != null) {
			requestsTabButton.setMessage(Component.literal(count > 0
					? "Входящие заявки (" + count + ")"
					: "Входящие заявки"));
		}
		if (blocksTabButton != null) {
			blocksTabButton.setMessage(Component.literal("Игнор (ЧС)"));
		}
		boolean friendsView = viewMode == ViewMode.FRIENDS;
		for (Button button : sortButtons) {
			button.visible = friendsView;
			button.active = friendsView;
		}
	}

	@Override
	public void tick() {
		super.tick();
		if (authWait && !loading && !requestsLoading && !blocksLoading && session.isAuthenticated()) {
			authWait = false;
			load();
		}
		updateTabs();
		if (viewMode == ViewMode.FRIENDS) {
			clampScroll(sortedFriends().size(), visibleRowsFriends);
		} else if (viewMode == ViewMode.REQUESTS) {
			clampScroll(sortedRequests().size(), visibleRowsRequests);
		} else {
			clampScroll(blockEntries().size(), visibleRowsBlocks);
		}
		long friendRemovedRevision = session.getFriendRemovedRevision();
		if (friendRemovedRevision != lastFriendRemovedRevision) {
			lastFriendRemovedRevision = friendRemovedRevision;
			needsReload = true;
		}
		if (needsReload && !loading && !requestsLoading && !blocksLoading) {
			needsReload = false;
			load();
		}
	}

	private void load() {
		synchronized (this) {
			String token = session.getJwt();
			if (token == null || token.isBlank()) {
				loading = false;
				requestsLoading = false;
				blocksLoading = false;
				requestSeq++;
				requestsSeq++;
				blocksSeq++;
				String authMessage = session.isAuthInProgress() ? "Авторизация..." : "Требуется авторизация";
				error = authMessage;
				requestsError = authMessage;
				blocksError = authMessage;
				authWait = true;
				session.ensureAuthenticatedAsync();
				return;
			}
			authWait = false;
			loading = true;
			requestsLoading = true;
			blocksLoading = true;
			error = null;
			requestsError = null;
			blocksError = null;

			int seq = ++requestSeq;
			session.getFriends().whenComplete((response, throwable) -> {
				synchronized (this) {
					if (seq != requestSeq) {
						return;
					}
					loading = false;
					if (throwable != null) {
						data = null;
						cachedFriends = null;
						error = describeError(ApiClient.unwrap(throwable), "Ошибка загрузки друзей");
						session.showSystemToast(error, SystemToastOverlay.Kind.ERROR);
					} else {
						data = response;
						cachedFriends = null;
						error = null;
					}
				}
			});

			int rseq = ++requestsSeq;
			session.getFriendRequests().whenComplete((response, throwable) -> {
				synchronized (this) {
					if (rseq != requestsSeq) {
						return;
					}
					requestsLoading = false;
					if (throwable != null) {
						requestsData = null;
						cachedRequests = null;
						requestsError = describeError(ApiClient.unwrap(throwable), "Ошибка загрузки заявок");
						session.showSystemToast(requestsError, SystemToastOverlay.Kind.ERROR);
					} else {
						requestsData = response;
						cachedRequests = null;
						requestsError = null;
					}
				}
			});

			int bseq = ++blocksSeq;
			session.getBlocks().whenComplete((response, throwable) -> {
				synchronized (this) {
					if (bseq != blocksSeq) {
						return;
					}
					blocksLoading = false;
					if (throwable != null) {
						blocksData = null;
						blocksError = describeError(ApiClient.unwrap(throwable), "Ошибка загрузки списка игнора");
						session.showSystemToast(blocksError, SystemToastOverlay.Kind.ERROR);
					} else {
						blocksData = response;
						blocksError = null;
					}
				}
			});
		}
	}

	private void removeFriend(RestModels.FriendEntry friend) {
		if (friend == null || friend.uuid == null || friend.uuid.isBlank()) {
			return;
		}
		String uuid = friend.uuid;
		if (!pendingRemovals.add(uuid)) {
			return;
		}
		session.removeFriend(uuid).whenComplete((response, throwable) -> {
			pendingRemovals.remove(uuid);
			if (throwable != null) {
				session.showSystemToast(
						describeError(ApiClient.unwrap(throwable), "Не удалось удалить друга"),
						SystemToastOverlay.Kind.ERROR);
				return;
			}
			synchronized (this) {
				RestModels.FriendsResponse snapshot = data;
				if (snapshot != null && snapshot.friends != null) {
					List<RestModels.FriendEntry> remaining = new ArrayList<>();
					for (RestModels.FriendEntry item : snapshot.friends) {
						if (item == null) {
							continue;
						}
						if (item.uuid != null && item.uuid.equalsIgnoreCase(uuid)) {
							continue;
						}
						remaining.add(item);
					}
					snapshot.friends = remaining;
					data = snapshot;
					cachedFriends = null;
				}
			}
		});
	}

	private void blockFriend(RestModels.FriendEntry friend) {
		if (friend == null || friend.uuid == null || friend.uuid.isBlank()) {
			return;
		}
		String uuid = friend.uuid;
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
			removeFriendLocally(uuid);
			session.showTransientNotice("Игрок добавлен в игнор", false);
		});
	}

	private void removeFriendLocally(String uuid) {
		synchronized (this) {
			RestModels.FriendsResponse snapshot = data;
			if (snapshot != null && snapshot.friends != null) {
				List<RestModels.FriendEntry> remaining = new ArrayList<>();
				for (RestModels.FriendEntry item : snapshot.friends) {
					if (item == null) {
						continue;
					}
					if (item.uuid != null && item.uuid.equalsIgnoreCase(uuid)) {
						continue;
					}
					remaining.add(item);
				}
				snapshot.friends = remaining;
				data = snapshot;
				cachedFriends = null;
			}
		}
	}

	private void acceptRequest(RestModels.FriendRequestEntry request) {
		if (request == null || request.uuid == null || request.uuid.isBlank()) {
			return;
		}
		String uuid = request.uuid;
		if (!pendingRequestActions.add(uuid)) {
			return;
		}
		session.acceptFriendRequest(uuid).whenComplete((response, throwable) -> {
			pendingRequestActions.remove(uuid);
			if (throwable != null) {
				session.showSystemToast(
						describeError(ApiClient.unwrap(throwable), "Не удалось принять заявку"),
						SystemToastOverlay.Kind.ERROR);
				return;
			}
			synchronized (this) {
				removeRequestLocked(uuid);
				needsReload = true;
			}
			session.showTransientNotice("Заявка принята", false);
		});
	}

	private void declineRequest(RestModels.FriendRequestEntry request) {
		if (request == null || request.uuid == null || request.uuid.isBlank()) {
			return;
		}
		String uuid = request.uuid;
		if (!pendingRequestActions.add(uuid)) {
			return;
		}
		session.declineFriendRequest(uuid).whenComplete((response, throwable) -> {
			pendingRequestActions.remove(uuid);
			if (throwable != null) {
				session.showSystemToast(
						describeError(ApiClient.unwrap(throwable), "Не удалось отклонить заявку"),
						SystemToastOverlay.Kind.ERROR);
				return;
			}
			synchronized (this) {
				removeRequestLocked(uuid);
			}
		});
	}

	private void removeRequestLocked(String uuid) {
		RestModels.FriendRequestsResponse snapshot = requestsData;
		if (snapshot == null || snapshot.requests == null) {
			return;
		}
		List<RestModels.FriendRequestEntry> remaining = new ArrayList<>();
		for (RestModels.FriendRequestEntry item : snapshot.requests) {
			if (item == null) {
				continue;
			}
			if (item.uuid != null && item.uuid.equalsIgnoreCase(uuid)) {
				continue;
			}
			remaining.add(item);
		}
		snapshot.requests = remaining;
		requestsData = snapshot;
		cachedRequests = null;
	}

	private void unblockPlayer(RestModels.BlockEntry block) {
		if (block == null || block.uuid == null || block.uuid.isBlank()) {
			return;
		}
		String uuid = block.uuid;
		if (!pendingUnblocks.add(uuid)) {
			return;
		}
		session.unblockPlayer(uuid).whenComplete((response, throwable) -> {
			pendingUnblocks.remove(uuid);
			if (throwable != null) {
				session.showSystemToast(
						describeError(ApiClient.unwrap(throwable), "Не удалось разблокировать игрока"),
						SystemToastOverlay.Kind.ERROR);
				return;
			}
			synchronized (this) {
				RestModels.BlocksResponse snapshot = blocksData;
				if (snapshot != null && snapshot.blocks != null) {
					List<RestModels.BlockEntry> remaining = new ArrayList<>();
					for (RestModels.BlockEntry item : snapshot.blocks) {
						if (item == null) {
							continue;
						}
						if (item.uuid != null && item.uuid.equalsIgnoreCase(uuid)) {
							continue;
						}
						remaining.add(item);
					}
					snapshot.blocks = remaining;
					blocksData = snapshot;
				}
			}
			session.showTransientNotice("Игрок разблокирован", false);
		});
	}

	private synchronized List<RestModels.BlockEntry> blockEntries() {
		RestModels.BlocksResponse snapshot = blocksData;
		if (snapshot == null || snapshot.blocks == null) {
			return List.of();
		}
		List<RestModels.BlockEntry> list = new ArrayList<>();
		for (RestModels.BlockEntry entry : snapshot.blocks) {
			if (entry != null) {
				list.add(entry);
			}
		}
		return list;
	}

	private int blockButtonWidth() {
		int desired = font.width("[Разблокировать]") + 10;
		int maxWidth = Math.max(40, contentW - 70);
		return Math.max(40, Math.min(maxWidth, desired));
	}

	private int friendActionsWidth() {
		return buttonSize * 3 + ACTION_GAP * 2;
	}

	private int friendDuelX() {
		return contentX + contentW - friendActionsWidth();
	}

	private int friendBlockX() {
		return friendRemoveX() - ACTION_GAP - buttonSize;
	}

	private int friendRemoveX() {
		return contentX + contentW - buttonSize;
	}

	private int friendsStatsRightX() {
		return friendDuelX() - ACTION_GAP;
	}

	private int friendsStatsWidth() {
		int available = Math.max(40, friendsStatsRightX() - (contentX + 52));
		return Math.max(40, Math.min(112, Math.min(contentW / 2, available)));
	}

	private void drawHeaderCounter(GuiGraphics graphics, String text) {
		int cx = width / 2;
		int titleRight = cx + font.width("ДРУЗЬЯ") / 2;
		int maxWidth = Math.max(20, contentX + contentW - titleRight - 8);
		UiWidgets.drawRight(graphics, font, text, contentX + contentW, titleY, maxWidth,
				DuelTheme.MUTED);
	}

	private void openInvite(RestModels.FriendEntry friend) {
		if (friend == null || friend.uuid == null || friend.uuid.isBlank() || minecraft == null) {
			return;
		}
		if (!session.checkBetaAccess()) {
			return;
		}
		minecraft.setScreen(new InviteKitScreen(session, friend.uuid, friend.username, this));
	}

	@Override
	public void onClose() {
		if (minecraft == null) {
			return;
		}
		if (parent != null) {
			minecraft.setScreen(parent);
		} else {
			minecraft.setScreen(new DuelHubScreen(session));
		}
	}

	private int requestCount() {
		RestModels.FriendRequestsResponse snapshot = requestsData;
		if (snapshot == null || snapshot.requests == null) {
			return 0;
		}
		int count = 0;
		for (RestModels.FriendRequestEntry request : snapshot.requests) {
			if (request != null) {
				count++;
			}
		}
		return count;
	}

	private synchronized List<RestModels.FriendEntry> sortedFriends() {
		if (cachedFriends != null) {
			return cachedFriends;
		}
		RestModels.FriendsResponse snapshot = data;
		if (snapshot == null || snapshot.friends == null) {
			cachedFriends = List.of();
			return cachedFriends;
		}
		List<RestModels.FriendEntry> list = new ArrayList<>();
		for (RestModels.FriendEntry friend : snapshot.friends) {
			if (friend != null) {
				list.add(friend);
			}
		}
		Comparator<RestModels.FriendEntry> byName = Comparator
				.comparing((RestModels.FriendEntry f) -> f.username == null ? "" : f.username.toLowerCase(Locale.ROOT))
				.thenComparing(f -> f.uuid == null ? "" : f.uuid.toLowerCase(Locale.ROOT));
		switch (sortMode) {
			case ONLINE -> list.sort(Comparator
					.comparing((RestModels.FriendEntry f) -> Boolean.TRUE.equals(f.isOnline) ? 0 : 1)
					.thenComparing(byName));
			case MATCHES -> list.sort(Comparator
					.comparingInt((RestModels.FriendEntry f) -> -intValue(f.matchesPlayed))
					.thenComparing(byName));
			case WINS -> list.sort(Comparator
					.comparingInt((RestModels.FriendEntry f) -> -intValue(f.wins))
					.thenComparing(byName));
			case WINRATE -> list.sort(Comparator
					.comparingDouble((RestModels.FriendEntry f) -> -winrateValue(f))
					.thenComparing(byName));
		}
		cachedFriends = List.copyOf(list);
		return cachedFriends;
	}

	private synchronized List<RestModels.FriendRequestEntry> sortedRequests() {
		if (cachedRequests != null) {
			return cachedRequests;
		}
		RestModels.FriendRequestsResponse snapshot = requestsData;
		if (snapshot == null || snapshot.requests == null) {
			cachedRequests = List.of();
			return cachedRequests;
		}
		List<RestModels.FriendRequestEntry> list = new ArrayList<>();
		for (RestModels.FriendRequestEntry request : snapshot.requests) {
			if (request != null) {
				list.add(request);
			}
		}
		list.sort(Comparator
				.comparing((RestModels.FriendRequestEntry r) -> r.username == null
						? ""
						: r.username.toLowerCase(Locale.ROOT))
				.thenComparing(r -> r.uuid == null ? "" : r.uuid.toLowerCase(Locale.ROOT)));
		cachedRequests = List.copyOf(list);
		return cachedRequests;
	}

	private void clampScroll(int total, int visibleRows) {
		int max = Math.max(0, total - visibleRows);
		if (scrollOffset > max) {
			scrollOffset = max;
		}
		if (scrollOffset < 0) {
			scrollOffset = 0;
		}
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (confirmDialog.isOpen()) {
			return true;
		}
		if (scrollY == 0) {
			return false;
		}
		int total;
		int visibleRows;
		if (viewMode == ViewMode.FRIENDS) {
			total = sortedFriends().size();
			visibleRows = visibleRowsFriends;
		} else if (viewMode == ViewMode.REQUESTS) {
			total = sortedRequests().size();
			visibleRows = visibleRowsRequests;
		} else {
			total = blockEntries().size();
			visibleRows = visibleRowsBlocks;
		}
		int max = Math.max(0, total - visibleRows);
		int next = Math.max(0, Math.min(max, scrollOffset + (scrollY < 0 ? 1 : -1)));
		if (next == scrollOffset) {
			return false;
		}
		scrollOffset = next;
		return true;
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
		if (event.button() != 0) {
			return false;
		}
		if (viewMode == ViewMode.FRIENDS) {
			return handleFriendsClick(event);
		}
		if (viewMode == ViewMode.REQUESTS) {
			return handleRequestsClick(event);
		}
		return handleBlocksClick(event);
	}

	private boolean handleFriendsClick(MouseButtonEvent event) {
		List<RestModels.FriendEntry> friends = sortedFriends();
		int visualRow = rowAt(event.x(), event.y(), friendsRowsTop, visibleRowsFriends);
		if (visualRow < 0) {
			return false;
		}
		int index = scrollOffset + visualRow;
		if (index < 0 || index >= friends.size()) {
			return false;
		}
		RestModels.FriendEntry friend = friends.get(index);
		if (friend == null) {
			return false;
		}
		int rowTop = friendsRowsTop + visualRow * rowHeight;
		int buttonY = rowTop + (rowHeight - buttonSize) / 2;
		int removeX = friendRemoveX();
		int blockX = friendBlockX();
		int duelX = friendDuelX();
		if (inRect(event.x(), event.y(), removeX, buttonY, buttonSize, buttonSize)) {
			if (!pendingRemovals.contains(friend.uuid)) {
				String username = friend.username == null || friend.username.isBlank()
						? "игрока"
						: friend.username;
				confirmDialog.open("Удалить " + username + " из друзей?",
						"Удалить", "Отмена", () -> removeFriend(friend));
			}
			return true;
		}
		if (inRect(event.x(), event.y(), blockX, buttonY, buttonSize, buttonSize)) {
			if (!pendingBlocks.contains(friend.uuid)) {
				confirmDialog.open(
						"Заблокировать игрока? Он будет удалён из списка друзей и не сможет отправлять вам вызовы.",
						"Подтвердить", "Отмена", () -> blockFriend(friend));
			}
			return true;
		}
		if (inRect(event.x(), event.y(), duelX, buttonY, buttonSize, buttonSize)) {
			openInvite(friend);
			return true;
		}
		if (friend.uuid != null && !friend.uuid.isBlank() && minecraft != null) {
			minecraft.setScreen(new ProfileScreen(session, friend.uuid, this));
			return true;
		}
		return false;
	}

	private boolean handleRequestsClick(MouseButtonEvent event) {
		List<RestModels.FriendRequestEntry> requests = sortedRequests();
		int visualRow = rowAt(event.x(), event.y(), requestsRowsTop, visibleRowsRequests);
		if (visualRow < 0) {
			return false;
		}
		int index = scrollOffset + visualRow;
		if (index < 0 || index >= requests.size()) {
			return false;
		}
		RestModels.FriendRequestEntry request = requests.get(index);
		if (request == null) {
			return false;
		}
		int rowTop = requestsRowsTop + visualRow * rowHeight;
		int buttonHeight = Math.max(10, rowHeight - 2);
		int buttonY = rowTop + (rowHeight - buttonHeight) / 2;
		int[] widths = requestButtonWidths();
		int acceptWidth = widths[0];
		int declineWidth = widths[1];
		int declineX = contentX + contentW - declineWidth;
		int acceptX = declineX - ACTION_GAP - acceptWidth;
		if (inRect(event.x(), event.y(), acceptX, buttonY, acceptWidth, buttonHeight)) {
			if (!pendingRequestActions.contains(request.uuid)) {
				acceptRequest(request);
			}
			return true;
		}
		if (inRect(event.x(), event.y(), declineX, buttonY, declineWidth, buttonHeight)) {
			if (!pendingRequestActions.contains(request.uuid)) {
				declineRequest(request);
			}
			return true;
		}
		if (request.uuid != null && !request.uuid.isBlank() && minecraft != null) {
			minecraft.setScreen(new ProfileScreen(session, request.uuid, this));
			return true;
		}
		return false;
	}

	private boolean handleBlocksClick(MouseButtonEvent event) {
		List<RestModels.BlockEntry> blocks = blockEntries();
		int visualRow = rowAt(event.x(), event.y(), blocksRowsTop, visibleRowsBlocks);
		if (visualRow < 0) {
			return false;
		}
		int index = scrollOffset + visualRow;
		if (index < 0 || index >= blocks.size()) {
			return false;
		}
		RestModels.BlockEntry block = blocks.get(index);
		if (block == null) {
			return false;
		}
		int rowTop = blocksRowsTop + visualRow * rowHeight;
		int buttonHeight = Math.max(10, rowHeight - 2);
		int buttonY = rowTop + (rowHeight - buttonHeight) / 2;
		int unblockWidth = blockButtonWidth();
		int unblockX = contentX + contentW - unblockWidth;
		if (inRect(event.x(), event.y(), unblockX, buttonY, unblockWidth, buttonHeight)) {
			if (block.uuid != null && !pendingUnblocks.contains(block.uuid)) {
				unblockPlayer(block);
			}
			return true;
		}
		if (block.uuid != null && !block.uuid.isBlank() && minecraft != null) {
			minecraft.setScreen(new ProfileScreen(session, block.uuid, this));
			return true;
		}
		return false;
	}

	private int rowAt(double mouseX, double mouseY, int rowsTop, int visibleRows) {
		if (mouseX < contentX || mouseX >= contentX + contentW || mouseY < rowsTop) {
			return -1;
		}
		int row = (int) Math.floor((mouseY - rowsTop) / (double) rowHeight);
		if (row < 0 || row >= visibleRows) {
			return -1;
		}
		return row;
	}

	private int[] requestButtonWidths() {
		int acceptWidth = Math.max(48, Math.min(92, font.width("[✔ Принять]") + 10));
		int declineWidth = Math.max(54, Math.min(98, font.width("[✕ Отклонить]") + 10));
		int maxTotal = Math.max(60, contentW - 70);
		int overflow = acceptWidth + ACTION_GAP + declineWidth - maxTotal;
		if (overflow > 0) {
			declineWidth = Math.max(36, declineWidth - overflow);
			overflow = acceptWidth + ACTION_GAP + declineWidth - maxTotal;
			if (overflow > 0) {
				acceptWidth = Math.max(34, acceptWidth - overflow);
			}
		}
		return new int[] {acceptWidth, declineWidth};
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);
		updateTabs();
		int cx = width / 2;
		graphics.drawCenteredString(font, "ДРУЗЬЯ", cx, titleY, DuelTheme.TITLE);

		if (viewMode == ViewMode.FRIENDS) {
			renderFriendsView(graphics, mouseX, mouseY);
		} else if (viewMode == ViewMode.REQUESTS) {
			renderRequestsView(graphics, mouseX, mouseY);
		} else {
			renderBlocksView(graphics, mouseX, mouseY);
		}

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		confirmDialog.render(graphics, font, this, mouseX, mouseY);
	}

	private void renderFriendsView(GuiGraphics graphics, int mouseX, int mouseY) {
		int cx = width / 2;
		List<RestModels.FriendEntry> friends = sortedFriends();
		clampScroll(friends.size(), visibleRowsFriends);
		if (data != null) {
			drawHeaderCounter(graphics, "Всего: " + friends.size());
		}

		graphics.drawString(font, "Игрок", contentX + 2, friendsHeaderY, DuelTheme.MUTED, false);
		int duelX = friendDuelX();
		int blockX = friendBlockX();
		int removeX = friendRemoveX();
		int statsRight = friendsStatsRightX();
		int statsMaxW = friendsStatsWidth();
		int statsX = statsRight - statsMaxW;
		UiWidgets.drawRight(graphics, font, "Статистика", statsRight, friendsHeaderY, statsMaxW,
				DuelTheme.MUTED);
		UiWidgets.drawRight(graphics, font, "Действия", contentX + contentW, friendsHeaderY,
				contentW / 2, DuelTheme.MUTED);
		UiWidgets.drawSeparator(graphics, contentX, friendsSeparatorY, contentW);

		int hoverVisualRow = rowAt(mouseX, mouseY, friendsRowsTop, visibleRowsFriends);
		if (!friends.isEmpty()) {
			int end = Math.min(friends.size(), scrollOffset + visibleRowsFriends);
			for (int index = scrollOffset; index < end; index++) {
				RestModels.FriendEntry friend = friends.get(index);
				if (friend == null) {
					continue;
				}
				int visualRow = index - scrollOffset;
				int rowTop = friendsRowsTop + visualRow * rowHeight;
				int textY = rowTop + (rowHeight - 8) / 2;
				UiWidgets.drawRowBackground(graphics, contentX, rowTop, contentW, rowHeight, visualRow,
						visualRow == hoverVisualRow);

				boolean online = Boolean.TRUE.equals(friend.isOnline);
				int dotColor = online ? DuelTheme.GREEN : DuelTheme.MUTED;
				int dotY = rowTop + (rowHeight - 5) / 2;
				graphics.fill(contentX + 3, dotY, contentX + 8, dotY + 5, dotColor);

				int nameX = contentX + 11;
				int nameMaxW = Math.max(8, statsX - 4 - nameX);
				String username = friend.username == null || friend.username.isBlank()
						? "—"
						: friend.username;
				UiWidgets.drawLeft(graphics, font, username, nameX, textY, nameMaxW,
						online ? DuelTheme.TEXT : DuelTheme.SILVER);

				String winsLosses = DuelTheme.formatWinsLosses(friend.wins, friend.losses);
				String wr = friend.winrate != null
						? DuelTheme.formatWinrate(friend.winrate)
						: DuelTheme.formatWinrate(friend.wins, friend.matchesPlayed);
				String statsText = winsLosses + " · " + wr + " WR";
				UiWidgets.drawRight(graphics, font, statsText, statsRight, textY, statsMaxW,
						DuelTheme.TEXT);

				int buttonY = rowTop + (rowHeight - buttonSize) / 2;
				boolean duelHovered = inRect(mouseX, mouseY, duelX, buttonY, buttonSize, buttonSize);
				boolean blockHovered = inRect(mouseX, mouseY, blockX, buttonY, buttonSize, buttonSize);
				boolean removeHovered = inRect(mouseX, mouseY, removeX, buttonY, buttonSize, buttonSize);
				boolean pending = friend.uuid != null && pendingRemovals.contains(friend.uuid);
				boolean blockPending = friend.uuid != null && pendingBlocks.contains(friend.uuid);
				drawIconButton(graphics, duelX, buttonY, buttonSize, buttonSize, "⚔", DuelTheme.GOLD,
						duelHovered, false, false, mouseX, mouseY, "Вызов на дуэль");
				drawIconButton(graphics, blockX, buttonY, buttonSize, buttonSize, "⊘",
						DuelTheme.MUTED, blockHovered, blockPending, false, mouseX, mouseY,
						"Заблокировать игрока (в игнор)");
				drawIconButton(graphics, removeX, buttonY, buttonSize, buttonSize, "✕",
						DuelTheme.DANGER, removeHovered, pending, true, mouseX, mouseY,
						"Удалить из друзей");
			}

			if (friends.size() > visibleRowsFriends) {
				String range = (scrollOffset + 1) + "–" + end + " из " + friends.size();
				UiWidgets.drawCentered(graphics, font, range, cx, footerY, contentW, DuelTheme.MUTED);
			}
		} else if (loading || (data == null && error == null && authWait)) {
			UiWidgets.drawCentered(graphics, font, "Загрузка...", cx, friendsRowsTop + 28, contentW,
					DuelTheme.YELLOW);
		} else if (error != null) {
			UiWidgets.drawCentered(graphics, font, error, cx, friendsRowsTop + 28, contentW, DuelTheme.RED);
		} else if (data != null) {
			UiWidgets.drawCentered(graphics, font,
					"У вас пока нет друзей. Найдите игроков через поиск 🔍",
					cx, friendsRowsTop + 28, contentW, DuelTheme.MUTED);
		}
	}

	private void renderRequestsView(GuiGraphics graphics, int mouseX, int mouseY) {
		int cx = width / 2;
		List<RestModels.FriendRequestEntry> requests = sortedRequests();
		clampScroll(requests.size(), visibleRowsRequests);
		if (requestsData != null) {
			drawHeaderCounter(graphics, "Заявок: " + requests.size());
		}

		graphics.drawString(font, "Игрок", contentX + 2, requestsHeaderY, DuelTheme.MUTED, false);
		UiWidgets.drawRight(graphics, font, "Действия", contentX + contentW, requestsHeaderY,
				contentW / 2, DuelTheme.MUTED);
		UiWidgets.drawSeparator(graphics, contentX, requestsSeparatorY, contentW);

		int hoverVisualRow = rowAt(mouseX, mouseY, requestsRowsTop, visibleRowsRequests);
		if (!requests.isEmpty()) {
			int end = Math.min(requests.size(), scrollOffset + visibleRowsRequests);
			int[] widths = requestButtonWidths();
			int acceptWidth = widths[0];
			int declineWidth = widths[1];
			int buttonHeight = Math.max(10, rowHeight - 2);
			for (int index = scrollOffset; index < end; index++) {
				RestModels.FriendRequestEntry request = requests.get(index);
				if (request == null) {
					continue;
				}
				int visualRow = index - scrollOffset;
				int rowTop = requestsRowsTop + visualRow * rowHeight;
				int textY = rowTop + (rowHeight - 8) / 2;
				UiWidgets.drawRowBackground(graphics, contentX, rowTop, contentW, rowHeight, visualRow,
						visualRow == hoverVisualRow);

				boolean online = Boolean.TRUE.equals(request.isOnline);
				int dotColor = online ? DuelTheme.GREEN : DuelTheme.MUTED;
				int dotY = rowTop + (rowHeight - 5) / 2;
				graphics.fill(contentX + 3, dotY, contentX + 8, dotY + 5, dotColor);

				int declineX = contentX + contentW - declineWidth;
				int acceptX = declineX - ACTION_GAP - acceptWidth;
				int nameX = contentX + 11;
				int nameMaxW = Math.max(8, acceptX - 6 - nameX);
				String username = request.username == null || request.username.isBlank()
						? "—"
						: request.username;
				UiWidgets.drawLeft(graphics, font, username, nameX, textY, nameMaxW,
						online ? DuelTheme.TEXT : DuelTheme.SILVER);

				int buttonY = rowTop + (rowHeight - buttonHeight) / 2;
				boolean pending = request.uuid != null && pendingRequestActions.contains(request.uuid);
				boolean acceptHovered = inRect(mouseX, mouseY, acceptX, buttonY, acceptWidth, buttonHeight);
				boolean declineHovered = inRect(mouseX, mouseY, declineX, buttonY, declineWidth, buttonHeight);
				drawRowButton(graphics, acceptX, buttonY, acceptWidth, buttonHeight, "[✔ Принять]",
						DuelTheme.GREEN, acceptHovered, pending, false, mouseX, mouseY,
						"Принять заявку");
				drawRowButton(graphics, declineX, buttonY, declineWidth, buttonHeight,
						"[✕ Отклонить]", DuelTheme.DANGER, declineHovered, pending, true,
						mouseX, mouseY, "Отклонить заявку");
			}

			if (requests.size() > visibleRowsRequests) {
				String range = (scrollOffset + 1) + "–" + end + " из " + requests.size();
				UiWidgets.drawCentered(graphics, font, range, cx, footerY, contentW, DuelTheme.MUTED);
			}
		} else if (requestsLoading || (requestsData == null && requestsError == null && authWait)) {
			UiWidgets.drawCentered(graphics, font, "Загрузка...", cx, requestsRowsTop + 28, contentW,
					DuelTheme.YELLOW);
		} else if (requestsError != null) {
			UiWidgets.drawCentered(graphics, font, requestsError, cx, requestsRowsTop + 28, contentW,
					DuelTheme.RED);
		} else if (requestsData != null) {
			UiWidgets.drawCentered(graphics, font, "Входящих заявок нет", cx, requestsRowsTop + 28,
					contentW, DuelTheme.MUTED);
		}
	}

	private void renderBlocksView(GuiGraphics graphics, int mouseX, int mouseY) {
		int cx = width / 2;
		List<RestModels.BlockEntry> blocks = blockEntries();
		clampScroll(blocks.size(), visibleRowsBlocks);
		if (blocksData != null) {
			drawHeaderCounter(graphics, "Всего: " + blocks.size());
		}

		graphics.drawString(font, "Игрок", contentX + 2, blocksHeaderY, DuelTheme.MUTED, false);
		UiWidgets.drawRight(graphics, font, "Действия", contentX + contentW, blocksHeaderY,
				contentW / 2, DuelTheme.MUTED);
		UiWidgets.drawSeparator(graphics, contentX, blocksSeparatorY, contentW);

		int hoverVisualRow = rowAt(mouseX, mouseY, blocksRowsTop, visibleRowsBlocks);
		if (!blocks.isEmpty()) {
			int end = Math.min(blocks.size(), scrollOffset + visibleRowsBlocks);
			int unblockWidth = blockButtonWidth();
			int buttonHeight = Math.max(10, rowHeight - 2);
			for (int index = scrollOffset; index < end; index++) {
				RestModels.BlockEntry block = blocks.get(index);
				if (block == null) {
					continue;
				}
				int visualRow = index - scrollOffset;
				int rowTop = blocksRowsTop + visualRow * rowHeight;
				int textY = rowTop + (rowHeight - 8) / 2;
				UiWidgets.drawRowBackground(graphics, contentX, rowTop, contentW, rowHeight, visualRow,
						visualRow == hoverVisualRow);

				int unblockX = contentX + contentW - unblockWidth;
				String username = block.username == null || block.username.isBlank()
						? "—"
						: block.username;
				UiWidgets.drawLeft(graphics, font, username, contentX + 4, textY,
						Math.max(8, unblockX - 6 - (contentX + 4)), DuelTheme.SILVER);

				int buttonY = rowTop + (rowHeight - buttonHeight) / 2;
				boolean pending = block.uuid != null && pendingUnblocks.contains(block.uuid);
				boolean unblockHovered = inRect(mouseX, mouseY, unblockX, buttonY, unblockWidth, buttonHeight);
				drawRowButton(graphics, unblockX, buttonY, unblockWidth, buttonHeight,
						"[Разблокировать]", DuelTheme.GOLD, unblockHovered, pending, false,
						mouseX, mouseY, "Разблокировать игрока");
			}

			if (blocks.size() > visibleRowsBlocks) {
				String range = (scrollOffset + 1) + "–" + end + " из " + blocks.size();
				UiWidgets.drawCentered(graphics, font, range, cx, footerY, contentW, DuelTheme.MUTED);
			}
		} else if (blocksLoading || (blocksData == null && blocksError == null && authWait)) {
			UiWidgets.drawCentered(graphics, font, "Загрузка...", cx, blocksRowsTop + 28, contentW,
					DuelTheme.YELLOW);
		} else if (blocksError != null) {
			UiWidgets.drawCentered(graphics, font, blocksError, cx, blocksRowsTop + 28, contentW,
					DuelTheme.RED);
		} else if (blocksData != null) {
			UiWidgets.drawCentered(graphics, font, "В чёрном списке никого нет", cx, blocksRowsTop + 28,
					contentW, DuelTheme.MUTED);
		}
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
		graphics.drawCenteredString(font, symbol, x + width / 2, y + Math.max(0, (height - 8) / 2),
				color);
		if (hovered) {
			graphics.setComponentTooltipForNextFrame(font, List.of(Component.literal(tooltip)),
					mouseX, mouseY);
		}
	}

	private void drawRowButton(GuiGraphics graphics, int x, int y, int width, int height,
			String label, int labelColor, boolean hovered, boolean disabled, boolean danger,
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
			color = labelColor;
		}
		String fitted = UiWidgets.fit(font, label, Math.max(0, width - 4));
		int textX = x + Math.max(1, (width - font.width(fitted)) / 2);
		int textY = y + Math.max(0, (height - 8) / 2);
		graphics.drawString(font, fitted, textX, textY, color, false);
		if (hovered) {
			graphics.setComponentTooltipForNextFrame(font, List.of(Component.literal(tooltip)), mouseX, mouseY);
		}
	}

	private static int intValue(Integer value) {
		return value == null ? 0 : value;
	}

	private static double winrateValue(RestModels.FriendEntry friend) {
		if (friend == null) {
			return 0.0;
		}
		if (friend.winrate != null) {
			return friend.winrate;
		}
		int matches = intValue(friend.matchesPlayed);
		return matches <= 0 ? 0.0 : intValue(friend.wins) / (double) matches;
	}

	private static boolean inRect(double mx, double my, int x, int y, int w, int h) {
		return mx >= x && mx < x + w && my >= y && my < y + h;
	}

	private static String describeError(Throwable cause, String fallback) {
		String message = cause == null ? null : cause.getMessage();
		return message == null || message.isBlank() ? fallback : message;
	}
}
