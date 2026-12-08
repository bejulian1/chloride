package no.chloride.ui.mixin;

import java.util.Map;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import net.minecraft.resources.Identifier;
import no.chloride.ui.F3Renderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Vanilla's F3 profiles (default, performance) are fixed maps; when one is chosen, Chloride's renderer line joins it as
 * "shown with F3". A custom profile (one the player edited with F3 + F6) is left exactly as saved.
 */
@Mixin(DebugScreenEntryList.class)
abstract class DebugScreenEntryListMixin {
	@Shadow
	@Final
	private Map<Identifier, DebugScreenEntryStatus> allStatuses;

	@Inject(method = "resetToProfile", at = @At("TAIL"))
	private void chloride$addRendererLine(DebugScreenProfile profile, CallbackInfo ci) {
		allStatuses.putIfAbsent(F3Renderer.ID, DebugScreenEntryStatus.IN_OVERLAY);
	}
}
