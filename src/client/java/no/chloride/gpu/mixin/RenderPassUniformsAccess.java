package no.chloride.gpu.mixin;

import com.mojang.renderpearl.frontend.FrontendRenderPass;
import java.util.HashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What a render pass has bound, so a shadow draw binds {@code Globals} only when the caller has not. */
@Mixin(FrontendRenderPass.class)
public interface RenderPassUniformsAccess {
	@Accessor("uniforms")
	HashMap<String, Object> chloride$gpu$uniforms();
}
