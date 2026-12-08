package no.chloride.gpu.mixin;

import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import no.chloride.gpu.UploadBudget;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** A staged mesh remembers the section it was built for, so the upload budget can ask that section about it. */
@Mixin(CompiledSectionMesh.class)
abstract class CompiledSectionMeshOwnerMixin implements UploadBudget.Owned {
	@Unique
	private volatile @Nullable Object chloride$gpu$owner;

	@Override
	public @Nullable Object chloride$gpu$owner() {
		return chloride$gpu$owner;
	}

	@Override
	public void chloride$gpu$ownedBy(Object section) {
		chloride$gpu$owner = section;
	}
}
