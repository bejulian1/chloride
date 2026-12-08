package no.chloride.core;

import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.resources.Identifier;

/** Owned by gpu, used by mesh (writing) and compat (shader decoding). Stateless and thread safe. */
public interface TerrainVertexFormat {
	/** {@code "block28"} (phase 1 = {@code DefaultVertexFormat.BLOCK}) · {@code "compact"} (phase 2). */
	String id();

	int vertexBytes();

	/** For building a {@code RenderPipeline}. */
	VertexFormat vanillaFormat();

	/** Writes the quad's four corners ({@code 4 × vertexBytes()}) to {@code addr}. */
	@AnyThread
	void writeQuad(long addr, QuadData quad);

	/** GLSL include that decodes the format to position/UV/colour/light: always {@code chloride:include/terrain_vertex.glsl}. */
	Identifier glslInclude();
}
