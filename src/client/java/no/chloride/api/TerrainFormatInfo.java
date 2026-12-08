package no.chloride.api;

import com.mojang.renderpearl.api.vertex.VertexFormat;
import net.minecraft.resources.Identifier;

/**
 * The terrain vertex format.
 *
 * @param id                   {@code "block28"} | {@code "compact"}
 * @param vertexBytes          bytes per vertex
 * @param vertexFormat         binding 0
 * @param glslInclude          {@code chloride:include/terrain_vertex.glsl}: defines {@code vec3 chl_position()} (section
 *                             local + origin − camera), {@code vec2 chl_uv()}, {@code vec4 chl_color()},
 *                             {@code ivec2 chl_light()} and {@code float chl_fade()} for every format
 * @param instancedSectionData binding 1: {@code ivec3} origin + {@code float} fade-in (like vanilla's
 *                             {@code CHUNK_DATA_INSTANCED})
 */
public record TerrainFormatInfo(String id, int vertexBytes, VertexFormat vertexFormat, Identifier glslInclude, boolean instancedSectionData) {
}
