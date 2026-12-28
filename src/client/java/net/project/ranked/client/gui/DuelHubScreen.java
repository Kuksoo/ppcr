package net.project.ranked.client.gui;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.project.ranked.client.config.ClientSettings;
import net.project.ranked.client.model.RestModels;
import net.project.ranked.client.state.DuelSession;

/**
 * Central hub of the Duel Ranked UI: connection status, nearest game node
 * latency and navigation to matchmaking, profile, leaderboards, search,
 * loadout editor and friends.
 */
public final class DuelHubScreen extends Screen {
	private static final long PING_INTERVAL_MS = 12_000L;
	private static final int PING_CONNECT_TIMEOUT_MS = 3000;
	private static final int PING_READ_TIMEOUT_MS = 3000;
	private static final int MAX_STATUS_PACKET_LEN = 1_048_576;
	private static final int MAX_VARINT_BYTES = 5;
	private static final long FRIEND_REQUESTS_INTERVAL_MS = 12_000L;
	private static final int STATUS_BADGE_HEIGHT = 24;
	private static final int STATUS_SINGLE_HEIGHT = 14;
	private static final int STATUS_PADDING_X = 8;
	private static final int RECONNECT_HEIGHT = 16;
	private static final int RECONNECT_GAP = 4;

	private static final ExecutorService PING_EXECUTOR = Executors.newSingleThreadExecutor(runnable -> {
		Thread thread = new Thread(runnable, "duel-ranked-node-ping");
		thread.setDaemon(true);
		return thread;
	});

	private enum NodePingState {
		CHECKING,
		ONLINE,
		OFFLINE
	}

	private final DuelSession session;
	private final AtomicInteger pingGeneration = new AtomicInteger();

	private int cardX;
	private int cardY;
	private int cardW;
	private int cardH;
	private int contentX;
	private int contentW;
	private int titleY;
	private int playerY;
	private int statusX;
	private int statusY;
	private int statusW;
	private int statusH;
	private boolean compact;
	private boolean reconnectVisible;
	private boolean nodePingEnabled = true;
	private int statusBadgeHeight = STATUS_BADGE_HEIGHT;

	private Button friendsButton;
	private String lastFriendsLabel = "";

	private volatile NodePingState nodePingState = NodePingState.CHECKING;
	private volatile int nodePingMs = -1;
	private volatile boolean pingRequestInFlight;
	private long lastPingRequestAtMs;

	private volatile int pendingFriendRequests;
	private volatile boolean friendRequestsLoading;
	private long lastFriendRequestsFetchAtMs;

	public DuelHubScreen(DuelSession session) {
		super(Component.literal("PPuchaRanked"));
		this.session = session;
	}

	@Override
	protected void init() {
		session.ensureAuthenticatedAsync();
		if (session.isAuthenticated()) {
			session.refreshProfileAsync();
		}

		int availableH = Math.max(120, height - 4);
		compact = availableH < 190;
		reconnectVisible = !session.isWebSocketConnected();
		nodePingEnabled = ClientSettings.get().isShowNodePing();

		int maxCardW = Math.max(120, width - 12);
		cardW = Math.min(340, maxCardW);
		int horizontalPad = compact ? 10 : 14;
		contentW = Math.max(60, cardW - horizontalPad * 2);

		int topBarYOff = 6;
		int topBarH = 16;
		int headerYOff = topBarYOff + topBarH + 6;
		int statusTextW = Math.max(font.width("● Подключение..."), font.width("● Отключено"));
		if (nodePingEnabled) {
			statusTextW = Math.max(statusTextW,
					Math.max(font.width("Нода: 9999 ms"), font.width("Нода: офлайн")));
		}
		statusW = Math.min(contentW, statusTextW + STATUS_PADDING_X * 2);
		statusBadgeHeight = nodePingEnabled ? STATUS_BADGE_HEIGHT : STATUS_SINGLE_HEIGHT;
		statusH = reconnectVisible
				? statusBadgeHeight + RECONNECT_GAP + RECONNECT_HEIGHT
				: statusBadgeHeight;
		int leftBlockH = 20;
		int headerH = Math.max(statusH, leftBlockH);
		int primaryYOff = headerYOff + headerH + 9;
		int primaryH = compact ? 36 : 38;
		int gridYOff = primaryYOff + primaryH + 5;
		int gridButtonH = compact ? 19 : 22;
		int gridGap = 4;
		int gridH = gridButtonH * 2 + gridGap;
		int bottomPad = compact ? 8 : 10;

		int desiredH = gridYOff + gridH + bottomPad;
		cardH = Math.min(availableH, desiredH);
		cardX = (width - cardW) / 2;
		cardY = (height - cardH) / 2;
		contentX = cardX + horizontalPad;

		statusX = contentX + contentW - statusW;
		statusY = cardY + headerYOff;
		titleY = statusY + Math.max(0, (statusH - leftBlockH) / 2);
		playerY = titleY + 11;

		Button backButton = addRenderableWidget(UiWidgets.backButton(cardX, cardY, this::onClose));
		backButton.setX(contentX);

		String friendLabel = friendsLabel();
		int friendsW = Math.max(70, Math.min(120, font.width("Друзья (99)") + 16));
		int settingsW = Math.max(60, Math.min(96, font.width("Настройки") + 16));
		int settingsX = contentX + contentW - friendsW - 4 - settingsW;
		Button settingsButton = addRenderableWidget(UiWidgets.button(
				settingsX, cardY + topBarYOff, settingsW, topBarH,
				Component.literal("Настройки"), UiWidgets.ButtonStyle.SECONDARY,
				button -> minecraft.setScreen(new SettingsScreen(session, this))));
		settingsButton.setTooltip(Tooltip.create(Component.literal("Настройки клиента")));
		friendsButton = addRenderableWidget(UiWidgets.button(
				contentX + contentW - friendsW, cardY + topBarYOff, friendsW, topBarH,
				Component.literal(friendLabel), UiWidgets.ButtonStyle.SECONDARY,
				button -> minecraft.setScreen(new FriendsScreen(session))));
		friendsButton.setTooltip(Tooltip.create(Component.literal("Друзья и входящие заявки")));
		lastFriendsLabel = friendLabel;

		if (reconnectVisible) {
			int reconnectW = Math.min(contentW, font.width("Переподключиться") + 12);
			Button reconnectButton = UiWidgets.button(
					contentX + contentW - reconnectW, statusY + statusBadgeHeight + RECONNECT_GAP,
					reconnectW, RECONNECT_HEIGHT,
					Component.literal("Переподключиться"), UiWidgets.ButtonStyle.SECONDARY,
					button -> reconnect());
			reconnectButton.setTooltip(Tooltip.create(
					Component.literal("Переподключить WebSocket и обновить пинг ноды")));
			addRenderableWidget(reconnectButton);
		}

		addRenderableWidget(new UiWidgets.SubtitleButton(
				contentX, cardY + primaryYOff, contentW, primaryH,
				Component.literal("ПОИСК ИГРЫ"), "Ranked 1v1 • Unranked",
				UiWidgets.ButtonStyle.PRIMARY,
				button -> {
					if (!session.checkBetaAccess()) {
						return;
					}
					minecraft.setScreen(new DuelQueueScreen(session));
				}));

		int colW = (contentW - gridGap) / 2;
		int rightColX = contentX + contentW - colW;
		int row1Y = cardY + gridYOff;
		int row2Y = row1Y + gridButtonH + gridGap;

		addRenderableWidget(UiWidgets.button(contentX, row1Y, colW, gridButtonH,
				Component.literal("Профиль и история"), UiWidgets.ButtonStyle.SECONDARY,
				button -> minecraft.setScreen(new ProfileScreen(session))));
		addRenderableWidget(UiWidgets.button(rightColX, row1Y, colW, gridButtonH,
				Component.literal("Топ игроков"), UiWidgets.ButtonStyle.SECONDARY,
				button -> minecraft.setScreen(new LeaderboardScreen(session))));
		addRenderableWidget(UiWidgets.button(contentX, row2Y, colW, gridButtonH,
				Component.literal("Поиск игрока"), UiWidgets.ButtonStyle.SECONDARY,
				button -> minecraft.setScreen(new PlayerSearchScreen(session))));
		addRenderableWidget(UiWidgets.button(rightColX, row2Y, colW, gridButtonH,
				Component.literal("Редактор наборов"), UiWidgets.ButtonStyle.SECONDARY,
				button -> minecraft.setScreen(new LoadoutEditorScreen(session))));

		long now = System.currentTimeMillis();
		if (nodePingEnabled && (lastPingRequestAtMs == 0L
				|| now - lastPingRequestAtMs >= PING_INTERVAL_MS)) {
			refreshNodePing();
		}
		if (session.isAuthenticated() && (lastFriendRequestsFetchAtMs == 0L
				|| now - lastFriendRequestsFetchAtMs >= FRIEND_REQUESTS_INTERVAL_MS)) {
			refreshFriendRequests();
		}
		updateFriendsButton();
	}

	private void reconnect() {
		if (!session.isAuthenticated()) {
			if (session.isAuthFailed()) {
				session.retryAuth();
			} else if (!session.isAuthInProgress()) {
				session.ensureAuthenticatedAsync();
			}
		} else {
			session.reconnectWebSocket();
		}
		if (nodePingEnabled) {
			refreshNodePing();
		}
		refreshFriendRequests();
	}

	private void refreshNodePing() {
		if (!nodePingEnabled) {
			pingRequestInFlight = false;
			return;
		}
		lastPingRequestAtMs = System.currentTimeMillis();
		int generation = pingGeneration.incrementAndGet();
		pingRequestInFlight = true;
		try {
			session.fetchNodesAsync().whenComplete((response, error) ->
					handleNodesResponse(generation, response, error));
		} catch (RuntimeException e) {
			finishNodePing(generation, NodePingState.OFFLINE, -1);
		}
	}

	private void handleNodesResponse(int generation, RestModels.NodesResponse response, Throwable error) {
		if (generation != pingGeneration.get()) {
			return;
		}
		if (error != null || response == null || response.nodes == null || response.nodes.isEmpty()) {
			finishNodePing(generation, NodePingState.OFFLINE, -1);
			return;
		}
		List<NodeEndpoint> endpoints = new ArrayList<>();
		for (RestModels.NodeInfo node : response.nodes) {
			if (node == null || node.host == null || node.host.isBlank() || node.port == null) {
				continue;
			}
			int port = node.port;
			if (port < 1 || port > 65535) {
				continue;
			}
			endpoints.add(new NodeEndpoint(node.host.trim(), port));
		}
		if (endpoints.isEmpty()) {
			finishNodePing(generation, NodePingState.OFFLINE, -1);
			return;
		}
		try {
			PING_EXECUTOR.execute(() -> {
				if (generation != pingGeneration.get()) {
					return;
				}
				int bestPing = measureBestPing(endpoints, generation);
				if (generation != pingGeneration.get()) {
					return;
				}
				finishNodePing(generation,
						bestPing >= 0 ? NodePingState.ONLINE : NodePingState.OFFLINE, bestPing);
			});
		} catch (RuntimeException e) {
			finishNodePing(generation, NodePingState.OFFLINE, -1);
		}
	}

	private int measureBestPing(List<NodeEndpoint> endpoints, int generation) {
		long bestNanos = Long.MAX_VALUE;
		for (NodeEndpoint endpoint : endpoints) {
			if (generation != pingGeneration.get()) {
				return -1;
			}
			try {
				int rttMs = pingNodeSlp(endpoint.host, endpoint.port);
				long elapsedNanos = rttMs * 1_000_000L;
				if (elapsedNanos < bestNanos) {
					bestNanos = elapsedNanos;
				}
			} catch (IOException | RuntimeException ignored) {
				// Unreachable node: keep probing the remaining ones.
			}
		}
		if (bestNanos == Long.MAX_VALUE) {
			return -1;
		}
		return Math.max(1, (int) Math.round(bestNanos / 1_000_000.0));
	}

	/**
	 * Measures end-to-end latency via Minecraft Server List Ping (handshake +
	 * status request/response + ping/pong) so TCP proxies in front of the node
	 * do not hide the real game-server path latency.
	 */
	private static int pingNodeSlp(String host, int port) throws IOException {
		try (Socket socket = new Socket()) {
			socket.setTcpNoDelay(true);
			socket.setSoTimeout(PING_READ_TIMEOUT_MS);
			socket.connect(new InetSocketAddress(host, port), PING_CONNECT_TIMEOUT_MS);

			DataOutputStream out = new DataOutputStream(socket.getOutputStream());
			DataInputStream in = new DataInputStream(socket.getInputStream());

			// Handshake: packet id 0x00, protocol version, host, port, next state = status (1).
			byte[] hostBytes = host.getBytes(StandardCharsets.UTF_8);
			int handshakeLen = varIntSize(0x00) + varIntSize(0) + varIntSize(hostBytes.length) + hostBytes.length
					+ 2 + varIntSize(1);
			writeVarInt(out, handshakeLen);
			writeVarInt(out, 0x00);
			writeVarInt(out, 0);
			writeVarInt(out, hostBytes.length);
			out.write(hostBytes);
			out.writeShort(port);
			writeVarInt(out, 1);

			// Status Request: length 1, packet id 0x00.
			out.writeByte(0x01);
			out.writeByte(0x00);
			out.flush();

			// Status Response: read and discard the whole JSON payload to warm the full path.
			int statusLen = readVarInt(in);
			if (statusLen < 0 || statusLen > MAX_STATUS_PACKET_LEN) {
				throw new IOException("Invalid status packet length: " + statusLen);
			}
			byte[] statusPayload = new byte[statusLen];
			in.readFully(statusPayload);
			if (statusLen == 0 || statusPayload[0] != 0x00) {
				throw new IOException("Unexpected status packet id");
			}

			long payload = System.currentTimeMillis();
			long startNs = System.nanoTime();

			// Ping: length 9, packet id 0x01, long payload.
			writeVarInt(out, 9);
			writeVarInt(out, 0x01);
			out.writeLong(payload);
			out.flush();

			int pongLen = readVarInt(in);
			if (pongLen != 9) {
				throw new IOException("Invalid pong length: " + pongLen);
			}
			int pongId = readVarInt(in);
			if (pongId != 0x01) {
				throw new IOException("Unexpected pong packet id: " + pongId);
			}
			long echoed = in.readLong();
			if (echoed != payload) {
				throw new IOException("Pong payload mismatch");
			}
			long elapsedNanos = System.nanoTime() - startNs;
			return (int) Math.max(1L, Math.round(elapsedNanos / 1_000_000.0));
		}
	}

	private static int varIntSize(int value) {
		int size = 1;
		int v = value;
		while ((v & ~0x7F) != 0) {
			v >>>= 7;
			size++;
		}
		return size;
	}

	private static void writeVarInt(DataOutputStream out, int value) throws IOException {
		int v = value;
		while ((v & ~0x7F) != 0) {
			out.writeByte((v & 0x7F) | 0x80);
			v >>>= 7;
		}
		out.writeByte(v & 0x7F);
	}

	private static int readVarInt(DataInputStream in) throws IOException {
		int result = 0;
		int shift = 0;
		for (int i = 0; i < MAX_VARINT_BYTES; i++) {
			int b = in.readUnsignedByte();
			result |= (b & 0x7F) << shift;
			if ((b & 0x80) == 0) {
				return result;
			}
			shift += 7;
		}
		throw new IOException("VarInt is too big");
	}

	private void finishNodePing(int generation, NodePingState state, int pingMs) {
		if (generation != pingGeneration.get()) {
			return;
		}
		nodePingState = state;
		nodePingMs = pingMs;
		pingRequestInFlight = false;
	}

	private void refreshFriendRequests() {
		if (!session.isAuthenticated() || friendRequestsLoading) {
			return;
		}
		lastFriendRequestsFetchAtMs = System.currentTimeMillis();
		friendRequestsLoading = true;
		try {
			session.getFriendRequests().whenComplete((response, error) -> {
				friendRequestsLoading = false;
				if (error != null || response == null || response.requests == null) {
					return;
				}
				int count = 0;
				for (RestModels.FriendRequestEntry request : response.requests) {
					if (request != null) {
						count++;
					}
				}
				pendingFriendRequests = count;
			});
		} catch (RuntimeException e) {
			friendRequestsLoading = false;
		}
	}

	private String friendsLabel() {
		int count = pendingFriendRequests;
		return count > 0 ? "Друзья (" + count + ")" : "Друзья";
	}

	private void updateFriendsButton() {
		if (friendsButton == null) {
			return;
		}
		String label = friendsLabel();
		if (!label.equals(lastFriendsLabel)) {
			lastFriendsLabel = label;
			friendsButton.setMessage(Component.literal(label));
		}
	}

	private UiWidgets.ConnectionStatus hubConnectionStatus() {
		if (session.isWebSocketConnected()) {
			return new UiWidgets.ConnectionStatus("Подключено", DuelTheme.GOOD);
		}
		if (session.isAuthInProgress()) {
			return new UiWidgets.ConnectionStatus("Подключение...", DuelTheme.MID);
		}
		return new UiWidgets.ConnectionStatus("Отключено", DuelTheme.BAD);
	}

	private NodePingLine nodePingLine() {
		NodePingState state = nodePingState;
		if (state == NodePingState.ONLINE) {
			int pingMs = Math.max(0, nodePingMs);
			return new NodePingLine("Нода: " + pingMs + " ms", pingColor(pingMs));
		}
		if (state == NodePingState.OFFLINE) {
			return new NodePingLine("Нода: офлайн", DuelTheme.BAD);
		}
		return new NodePingLine("Нода: ...", DuelTheme.MUTED);
	}

	private static int pingColor(int pingMs) {
		if (pingMs < 60) {
			return DuelTheme.GOOD;
		}
		if (pingMs <= 120) {
			return DuelTheme.MID;
		}
		return DuelTheme.BAD;
	}

	@Override
	public void tick() {
		super.tick();
		if (session.getState() == DuelSession.State.MATCH_FOUND
				&& minecraft.level == null
				&& !(minecraft.screen instanceof MatchFoundScreen)) {
			minecraft.setScreen(new MatchFoundScreen(session));
		}
		boolean shouldShowReconnect = !session.isWebSocketConnected();
		if (shouldShowReconnect != reconnectVisible) {
			rebuildWidgets();
		}

		long now = System.currentTimeMillis();
		if (nodePingEnabled && !pingRequestInFlight
				&& now - lastPingRequestAtMs >= PING_INTERVAL_MS) {
			refreshNodePing();
		}
		if (session.isAuthenticated()) {
			if (!friendRequestsLoading && (lastFriendRequestsFetchAtMs == 0L
					|| now - lastFriendRequestsFetchAtMs >= FRIEND_REQUESTS_INTERVAL_MS)) {
				refreshFriendRequests();
			}
		} else if (!session.isAuthInProgress()) {
			pendingFriendRequests = 0;
			lastFriendRequestsFetchAtMs = 0L;
		}
		updateFriendsButton();
	}

	@Override
	public void removed() {
		super.removed();
		pingGeneration.incrementAndGet();
		pingRequestInFlight = false;
		lastPingRequestAtMs = 0L;
	}

	@Override
	public void onClose() {
		if (minecraft != null) {
			minecraft.setScreen(new TitleScreen());
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (BetaAccessDialog.mouseClicked(this, event, session)) {
			return true;
		}
		if (DuelInviteToastOverlay.mouseClicked(this, event, session)
				|| FriendRequestToastOverlay.mouseClicked(this, event, session)) {
			return true;
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
		DuelTheme.drawCard(graphics, cardX, cardY, cardW, cardH);

		int leftTextWidth = Math.max(20, statusX - 8 - contentX);
		String title = "PPuchaRanked ALPHA";
		if (font.width(title) <= leftTextWidth) {
			graphics.drawString(font, "PPuchaRanked", contentX, titleY, DuelTheme.TITLE, false);
			graphics.drawString(font, " ALPHA", contentX + font.width("PPuchaRanked"), titleY,
					DuelTheme.GOLD, false);
		} else {
			UiWidgets.drawLeft(graphics, font, title, contentX, titleY, leftTextWidth,
					DuelTheme.TITLE);
		}

		String playerLine;
		if (session.getPlayer() != null && session.getPlayer().username != null
				&& !session.getPlayer().username.isBlank()) {
			playerLine = session.getPlayer().username;
		} else {
			playerLine = "Добро пожаловать";
		}
		UiWidgets.drawLeft(graphics, font, playerLine, contentX, playerY, leftTextWidth,
				DuelTheme.MUTED);

		DuelTheme.drawPanel(graphics, statusX, statusY, statusW, statusBadgeHeight);
		UiWidgets.ConnectionStatus connection = hubConnectionStatus();
		UiWidgets.drawLeft(graphics, font, "● " + connection.text,
				statusX + STATUS_PADDING_X, statusY + 3, statusW - STATUS_PADDING_X * 2,
				connection.color);
		if (nodePingEnabled) {
			NodePingLine nodeLine = nodePingLine();
			UiWidgets.drawLeft(graphics, font, nodeLine.text,
					statusX + STATUS_PADDING_X, statusY + 13, statusW - STATUS_PADDING_X * 2,
					nodeLine.color);
		}

		super.render(graphics, mouseX, mouseY, delta);
		DuelInviteToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		FriendRequestToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
		BetaAccessDialog.render(graphics, font, this, mouseX, mouseY, session);
		SystemToastOverlay.render(graphics, font, this, mouseX, mouseY, session);
	}

	private record NodeEndpoint(String host, int port) {
	}

	private record NodePingLine(String text, int color) {
	}
}
