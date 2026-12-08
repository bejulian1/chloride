package no.chloride.ui.mixin;

import java.util.Map;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.resources.Identifier;
import no.chloride.ui.F3Renderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds Chloride's F3 entries ({@link F3Renderer}) to Minecraft's debug entry registry, next to vanilla's own. */
@Mixin(DebugScreenEntries.class)
abstract class DebugScreenEntriesMixin {
	@Shadow
	@Final
	private static Map<Identifier, DebugScreenEntry> ENTRIES_BY_ID;

	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void chloride$registerEntries(CallbackInfo ci) {
		F3Renderer.register(ENTRIES_BY_ID::put);
	}
}
