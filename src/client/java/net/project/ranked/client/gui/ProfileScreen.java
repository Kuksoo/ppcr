package net.project.ranked.client.gui;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.network.ApiClient;
import net.project.ranked.client.state.DuelSession;
import net.project.ranked.client.util.TimeUtil;
import static net.project.ranked.client.gui.UiWidgets.valueOrDash;

/**
 * Player profile: own profile via {@code GET /api/v1/profile/@me} or another
 * player's public profile via {@code GET /api/v1/profile/{uuid}}.
 */
public final class ProfileScreen extends Screen {
	private enum Tab {
		PROFILE,
		HISTORY
	}

	private final DuelSession session;
	private final String targetUuid;
	private final Screen parent;
	private final MatchHistoryPanel historyPanel;

	private Tab activeTab = Tab.PROFILE;
	private volatile RestModels.ProfileResponse targetProfile;
	private volatile String error;
	private volatile boolean loading;
	private volatile boolean authWait;
	private int requestSeq;
	private volatile String targetFriendStatus;
	private volatile boolean friendshipLoading;
	private volatile boolean friendActionPending;
	private volatile String friendError;
	private volatile Boolean targetBlocked;
	private volatile boolean blocksLoading;
	private volatile boolean blockActionPending;
	private volatile String blockError;

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int contentX;
	private int contentW;
	private int titleY;
	private int usernameY;
	private int miniY;
	private int miniH;
	private int kitY;
	private int kitHeight;
	private int kitGap;
	private int actionY;
	private int actionHeight;
	private int buttonY;
	private int buttonHeight;
	private int tabsY;
	private int historyY;
	private int historyH;

	private Button refreshButton;
	private Button friendButton;
	private Button duelButton;
	private Button blockButton;
	private Button profileTabButton;
	private Button historyTabButton;
	private final UiWidgets.ConfirmDialog confirmDialog = new UiWidgets.ConfirmDialog();

	public ProfileScreen(DuelSession session) {
		this(session, null, null);
	}

	public ProfileScreen(DuelSession session, String targetUuid, Screen parent) {
		super(Component.literal("Профиль"));
		this.session = session;
		this.targetUuid = targetUuid == null || targetUuid.isBlank() ? null : targetUuid.trim();
		this.parent = parent;
		this.historyPanel = new MatchHistoryPanel(session, this);
	}

	private boolean isOtherProfile() {
		return targetUuid != null;
	}

	@Override
	protected void init() {
		session.ensureAuthenticatedAsync();
		if (isOtherProfile()) {
			if (targetProfile == null) {
				loadTarget();
			} else if (targetBlocked == null && !blocksLoading) {
				loadBlockState();
			}
		} else {
			if (session.isAuthenticated()) {
				session.refreshProfileAsync();
			}
			if (activeTab == Tab.HISTORY) {
				historyPanel.ensureLoaded();
			}
		}

		int availableH = Math.max(100, height - 4);
		boolean tight = availableH < 222;
		int titleOff = tight ? 7 : 10;
		actionHeight = tight ? 16 : 18;
		int userOff;
		int actionOff = 0;
		int tabOff = 0;
		int miniOff;
		if (isOtherProfile()) {
			userOff = tight ? 18 : 22;
			actionOff = userOff + (tight ? 10 : 12);
			miniOff = actionOff + actionHeight + (tight ? 3 : 4);
		} else {
			tabOff = titleOff + (tight ? 11 : 13);
			userOff = tabOff + 18 + (tight ? 3 : 4);
			miniOff = userOff + (tight ? 10 : 12);
		}
		int miniH = tight ? (availableH < 170 ? 22 : 26) : 34;
		int kitGap = tight ? 4 : 6;
		int kitOff = miniOff + miniH + (tight ? 4 : 6);
		int buttonHeight = tight ? 18 : 20;
		int bottomPad = tight ? 4 : 6;
		int desiredKitH = 36;
		int footerH = buttonHeight + bottomPad + 4;
		int naturalH = kitOff + desiredKitH * 3 + kitGap * 2 + footerH;
		int desiredH = Math.min(availableH, Math.max(224, naturalH));

		int cardW = Math.max(140, Math.min(420, width - 8));
		int cardH = Math.min(availableH, desiredH);
		int cardX = (width - cardW) / 2;
		int cardY = (height - cardH) / 2;
		int contentX = cardX + 10;
		int contentW = Math.max(60, cardW - 20);

		this.cardW = cardW;
		this.cardH = cardH;
		this.cardX = cardX;
		this.cardY = cardY;
		this.contentX = contentX;
		this.contentW = contentW;
		this.miniH = miniH;
		this.kitGap = kitGap;
		this.actionHeight = actionHeight;
		this.buttonHeight = buttonHeight;

		titleY = cardY + titleOff;
		usernameY = cardY + userOff;
		miniY = cardY + miniOff;
		kitY = cardY + kitOff;
		buttonY = cardY + cardH - bottomPad - buttonHeight;
		if (isOtherProfile()) {
			actionY = cardY + actionOff;
		} else {
			tabsY = cardY + tabOff;
			historyY = tabsY + 18 + 4;
			historyH = Math.max(20, buttonY - 4 - historyY);
			historyPanel.setBounds(contentX, historyY, contentW, historyH);
		}

		int kitAvail = buttonY - 4 - kitY;
		kitHeight = (kitAvail - kitGap * 2) / 3;
		if (kitHeight > 54) {
			kitHeight = 54;
		}
		if (kitHeight < 26) {
			kitHeight = 26;
		}

		if (!isOtherProfile()) {
			int tabGap = 4;
			int tabWidth = Math.max(30, (contentW - tabGap) / 2);
			profileTabButton = addRenderableWidget(new UiWidgets.ToggleButton(
					contentX, tabsY, tabWidth, 18,
					Component.literal("Профиль"),
					() -> activeTab == Tab.PROFILE,
					button -> selectTab(Tab.PROFILE)));
			historyTabButton = addRenderableWidget(new UiWidgets.ToggleButton(
					contentX + tabWidth + tabGap, tabsY, Math.max(30, contentW - tabWidth - tabGap), 18,
					Component.literal("История матчей"),
					() -> activeTab == Tab.HISTORY,
					button -> selectTab(Tab.HISTORY)));
		}

		if (isOtherProfile()) {
			int gap = 4;
			int blockWidth = Math.max(64, Math.min(132, contentW / 2));
			int refreshWidth = Math.max(30, contentW - gap - blockWidth);
			refreshButton = addRenderableWidget(UiWidgets.button(contentX, buttonY, refreshWidth, buttonHeight,
					Component.literal("Обновить"), UiWidgets.ButtonStyle.SECONDARY,
					button -> onRefresh()));
			blockButton = addRenderableWidget(UiWidgets.button(contentX + refreshWidth + gap, buttonY,
					blockWidth, buttonHeight, Component.literal(blockButtonLabel()),
					UiWidgets.ButtonStyle.DANGER, button -> onToggleBlock()));
			int friendWidth = Math.max(20, (contentW - gap) / 2);
			int duelWidth = Math.max(20, contentW - gap - friendWidth);
			friendButton = addRenderableWidget(UiWidgets.button(contentX, actionY, friendWidth, actionHeight,
					Component.literal(friendButtonLabel()), UiWidgets.ButtonStyle.SECONDARY,
					button -> onToggleFriend()));
			duelButton = addRenderableWidget(UiWidgets.button(contentX + friendWidth + gap, actionY,
					duelWidth, actionHeight, Component.literal("Вызвать на дуэль ⚔"),
					UiWidgets.ButtonStyle.PRIMARY, button -> openInvite()));
		} else {
			refreshButton = addRenderableWidget(UiWidgets.button(contentX, buttonY, contentW, buttonHeight,
					Component.literal("Обновить"), UiWidgets.ButtonStyle.SECONDARY,
					button -> onRefresh()));
		}
		addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::goBack));
	}

	private void selectTab(Tab tab) {
		if (tab == activeTab) {
			return;
		}
		activeTab = tab;
		if (tab == Tab.HISTORY) {
			historyPanel.ensureLoaded();
		}
	}

	private void onRefresh() {
		if (!isOtherProfile() && activeTab == Tab.HISTORY) {
			if (session.isAuthFailed()) {
				session.retryAuth();
			} else if (session.isAuthenticated()) {
				historyPanel.refresh();
			} else {
				session.ensureAuthenticatedAsync();
			}
			return;
		}
		if (isOtherProfile()) {
			if (session.isAuthFailed()) {
				session.retryAuth();
			} else if (session.isAuthenticated()) {
				loadTarget();
			} else {
				session.ensureAuthenticatedAsync();
			}
			return;
		}
		if (session.isAuthFailed()) {
			session.retryAuth();
		} else if (session.isAuthenticated()) {
			session.refreshProfileAsync();
		} else {
			session.ensureAuthenticatedAsync();
		}
	}

	private void loadTarget() {
		synchronized (this) {
			String token = session.getJwt();
			if (token == null || token.isBlank()) {
				loading = false;
				requestSeq++;
				error = session.isAuthInProgress() ? "Авторизация..." : "Требуется авторизация";
				authWait = true;
				session.ensureAuthenticatedAsync();
				return;
			}
			authWait = false;
			loading = true;
			error = null;
			int seq = ++requestSeq;
			session.fetchPlayerProfileAsync(targetUuid).whenComplete((response, throwable) -> {
				synchronized (this) {
					if (seq != requestSeq) {
						return;
					}
					loading = false;
					if (throwable != null) {
						Throwable cause = ApiClient.unwrap(throwable);
						if (cause instanceof ApiClient.ApiException apiError
								&& "PLAYER_NOT_FOUND".equals(apiError.code())) {
							error = "Игрок не найден";
						} else {
							error = cause.getMessage() == null || cause.getMessage().isBlank()
									? "Ошибка загрузки профиля"
									: cause.getMessage();
						}
						session.showSystemToast(error, SystemToastOverlay.Kind.ERROR);
					} else {
						targetProfile = response;
						error = null;
						String status = response == null ? null : response.friendStatus;
						if (status != null && !status.isBlank()) {
							targetFriendStatus = normalizeFriendStatus(status);
							friendError = null;
						} else {
							loadFriendshipState();
						}
						loadBlockState();
					}
				}
			});
		}
	}

	private static String normalizeFriendStatus(String status) {
		if (status == null || status.isBlank()) {
			return "NONE";
		}
		return status.trim().toUpperCase(Locale.ROOT);
	}

	private String friendButtonLabel() {
		String status = targetFriendStatus == null ? "NONE" : targetFriendStatus;
		return switch (status) {
			case "ACCEPTED" -> "В друзьях";
			case "OUTGOING" -> "Заявка отправлена";
			case "INCOMING" -> "Принять заявку";
			default -> "Добавить в друзья";
		};
	}

	private void loadFriendshipState() {
		synchronized (this) {
			if (friendshipLoading) {
				return;
			}
			friendshipLoading = true;
		}
		session.getFriends().whenComplete((response, throwable) -> {
			boolean isFriend = false;
			if (throwable == null && response != null && response.friends != null) {
				for (RestModels.FriendEntry friend : response.friends) {
					if (friend != null && friend.uuid != null && targetUuid != null
							&& friend.uuid.equalsIgnoreCase(targetUuid)) {
						isFriend = true;
						break;
					}
				}
			}
			if (isFriend) {
				synchronized (this) {
					friendshipLoading = false;
					targetFriendStatus = "ACCEPTED";
					friendError = null;
				}
				return;
			}
			session.getFriendRequests().whenComplete((requestsResponse, requestsThrowable) -> {
				synchronized (this) {
					friendshipLoading = false;
					if (throwable != null && requestsThrowable != null) {
						Throwable cause = ApiClient.unwrap(throwable);
						if (targetFriendStatus == null) {
							friendError = cause.getMessage() == null || cause.getMessage().isBlank()
									? "Ошибка загрузки друзей"
									: cause.getMessage();
							session.showSystemToast(friendError, SystemToastOverlay.Kind.ERROR);
						}
						return;
					}
					boolean incoming = false;
					if (requestsResponse != null && requestsResponse.requests != null) {
						for (RestModels.FriendRequestEntry request : requestsResponse.requests) {
							if (request != null && request.uuid != null && targetUuid != null
									&& request.uuid.equalsIgnoreCase(targetUuid)) {
								incoming = true;
								break;
							}
						}
					}
					targetFriendStatus = incoming ? "INCOMING" : "NONE";
					friendError = null;
				}
			});
		});
	}

	private void onToggleFriend() {
		if (!isOtherProfile() || targetUuid == null) {
			return;
		}
		String status = targetFriendStatus;
		if (status == null) {
			return;
		}
		if ("ACCEPTED".equals(status)) {
			synchronized (this) {
				if (friendActionPending || friendshipLoading || isSelfTarget()) {
					return;
				}
			}
			confirmDialog.open("Удалить " + targetUsername() + " из друзей?",
					"Удалить", "Отмена", this::removeFriendConfirmed);
			return;
		}
		String nextStatus;
		String fallback;
		CompletableFuture<RestModels.OkResponse> request;
		switch (status) {
			case "INCOMING" -> {
				nextStatus = "ACCEPTED";
				fallback = "Не удалось принять заявку";
				request = session.acceptFriendRequest(targetUuid);
			}
			case "NONE" -> {
				nextStatus = "OUTGOING";
				fallback = "Не удалось отправить заявку";
				request = session.addFriend(targetUuid);
			}
			default -> {
				return;
			}
		}
		synchronized (this) {
			if (friendActionPending || friendshipLoading || isSelfTarget()) {
				return;
			}
			friendActionPending = true;
			friendError = null;
		}
		final String targetStatus = nextStatus;
		request.whenComplete((response, throwable) -> {
			synchronized (this) {
				friendActionPending = false;
				if (throwable != null) {
					Throwable cause = ApiClient.unwrap(throwable);
					friendError = cause.getMessage() == null || cause.getMessage().isBlank()
							? fallback
							: cause.getMessage();
					session.showSystemToast(friendError, SystemToastOverlay.Kind.ERROR);
				} else {
					targetFriendStatus = targetStatus;
					friendError = null;
				}
			}
		});
	}

	private void removeFriendConfirmed() {
		if (!isOtherProfile() || targetUuid == null) {
			return;
		}
		synchronized (this) {
			if (friendActionPending || friendshipLoading || isSelfTarget()) {
				return;
			}
			friendActionPending = true;
			friendError = null;
		}
		session.removeFriend(targetUuid).whenComplete((response, throwable) -> {
			synchronized (this) {
				friendActionPending = false;
				if (throwable != null) {
					Throwable cause = ApiClient.unwrap(throwable);
					friendError = cause.getMessage() == null || cause.getMessage().isBlank()
							? "Не удалось удалить друга"
							: cause.getMessage();
					session.showSystemToast(friendError, SystemToastOverlay.Kind.ERROR);
				} else {
					targetFriendStatus = "NONE";
					friendError = null;
				}
			}
		});
	}

	private String blockButtonLabel() {
		return Boolean.TRUE.equals(targetBlocked) ? "Разблокировать" : "В игнор";
	}

	private void loadBlockState() {
		if (!isOtherProfile() || targetUuid == null) {
			return;
		}
		if (session.getJwt() == null || session.getJwt().isBlank()) {
			return;
		}
		synchronized (this) {
			if (blocksLoading) {
				return;
			}
			blocksLoading = true;
		}
		session.getBlocks().whenComplete((response, throwable) -> {
			synchronized (this) {
				blocksLoading = false;
				if (throwable != null) {
					if (targetBlocked == null) {
						targetBlocked = Boolean.FALSE;
					}
					return;
				}
				boolean blocked = false;
				if (response != null && response.blocks != null) {
					for (RestModels.BlockEntry entry : response.blocks) {
						if (entry != null && entry.uuid != null && targetUuid != null
								&& entry.uuid.equalsIgnoreCase(targetUuid)) {
							blocked = true;
							break;
						}
					}
				}
				targetBlocked = blocked;
				blockError = null;
			}
		});
	}

	private void onToggleBlock() {
		if (!isOtherProfile() || targetUuid == null) {
			return;
		}
		synchronized (this) {
			if (blockActionPending || blocksLoading || isSelfTarget()) {
				return;
			}
			blockActionPending = true;
			blockError = null;
		}
		boolean currentlyBlocked = Boolean.TRUE.equals(targetBlocked);
		CompletableFuture<RestModels.OkResponse> request = currentlyBlocked
				? session.unblockPlayer(targetUuid)
				: session.blockPlayer(targetUuid);
		String fallback = currentlyBlocked
				? "Не удалось разблокировать игрока"
				: "Не удалось заблокировать игрока";
		request.whenComplete((response, throwable) -> {
			synchronized (this) {
				blockActionPending = false;
				if (throwable != null) {
					Throwable cause = ApiClient.unwrap(throwable);
					blockError = cause.getMessage() == null || cause.getMessage().isBlank()
							? fallback
							: cause.getMessage();
					session.showSystemToast(blockError, SystemToastOverlay.Kind.ERROR);
					return;
				}
				targetBlocked = !currentlyBlocked;
				blockError = null;
				if (!currentlyBlocked) {
					targetFriendStatus = "NONE";
				}
			}
			session.showTransientNotice(currentlyBlocked ? "Игрок разблокирован" : "Игрок добавлен в игнор", false);
		});
	}

	private String targetUsername() {
		if (targetProfile != null && targetProfile.player != null
				&& targetProfile.player.username != null
				&& !targetProfile.player.username.isBlank()) {
			return targetProfile.player.username;
		}
		return targetUuid == null || targetUuid.isBlank() ? "игрока" : targetUuid;
	}

	private boolean isSelfTarget() {
		String selfUuid = session.getSelfUuid();
		return targetUuid != null && selfUuid != null && targetUuid.equalsIgnoreCase(selfUuid);
	}

	private void openInvite() {
		if (!isOtherProfile() || targetUuid == null || isSelfTarget() || minecraft == null) {
			return;
		}
		if (!session.checkBetaAccess()) {
			return;
		}
		String username = targetProfile != null && targetProfile.player != null
				? targetProfile.player.username
				: null;
		minecraft.setScreen(new InviteKitScreen(session, targetUuid, username, this));
	}

	private boolean isProfileLoading() {
		return isOtherProfile() ? loading : session.isProfileLoading();
	}

	private RestModels.ProfileResponse currentProfile() {
		return isOtherProfile() ? targetProfile : session.getProfile();
	}

	@Override
	public void tick() {
		super.tick();
		if (authWait && !loading && session.isAuthenticated()) {
			authWait = false;
			if (isOtherProfile()) {
				loadTarget();
			} else {
				session.refreshProfileAsync();
			}
		}
		if (!isOtherProfile()) {
			historyPanel.tick(activeTab == Tab.HISTORY);
		} else if (targetProfile != null && targetBlocked == null && !blocksLoading
				&& session.isAuthenticated()) {
			loadBlockState();
		}
		if (refreshButton != null) {
			if (!isOtherProfile() && activeTab == Tab.HISTORY) {
				refreshButton.active = !session.isAuthInProgress();
			} else {
				refreshButton.active = !isProfileLoading() && !session.isAuthInProgress();
			}
		}
		if (blockButton != null) {
			blockButton.setMessage(Component.literal(blockButtonLabel()));
			blockButton.active = targetProfile != null && !session.isAuthInProgress()
					&& !blocksLoading && !blockActionPending && !isSelfTarget();
		}
		if (friendButton != null) {
			friendButton.setMessage(Component.literal(friendButtonLabel()));
			boolean outgoingPending = "OUTGOING".equals(targetFriendStatus);
			friendButton.active = targetProfile != null && !session.isAuthInProgress()
					&& !friendshipLoading && !friendActionPending
					&& targetFriendStatus != null && !outgoingPending && !isSelfTarget();
		}
		if (duelButton != null) {
			duelButton.active = targetProfile != null && !session.isAuthInProgress() && !isSelfTarget();
		}
	}

	private void goBack() {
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
	public void onClose() {
		goBack();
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
		if (!isOtherProfile() && activeTab == Tab.HISTORY) {
			return historyPanel.mouseClicked(event);
		}
		return false;
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);

		int cx = width / 2;
		int messageY = cardY + Math.max(42, cardH / 2 - 8);
		graphics.drawCenteredString(font, isOtherProfile() ? "ПРОФИЛЬ ИГРОКА" : "ПРОФИЛЬ",
				cx, titleY, DuelTheme.TITLE);

		if (!isOtherProfile() && activeTab == Tab.HISTORY) {
			historyPanel.setBounds(contentX, historyY, contentW, historyH);
			historyPanel.render(graphics, font, mouseX, mouseY);
			super.render(graphics, mouseX, mouseY, delta);
			DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
			FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
			SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
			confirmDialog.render(graphics, font, this, mouseX, mouseY);
			return;
		}

		if (isOtherProfile()) {
			if (error != null && targetProfile == null) {
				UiWidgets.drawCentered(graphics, font, error, cx, messageY, contentW, DuelTheme.RED);
				super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
				return;
			}
			if (targetProfile == null) {
				UiWidgets.drawCentered(graphics, font, loading ? "Загрузка профиля..." : "Профиль недоступен",
						cx, messageY, contentW, loading ? DuelTheme.YELLOW : DuelTheme.RED);
				super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
				return;
			}
		} else {
			if (session.isAuthFailed()) {
				String authError = session.getAuthError();
				UiWidgets.drawCentered(graphics, font,
						authError == null || authError.isBlank() ? "Ошибка авторизации" : authError,
						cx, messageY, contentW, DuelTheme.RED);
				super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
				return;
			}
			if (!session.isAuthenticated()) {
				UiWidgets.drawCentered(graphics, font,
						session.isAuthInProgress() ? "Авторизация..." : "Требуется авторизация",
						cx, messageY, contentW, DuelTheme.YELLOW);
				super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
				return;
			}
			if (session.getProfile() == null) {
				UiWidgets.drawCentered(graphics, font,
						session.isProfileLoading() ? "Загрузка профиля..." : "Профиль недоступен",
						cx, messageY, contentW,
						session.isProfileLoading() ? DuelTheme.YELLOW : DuelTheme.RED);
				super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
				return;
			}
		}

		RestModels.ProfileResponse profile = currentProfile();
		if (profile == null) {
			super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
			return;
		}

		String username = profile.player != null && profile.player.username != null
				? profile.player.username
				: "—";
		UiWidgets.drawCentered(graphics, font, username, cx, usernameY, contentW, DuelTheme.TEXT);

		// 4 mini stat cards
		RestModels.Stats stats = profile.stats;
		int gap = 4;
		int miniW = Math.max(20, (contentW - gap * 3) / 4);
		String matchesValue = stats == null ? "—" : valueOrDash(stats.matchesPlayed);
		String winrateValue = stats == null ? "—" : TimeUtil.formatPercent(stats.winrate);
		String currentStreak = stats == null ? "—" : valueOrDash(stats.currentWinstreak);
		String bestStreak = stats == null ? "—" : valueOrDash(stats.bestWinstreak);
		int currentStreakColor = stats != null && stats.currentWinstreak != null && stats.currentWinstreak > 0
				? DuelTheme.GREEN
				: DuelTheme.TEXT;
		UiWidgets.drawStatCard(graphics, font, contentX, miniY, miniW, miniH,
				"Матчи", matchesValue, DuelTheme.TEXT);
		UiWidgets.drawStatCard(graphics, font, contentX + (miniW + gap), miniY, miniW, miniH,
				"Винрейт", winrateValue, DuelTheme.GOLD);
		UiWidgets.drawStatCard(graphics, font, contentX + (miniW + gap) * 2, miniY, miniW, miniH,
				"Текущая серия", currentStreak, currentStreakColor);
		UiWidgets.drawStatCard(graphics, font, contentX + (miniW + gap) * 3, miniY, miniW, miniH,
				"Лучшая серия", bestStreak, DuelTheme.TEXT);

		// Per-kit rating cards
		List<RestModels.Rating> ratings = profile.ratings;
		if (ratings == null || ratings.isEmpty()) {
			UiWidgets.drawCentered(graphics, font, "Нет данных о рейтингах", cx, kitY + 24,
					contentW, DuelTheme.MUTED);
		} else {
			int shown = 0;
			for (RestModels.Rating rating : ratings) {
				if (rating == null) {
					continue;
				}
				if (shown >= 3) {
					break;
				}
				renderKitCard(graphics, rating, contentX, kitY + shown * (kitHeight + kitGap), contentW);
				shown++;
			}
		}

		String hint = isProfileLoading() ? "Обновление..." : null;
		if (hint != null && contentW >= 240) {
			UiWidgets.drawRight(graphics, font, hint, contentX + contentW, titleY,
					Math.max(40, contentW / 3), DuelTheme.YELLOW);
		}
		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		confirmDialog.render(graphics, font, this, mouseX, mouseY);
	}

	private void renderKitCard(GuiGraphics graphics, RestModels.Rating rating, int x, int y, int w) {
		int h = kitHeight;
		DuelTheme.drawPanel(graphics, x, y, w, h);

		boolean calibrated = Boolean.TRUE.equals(rating.isCalibrated);
		Item icon = DuelTheme.kitIcon(rating.kitId);
		String kitName = DuelTheme.kitLabel(rating.kitId);
		String rankText = DuelTheme.formatRank(rating.rank);
		String badge = calibrated ? "" : DuelTheme.calibrationBadge(rating);
		int badgeColor = DuelTheme.calibrationColor(rating);

		if (h >= 52) {
			renderFullKitCard(graphics, rating, x, y, w, h, icon, kitName, rankText, badge, badgeColor);
		} else {
			renderCompactKitCard(graphics, rating, x, y, w, h, icon, kitName, rankText, badge, badgeColor);
		}
	}

	private void renderFullKitCard(GuiGraphics graphics, RestModels.Rating rating, int x, int y, int w, int h,
			Item icon, String kitName, String rankText, String badge, int badgeColor) {
		graphics.renderItem(new ItemStack(icon), x + 7, y + 7);
		int rankW = font.width(rankText);
		int rankRight = x + w - 8;
		int rankLeft = rankRight - rankW;
		boolean calibrating = !Boolean.TRUE.equals(rating.isCalibrated);
		int badgeW = calibrating ? DuelTheme.badgeWidth(font, badge) : 0;
		int nameX = x + 27;
		// Reserve the badge slot immediately to the left of "#N" so the full
		// label never collides with the rank or gets clipped on the right.
		int badgeX = rankLeft - 4 - badgeW;
		boolean showBadge = calibrating && badgeX >= nameX;
		int nameMaxW = (showBadge ? badgeX - 4 : rankLeft - 4) - nameX;
		String fittedName = fitName(kitName, nameMaxW);
		if (!fittedName.isEmpty()) {
			graphics.drawString(font, fittedName, nameX, y + 10, DuelTheme.TEXT, false);
		}
		UiWidgets.drawRight(graphics, font, rankText, rankRight, y + 10, 48, DuelTheme.GOLD);
		if (showBadge) {
			DuelTheme.drawBadge(graphics, font, badgeX, y + 8, badge, badgeColor);
		}

		// Prominent ELO value
		boolean calibrated = Boolean.TRUE.equals(rating.isCalibrated);
		int eloY = y + 29;
		graphics.drawString(font, "ELO", x + 8, eloY, DuelTheme.MUTED, false);
		int eloX = x + 8 + font.width("ELO ");
		String eloText = DuelTheme.formatElo(rating.elo);
		graphics.drawString(font, eloText, eloX, eloY, DuelTheme.GOLD, false);

		// Right stats block: right-align on wide cards for calibrated ratings so
		// the rank label next to ELO has room; keep the old offset otherwise.
		String peakLine = "Пик: " + DuelTheme.formatElo(rating.peakElo);
		String wl = DuelTheme.formatWinsLosses(rating);
		String wr = "WR " + DuelTheme.formatRatingWinrate(rating);
		String statsLine = wl + "  •  " + wr;
		int statsX = x + 96;
		if (calibrated) {
			int statsNeeded = Math.max(font.width(peakLine), font.width(statsLine));
			statsX = Math.max(x + 96, x + w - 8 - statsNeeded);
		}
		int statsW = Math.max(20, x + w - 8 - statsX);
		UiWidgets.drawLeft(graphics, font, peakLine, statsX, y + 22, statsW, DuelTheme.MUTED);
		UiWidgets.drawLeft(graphics, font, statsLine, statsX, y + 35, statsW, DuelTheme.TEXT);

		if (calibrated && rating.elo != null) {
			RankTier tier = RankTier.fromElo(rating.elo);
			int rankIconX = eloX + font.width(eloText) + 8;
			int rankTextX = rankIconX + 10 + 2;
			int rankMaxW = statsX - 4 - rankTextX;
			if (rankMaxW > 0) {
				tier.drawIcon(graphics, rankIconX, eloY - 1, 10);
				UiWidgets.drawLeft(graphics, font, tier.displayName(), rankTextX, eloY,
						rankMaxW, tier.color());
			}
			UiWidgets.drawProgressBar(graphics, x + 8, y + h - 7, w - 16, 3,
					tier.progressToNext(rating.elo), tier.color());
		} else if (!calibrated) {
			// Calibration progress bar (only while calibrating)
			UiWidgets.drawProgressBar(graphics, x + 8, y + h - 7, w - 16, 3,
					DuelTheme.calibrationProgress(rating), badgeColor);
		}
	}

	private void renderCompactKitCard(GuiGraphics graphics, RestModels.Rating rating, int x, int y, int w, int h,
			Item icon, String kitName, String rankText, String badge, int badgeColor) {
		int row1Y = y + 3;
		// Badge occupies y+2..y+14, so the stats row starts strictly below it.
		int row2Y = y + 15;
		graphics.renderItem(new ItemStack(icon), x + 5, y + 3);

		int rankW = font.width(rankText);
		int rankRight = x + w - 6;
		int rankLeft = rankRight - rankW;
		UiWidgets.drawRight(graphics, font, rankText, rankRight, row1Y, 44, DuelTheme.GOLD);

		boolean calibrated = Boolean.TRUE.equals(rating.isCalibrated);
		int badgeW = calibrated ? 0 : DuelTheme.badgeWidth(font, badge);
		int nameX = x + 25;
		int availableForName = Math.max(0, rankLeft - 4 - nameX);
		int badgeX = rankLeft - 4 - badgeW;
		boolean showBadge = !calibrated && badgeX >= nameX;
		int nameMaxW = showBadge ? badgeX - 4 - nameX : availableForName;
		String fittedName = fitName(kitName, nameMaxW);
		if (!fittedName.isEmpty()) {
			graphics.drawString(font, fittedName, nameX, row1Y, DuelTheme.TEXT, false);
		}
		if (showBadge) {
			DuelTheme.drawBadge(graphics, font, badgeX, y + 2, badge, badgeColor);
		}

		String eloLabel = "ELO ";
		String eloValue = DuelTheme.formatElo(rating.elo);
		graphics.drawString(font, eloLabel, nameX, row2Y, DuelTheme.MUTED, false);
		int eloValueX = nameX + font.width(eloLabel);
		graphics.drawString(font, eloValue, eloValueX, row2Y, DuelTheme.GOLD, false);
		int eloEnd = eloValueX + font.width(eloValue);

		int statsRightX = x + w - 6;
		int statsLeftMin = eloEnd + 6;
		if (calibrated && rating.elo != null) {
			RankTier tier = RankTier.fromElo(rating.elo);
			int iconSize = 8;
			int rankIconX = eloEnd + 6;
			if (rankIconX + iconSize <= statsRightX) {
				tier.drawIcon(graphics, rankIconX, row2Y, iconSize);
				int rankTextX = rankIconX + iconSize + 2;
				int rankMaxW = Math.max(0, statsRightX - rankTextX);
				String fittedRank = UiWidgets.fit(font, tier.displayName(), rankMaxW);
				if (!fittedRank.isEmpty()) {
					graphics.drawString(font, fittedRank, rankTextX, row2Y, tier.color(), false);
				}
				statsLeftMin = Math.max(statsLeftMin, rankTextX + font.width(fittedRank) + 6);
			}
		}
		String rightStats = "Пик " + DuelTheme.formatElo(rating.peakElo)
				+ " · " + DuelTheme.formatWinsLosses(rating)
				+ " · WR " + DuelTheme.formatRatingWinrate(rating);
		int statsMaxW = statsRightX - statsLeftMin;
		if (statsMaxW > 10) {
			UiWidgets.drawRight(graphics, font, rightStats, statsRightX, row2Y, statsMaxW, DuelTheme.TEXT);
		}

		if (!calibrated) {
			if (h >= 30) {
				UiWidgets.drawProgressBar(graphics, x + 6, y + h - 5, w - 12, 3,
						DuelTheme.calibrationProgress(rating), badgeColor);
			} else {
				int barY = y + h - 2;
				if (barY >= row2Y + 9) {
					UiWidgets.drawProgressBar(graphics, x + 6, barY, w - 12, 2,
							DuelTheme.calibrationProgress(rating), badgeColor);
				}
			}
		} else if (rating.elo != null) {
			RankTier tier = RankTier.fromElo(rating.elo);
			if (h >= 30) {
				UiWidgets.drawProgressBar(graphics, x + 6, y + h - 5, w - 12, 3,
						tier.progressToNext(rating.elo), tier.color());
			} else {
				int barY = y + h - 2;
				if (barY >= row2Y + 9) {
					UiWidgets.drawProgressBar(graphics, x + 6, barY, w - 12, 2,
							tier.progressToNext(rating.elo), tier.color());
				}
			}
		}
	}

	private String fitName(String kitName, int maxWidth) {
		if (kitName == null || maxWidth <= 0) {
			return "";
		}
		if (font.width(kitName) <= maxWidth) {
			return kitName;
		}
		if (maxWidth < font.width("...")) {
			return "";
		}
		return UiWidgets.fit(font, kitName, maxWidth);
	}

}
