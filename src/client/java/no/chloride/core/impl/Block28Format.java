package no.chloride.core.impl;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.nio.ByteOrder;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import no.chloride.core.QuadData;
import no.chloride.core.TerrainVertexFormat;
import org.lwjgl.system.MemoryUtil;

/**
 * {@code block28}: vanilla's {@code DefaultVertexFormat.BLOCK} – position 3 × float, colour RGBA8, UV0 2 × float,
 * UV2 (light) 2 × short = 28 bytes, written exactly as {@code BufferBuilder.addVertex} does. Core's fallback format, so a
 * mesh branch runs and tests without gpu; gpu's own {@code BlockFormat28} replaces it.
 */
public final class Block28Format implements TerrainVertexFormat {
	public static final Block28Format INSTANCE = new Block28Format();
	public static final Identifier GLSL_INCLUDE = Identifier.fromNamespaceAndPath("chloride", "include/terrain_vertex.glsl");
	private static final boolean LITTLE_ENDIAN = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
	private static final int BYTES = 28;

	private Block28Format() {
	}

	@Override
	public String id() {
		return "block28";
	}

	@Override
	public int vertexBytes() {
		return BYTES;
	}

	@Override
	public VertexFormat vanillaFormat() {
		return DefaultVertexFormat.BLOCK;
	}

	@Override
	public void writeQuad(long addr, QuadData q) {
		for (int i = 0; i < 4; i++) {
			long p = addr + (long) i * BYTES;
			MemoryUtil.memPutFloat(p, q.x[i]);
			MemoryUtil.memPutFloat(p + 4, q.y[i]);
			MemoryUtil.memPutFloat(p + 8, q.z[i]);
			int abgr = ARGB.toABGR(q.color[i]);
			MemoryUtil.memPutInt(p + 12, LITTLE_ENDIAN ? abgr : Integer.reverseBytes(abgr));
			MemoryUtil.memPutFloat(p + 16, q.u[i]);
			MemoryUtil.memPutFloat(p + 20, q.v[i]);
			int light = q.light[i];
			if (LITTLE_ENDIAN) {
				MemoryUtil.memPutInt(p + 24, light);
			} else {
				MemoryUtil.memPutShort(p + 24, (short) (light & 0xFFFF));
				MemoryUtil.memPutShort(p + 26, (short) (light >>> 16 & 0xFFFF));
			}
		}
	}

	@Override
	public Identifier glslInclude() {
		return GLSL_INCLUDE;
	}
}
