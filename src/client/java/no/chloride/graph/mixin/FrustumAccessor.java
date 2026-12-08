package no.chloride.graph.mixin;

import net.minecraft.client.renderer.culling.Frustum;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * Read access to the cull frustum's combined projection × view matrix. graph builds its own plane set from it (no
 * allocation per test, unlike {@code Frustum.isVisible(AABB)}) and uses it as the exact cache key of the frame: two
 * frames with the same matrix and camera position cull identically. Accessor only – nothing in vanilla changes.
 */
@Mixin(Frustum.class)
public interface FrustumAccessor {
	@Accessor("matrix")
	Matrix4f chloride$graphMatrix();
}
