package no.chloride.core;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** Which animated block-atlas sprites are in use (anim module). */
public interface SpriteUsage {
	/** Worker: small, stable id of an animated sprite in the block atlas, or -1 for static ones. Valid until the next resource reload. */
	@AnyThread
	int animatedId(TextureAtlasSprite sprite);

	int animatedCount();

	/** Render thread, any time: the sprite is sampled outside terrain now (item, particle, GUI, block entity). Keeps it alive for 2 s. */
	@RenderThread
	void pin(TextureAtlasSprite sprite);

	/** Called by core after {@link Visibility#update}. anim collects {@link MeshMeta#animatedSprites} of the visible slots when the version is new. */
	@RenderThread
	void onVisibleSet(VisibleSet visible);

	/** compat: a shader pack draws terrain outside the camera frustum (shadows) → count every built section as a user. */
	@RenderThread
	void setWholeWorldScope(boolean on);
}
