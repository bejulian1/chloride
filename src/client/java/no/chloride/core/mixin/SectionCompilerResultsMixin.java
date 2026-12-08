package no.chloride.core.mixin;

import net.minecraft.client.renderer.chunk.SectionCompiler;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshMetaCarrier;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Lets the mesh module attach its {@link MeshMeta} to vanilla's compile result. */
@Mixin(SectionCompiler.Results.class)
abstract class SectionCompilerResultsMixin implements MeshMetaCarrier {
	@Unique
	private @Nullable MeshMeta chloride$meta;

	@Override
	public @Nullable MeshMeta chloride$meshMeta() {
		return chloride$meta;
	}

	@Override
	public void chloride$setMeshMeta(@Nullable MeshMeta meta) {
		chloride$meta = meta;
	}
}
