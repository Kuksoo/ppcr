package net.project.ranked.client.network;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import net.project.ranked.client.ClientLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Persistent matchmaking WebSocket backed by {@link java.net.http.WebSocket}.
 * Reconnects automatically with a small backoff (the API closes the socket
 * ~3-5 seconds after {@code MATCH_FINISHED}).
 */
public final class DuelWebSocket {
	private static final Logger LOGGER = LoggerFactory.getLogger("duel-ranked-ws");
	private static final long[] RECONNECT_DELAY_MS = {1000L, 2000L, 5000L, 10000L, 20000L, 30000L};
	private static final int MAX_MESSAGE_CHARS = 1_048_576;

	public interface Callbacks {
		void onConnected();

		void onDisconnected(int statusCode, String reason);

		void onEvent(String type, JsonObject payload);
	}

	private final HttpClient httpClient;
	private final ScheduledExecutorService scheduler;
	private final Gson gson;
	private final String wsUrl;
	private final Callbacks callbacks;

	private final Object lock = new Object();
	private final Object sendLock = new Object();

	private String token;
	private boolean stopped = true;
	private long nextConnectionId;
	private long currentId;
	private WebSocket activeSocket;
	private boolean connected;
	private int reconnectAttempt;
	private ScheduledFuture<?> reconnectTask;
	private CompletableFuture<Void> sendTail = CompletableFuture.completedFuture(null);

	public DuelWebSocket(HttpClient httpClient, Gson gson, String wsUrl, Callbacks callbacks) {
		this.httpClient = httpClient;
		this.gson = gson;
		this.wsUrl = wsUrl;
		this.callbacks = callbacks;
		this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
			Thread thread = new Thread(runnable, "duel-ranked-ws");
			thread.setDaemon(true);
			return thread;
		});
	}

	/**
	 * Starts (or restarts with a new token) the persistent WebSocket connection.
	 */
	public void connect(String newToken) {
		if (newToken == null || newToken.isBlank()) {
			return;
		}
		WebSocket socketToAbort = null;
		synchronized (lock) {
			if (!stopped && newToken.equals(token)) {
				return;
			}
			token = newToken;
			stopped = false;
			reconnectAttempt = 0;
			cancelReconnectLocked();
			if (currentId != 0) {
				socketToAbort = activeSocket;
				currentId = 0;
				activeSocket = null;
				connected = false;
			}
			startConnectLocked();
		}
		if (socketToAbort != null) {
			safeAbort(socketToAbort);
		}
	}

	/**
	 * Forces a fresh connection attempt with the current token, cancelling any
	 * pending reconnect backoff and aborting an active socket if present.
	 */
	public void reconnect() {
		WebSocket socketToAbort = null;
		synchronized (lock) {
			if (token == null || token.isBlank()) {
				return;
			}
			stopped = false;
			reconnectAttempt = 0;
			cancelReconnectLocked();
			if (currentId != 0) {
				socketToAbort = activeSocket;
				currentId = 0;
				activeSocket = null;
				connected = false;
			}
			startConnectLocked();
		}
		if (socketToAbort != null) {
			safeAbort(socketToAbort);
		}
	}

	public void disconnect() {
		WebSocket socketToAbort = null;
		synchronized (lock) {
			stopped = true;
			token = null;
			cancelReconnectLocked();
			if (currentId != 0) {
				socketToAbort = activeSocket;
				currentId = 0;
				activeSocket = null;
				connected = false;
			}
		}
		if (socketToAbort != null) {
			safeAbort(socketToAbort);
		}
	}

	public boolean isConnected() {
		synchronized (lock) {
			return connected;
		}
	}

	/**
	 * Sends an envelope {@code {"type": "...", "payload": {...}}}.
	 *
	 * @return {@code true} if the message was queued for sending on an open socket
	 */
	public boolean sendEvent(String type, Object payload) {
		if (type == null || !isConnected()) {
			return false;
		}
		JsonObject envelope = new JsonObject();
		envelope.addProperty("type", type);
		if (payload == null) {
			envelope.add("payload", new JsonObject());
		} else if (payload instanceof JsonElement element) {
			envelope.add("payload", element);
		} else {
			envelope.add("payload", gson.toJsonTree(payload));
		}
		enqueueText(gson.toJson(envelope));
		return true;
	}

	private void enqueueText(String message) {
		synchronized (sendLock) {
			sendTail = sendTail.handle((ignored, error) -> (Void) null)
					.thenCompose(ignored -> sendSingle(message));
		}
	}

	private CompletableFuture<Void> sendSingle(String message) {
		WebSocket socket;
		synchronized (lock) {
			socket = connected ? activeSocket : null;
		}
		if (socket == null) {
			return CompletableFuture.completedFuture(null);
		}
		try {
			return socket.sendText(message, true).handle((result, error) -> {
				if (error != null) {
					String detail = rootMessage(error);
					LOGGER.warn("WebSocket send failed: {}", detail);
					ClientLog.error("WS", "WebSocket send failed: " + detail, error);
				}
				return (Void) null;
			});
		} catch (RuntimeException e) {
			String detail = rootMessage(e);
			LOGGER.warn("WebSocket send failed: {}", detail);
			ClientLog.error("WS", "WebSocket send failed: " + detail, e);
			return CompletableFuture.completedFuture(null);
		}
	}

	private void startConnectLocked() {
		if (stopped || currentId != 0) {
			return;
		}
		String currentToken = token;
		if (currentToken == null || currentToken.isBlank()) {
			return;
		}

		long id = ++nextConnectionId;
		currentId = id;
		URI uri;
		try {
			uri = URI.create(buildUri(currentToken));
		} catch (RuntimeException e) {
			LOGGER.warn("Invalid WebSocket URI: {}", e.getMessage());
			ClientLog.error("WS", "Invalid WebSocket URI: " + e.getMessage(), e);
			currentId = 0;
			scheduleReconnectLocked();
			return;
		}

		httpClient.newWebSocketBuilder()
				.connectTimeout(Duration.ofSeconds(10))
				.buildAsync(uri, new AttemptListener(id))
				.whenComplete((socket, error) -> onConnectComplete(id, socket, error));
	}

	private void onConnectComplete(long id, WebSocket socket, Throwable error) {
		WebSocket socketToAbort = null;
		boolean becameConnected = false;
		synchronized (lock) {
			if (id != currentId || stopped) {
				socketToAbort = socket;
			} else if (error != null || socket == null) {
				currentId = 0;
				activeSocket = null;
				connected = false;
				String detail = error == null ? "no socket" : rootMessage(error);
				LOGGER.debug("WebSocket connect failed: {}", detail);
				ClientLog.error("WS", "WebSocket connect failed: " + detail, error);
				scheduleReconnectLocked();
			} else {
				activeSocket = socket;
				connected = true;
				reconnectAttempt = 0;
				cancelReconnectLocked();
				becameConnected = true;
			}
		}
		if (socketToAbort != null) {
			safeAbort(socketToAbort);
		}
		if (becameConnected) {
			LOGGER.info("WebSocket connected: {}", wsUrl);
			callbacks.onConnected();
		}
	}

	private void handleClosed(long id, int statusCode, String reason) {
		boolean wasConnected;
		synchronized (lock) {
			if (id != currentId) {
				return;
			}
			currentId = 0;
			activeSocket = null;
			wasConnected = connected;
			connected = false;
			if (!stopped) {
				scheduleReconnectLocked();
			}
		}
		if (wasConnected) {
			String closeReason = reason == null ? "" : reason;
			LOGGER.info("WebSocket closed: code={} reason={}", statusCode, closeReason);
			ClientLog.warn("WS", "WebSocket closed: code=" + statusCode + " reason=" + closeReason);
			callbacks.onDisconnected(statusCode, closeReason);
		}
	}

	private void handleFailure(long id, WebSocket socket, Throwable error) {
		WebSocket socketToAbort = null;
		boolean wasConnected;
		synchronized (lock) {
			if (id != currentId) {
				return;
			}
			currentId = 0;
			socketToAbort = activeSocket != null ? activeSocket : socket;
			activeSocket = null;
			wasConnected = connected;
			connected = false;
			if (!stopped) {
				scheduleReconnectLocked();
			}
		}
		if (socketToAbort != null) {
			safeAbort(socketToAbort);
		}
		String message = rootMessage(error);
		LOGGER.debug("WebSocket error: {}", message);
		ClientLog.error("WS", "WebSocket error: " + message, error);
		if (wasConnected) {
			callbacks.onDisconnected(-1, message);
		}
	}

	private void scheduleReconnectLocked() {
		if (stopped || reconnectTask != null) {
			return;
		}
		int index = Math.min(reconnectAttempt, RECONNECT_DELAY_MS.length - 1);
		long baseDelay = RECONNECT_DELAY_MS[index];
		// Add +/-20% jitter so reconnecting clients do not stampede the API.
		double jitter = ThreadLocalRandom.current().nextDouble(0.8, 1.2);
		long delay = Math.max(0L, Math.round(baseDelay * jitter));
		reconnectAttempt++;
		reconnectTask = scheduler.schedule(() -> {
			synchronized (lock) {
				reconnectTask = null;
				if (!stopped && currentId == 0) {
					startConnectLocked();
				}
			}
		}, delay, TimeUnit.MILLISECONDS);
	}

	private void cancelReconnectLocked() {
		if (reconnectTask != null) {
			reconnectTask.cancel(false);
			reconnectTask = null;
		}
	}

	private String buildUri(String jwt) {
		String separator = wsUrl.contains("?") ? "&" : "?";
		return wsUrl + separator + "token=" + URLEncoder.encode(jwt, StandardCharsets.UTF_8);
	}

	private void handleMessage(String message) {
		try {
			JsonElement rootElement = JsonParser.parseString(message);
			if (!rootElement.isJsonObject()) {
				return;
			}
			JsonObject root = rootElement.getAsJsonObject();
			if (!root.has("type") || !root.get("type").isJsonPrimitive()) {
				return;
			}
			String type = root.get("type").getAsString();
			JsonObject payload;
			if (root.has("payload") && root.get("payload").isJsonObject()) {
				payload = root.getAsJsonObject("payload");
			} else {
				payload = new JsonObject();
			}
			callbacks.onEvent(type, payload);
		} catch (RuntimeException e) {
			LOGGER.warn("Ignoring malformed WebSocket message: {}", e.getMessage());
			ClientLog.error("WS", "Malformed WebSocket message: " + e.getMessage(), e);
		}
	}

	private static void safeAbort(WebSocket socket) {
		try {
			socket.abort();
		} catch (RuntimeException ignored) {
			// Connection is already gone.
		}
	}

	private static String rootMessage(Throwable throwable) {
		if (throwable == null) {
			return "unknown error";
		}
		Throwable current = throwable;
		while ((current instanceof CompletionException || current instanceof ExecutionException)
				&& current.getCause() != null) {
			current = current.getCause();
		}
		String message = current.getMessage();
		return message == null || message.isBlank() ? current.getClass().getSimpleName() : message;
	}

	private final class AttemptListener implements WebSocket.Listener {
		private final long id;
		private final StringBuilder textBuffer = new StringBuilder();

		private AttemptListener(long id) {
			this.id = id;
		}

		@Override
		public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
			try {
				boolean active;
				synchronized (lock) {
					active = id == currentId && !stopped;
				}
				if (!active) {
					return null;
				}

				textBuffer.append(data);
				if (last) {
					String message = textBuffer.toString();
					textBuffer.setLength(0);
					if (message.length() <= MAX_MESSAGE_CHARS) {
						handleMessage(message);
					} else {
						LOGGER.warn("Ignoring oversized WebSocket message ({} chars)", message.length());
						ClientLog.warn("WS", "Ignoring oversized WebSocket message (" + message.length() + " chars)");
					}
				} else if (textBuffer.length() > MAX_MESSAGE_CHARS) {
					LOGGER.warn("Ignoring oversized WebSocket frame");
					ClientLog.warn("WS", "Ignoring oversized WebSocket frame");
					textBuffer.setLength(0);
				}
			} catch (RuntimeException e) {
				LOGGER.warn("Error while processing WebSocket text: {}", e.getMessage());
				ClientLog.error("WS", "Error while processing WebSocket text: " + e.getMessage(), e);
			} finally {
				webSocket.request(1);
			}
			return null;
		}

		@Override
		public CompletionStage<?> onBinary(WebSocket webSocket, java.nio.ByteBuffer data, boolean last) {
			webSocket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
			handleClosed(id, statusCode, reason);
			webSocket.request(1);
			return null;
		}

		@Override
		public void onError(WebSocket webSocket, Throwable error) {
			handleFailure(id, webSocket, error);
		}
	}
}
