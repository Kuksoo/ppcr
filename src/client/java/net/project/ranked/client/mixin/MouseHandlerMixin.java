package net.project.ranked.client.mixin;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import net.project.ranked.client.DuelRankedClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MouseHandler.class)
public class MouseHandlerMixin {
	@Inject(method = "onButton", at = @At("HEAD"), cancellable = true)
	private void duelRanked$handleHudToastClick(long windowHandle, MouseButtonInfo buttonInfo,
			int action, CallbackInfo ci) {
		if (action != 1 || buttonInfo == null || buttonInfo.button() != 0) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		if (client == null || client.screen != null || client.getOverlay() != null) {
			return;
		}
		Window window = client.getWindow();
		if (window == null || window.handle() != windowHandle) {
			return;
		}
		MouseHandler handler = (MouseHandler) (Object) this;
		double mouseX = handler.getScaledXPos(window);
		double mouseY = handler.getScaledYPos(window);
		if (DuelRankedClient.handleHudMouseClick(mouseX, mouseY, buttonInfo)) {
			ci.cancel();
		}
	}
}
