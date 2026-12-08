package no.chloride.gpu;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.nio.ByteOrder;
import net.minecraft.resources.Identifier;
import no.chloride.core.QuadData;
import no.chloride.core.TerrainVertexFormat;
import org.lwjgl.system.MemoryUtil;

/**
 * {@code block28}: vanilla's {@code DefaultVertexFormat.BLOCK}, the phase 1 terrain format. 28 bytes per vertex –
 * position 3 × float (0), colour RGBA8 (12), UV0 2 × float (16), UV2/light 2 × int16 (24) – in exactly the byte layout
 * {@code BufferBuilder} produces, so vanilla's terrain shaders, the shared quad index buffer and a shader loader's own
 * programs read it unchanged. Stateless.
 */
public final class BlockFormat28 implements TerrainVertexFormat {
	public static final BlockFormat28 INSTANCE = new BlockFormat28();
	public static final String ID = "block28";
	public static final int VERTEX_BYTES = 28;
	public static final int QUAD_BYTES = 4 * VERTEX_BYTES;
	public static final int POSITION_OFFSET = 0, COLOR_OFFSET = 12, UV_OFFSET = 16, LIGHT_OFFSET = 24;

	private static final Identifier GLSL_INCLUDE = Identifier.fromNamespaceAndPath("chloride", "include/terrain_vertex.glsl");
	private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

	private BlockFormat28() {
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public int vertexBytes() {
		return VERTEX_BYTES;
	}

	@Override
	public VertexFormat vanillaFormat() {
		return DefaultVertexFormat.BLOCK;
	}

	@Override
	public void writeQuad(long addr, QuadData q) {
		for (int i = 0; i < 4; i++) {
			long p = addr + (long) i * VERTEX_BYTES;
			MemoryUtil.memPutFloat(p + POSITION_OFFSET, q.x[i]);
			MemoryUtil.memPutFloat(p + POSITION_OFFSET + 4, q.y[i]);
			MemoryUtil.memPutFloat(p + POSITION_OFFSET + 8, q.z[i]);
			// ARGB → the bytes R, G, B, A in memory
			int argb = q.color[i];
			int abgr = argb & 0xFF00FF00 | (argb & 0x00FF0000) >>> 16 | (argb & 0x000000FF) << 16;
			MemoryUtil.memPutInt(p + COLOR_OFFSET, LITTLE_ENDIAN ? abgr : Integer.reverseBytes(abgr));
			MemoryUtil.memPutFloat(p + UV_OFFSET, q.u[i]);
			MemoryUtil.memPutFloat(p + UV_OFFSET + 4, q.v[i]);
			int light = q.light[i];
			MemoryUtil.memPutShort(p + LIGHT_OFFSET, (short) (light & 0xFFFF));
			MemoryUtil.memPutShort(p + LIGHT_OFFSET + 2, (short) (light >>> 16 & 0xFFFF));
		}
	}

	@Override
	public Identifier glslInclude() {
		return GLSL_INCLUDE;
	}
}
