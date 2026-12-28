package net.project.ranked.client.network;

import java.nio.charset.StandardCharsets;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/**
 * Client -> Purpur plugin message on {@code duelranked:auth}.
 *
 * <p>The payload bytes are the raw UTF-8 token without any length prefix,
 * matching {@code DuelListener.AUTH_CHANNEL} / {@code DuelManager.submitAuthPayload}
 * on the game-plugin side.</p>
 */
public record AuthPayload(String token) implements CustomPacketPayload {
	public static final String CHANNEL_NAMESPACE = "duelranked";
	public static final String CHANNEL_PATH = "auth";

	public static final CustomPacketPayload.Type<AuthPayload> TYPE =
			new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(CHANNEL_NAMESPACE, CHANNEL_PATH));

	public static final StreamCodec<RegistryFriendlyByteBuf, AuthPayload> STREAM_CODEC =
			CustomPacketPayload.codec(AuthPayload::encode, AuthPayload::decode);

	private static void encode(AuthPayload payload, RegistryFriendlyByteBuf buf) {
		String token = payload.token == null ? "" : payload.token;
		buf.writeBytes(token.getBytes(StandardCharsets.UTF_8));
	}

	private static AuthPayload decode(RegistryFriendlyByteBuf buf) {
		byte[] bytes = new byte[buf.readableBytes()];
		buf.readBytes(bytes);
		return new AuthPayload(new String(bytes, StandardCharsets.UTF_8));
	}

	@Override
	public CustomPacketPayload.Type<AuthPayload> type() {
		return TYPE;
	}
}
