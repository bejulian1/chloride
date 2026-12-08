package no.chloride.core.mixin;

import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshMetaCarrier;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Carries the {@link MeshMeta} from {@code SectionCompiler.Results} to the published mesh. */
@Mixin(CompiledSectionMesh.class)
abstract class CompiledSectionMeshMixin implements MeshMetaCarrier {
	@Unique
	private @Nullable MeshMeta chloride$meta;

	@Inject(method = "<init>", at = @At("RETURN"))
	private void chloride$copyMeta(TranslucencyPointOfView pointOfView, SectionCompiler.Results results, long compileTaskStartTimeNs, CallbackInfo ci) {
		chloride$meta = ((MeshMetaCarrier) (Object) results).chloride$meshMeta();
	}

	@Override
	public @Nullable MeshMeta chloride$meshMeta() {
		return chloride$meta;
	}

	@Override
	public void chloride$setMeshMeta(@Nullable MeshMeta meta) {
		chloride$meta = meta;
	}
}
