// Chloride terrain vertex format "block28" (phase 1) – the vertex inputs of a terrain draw, and how to decode them.
//
// For a shader loader's terrain programs: include this file in the vertex shader instead of declaring the inputs by
// hand, and read the vertex only through the chl_* functions. A later Chloride format (ChlorideApi.terrainFormat())
// ships another version of this file with the same functions, so a program written against them keeps working.
//
// block28 is vanilla's BLOCK format, 28 bytes per vertex:
//   offset  0  vec3   Position   section-local blocks (0 .. 16, a little outside for some models)
//   offset 12  vec4   Color      RGBA8, normalised
//   offset 16  vec2   UV0        block atlas, 0 .. 1
//   offset 24  ivec2  UV2        light: x = block light, y = sky light, each 0 .. 240
//
// Per section (one instance per indirect command; in the non-multi-draw pipelines the same two values come from the
// ChunkSection uniform block instead):
//   ivec3  ChunkPosition     the section's smallest corner in blocks
//   float  ChunkVisibility   fade-in, 0 .. 1
//
// chl_position() reads CameraBlockPos and CameraOffset from Minecraft's Globals uniform block. In the main terrain
// passes Minecraft has bound it. In a pass of your own (ShadowTerrain.draw) Chloride binds Minecraft's Globals for you
// when the pass has none; a Globals you bound yourself before the call is left alone. The section data of a
// ShadowTerrain.draw has ChunkVisibility = 1 (no fade-in) for every section.
//
// Define CHL_TERRAIN_SEPARATE_DRAWS before including when the program is used without multi-draw indirect
// (TerrainPass.multiDraw() == false).
#ifndef CHLORIDE_TERRAIN_VERTEX_GLSL
#define CHLORIDE_TERRAIN_VERTEX_GLSL

#define CHL_TERRAIN_FORMAT_BLOCK28 1
#define CHL_TERRAIN_VERTEX_BYTES 28

#include <minecraft:globals.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec4 Color;
layout(location = 2) in vec2 UV0;
layout(location = 3) in ivec2 UV2;

#ifdef CHL_TERRAIN_SEPARATE_DRAWS
    #include <minecraft:chunksection.glsl>
#else
layout(location = 4) in ivec3 ChunkPosition;
layout(location = 5) in float ChunkVisibility;
#endif

// The vertex inside its section, in blocks.
vec3 chl_local_position() {
    return Position;
}

// The section's smallest corner, in world blocks.
ivec3 chl_section_origin() {
    return ChunkPosition;
}

// The vertex relative to the camera, in blocks: what vanilla multiplies by ModelViewMat and ProjMat.
vec3 chl_position() {
    return Position + vec3(ChunkPosition - CameraBlockPos) + CameraOffset;
}

// The vertex in world blocks. Loses precision far from the origin – prefer chl_position() where it does.
vec3 chl_world_position() {
    return Position + vec3(ChunkPosition);
}

// Tint and baked shade, alpha included.
vec4 chl_color() {
    return Color;
}

// Block atlas coordinate.
vec2 chl_uv() {
    return UV0;
}

// Raw light as vanilla's sample_lightmap() takes it: x = block, y = sky, 0 .. 240.
ivec2 chl_light() {
    return UV2;
}

// Block and sky light as 0 .. 1.
vec2 chl_light_levels() {
    return clamp(vec2(UV2) / 240.0, 0.0, 1.0);
}

// The section's fade-in as vanilla applies it: full within 16 blocks of the camera, ChunkVisibility beyond 32.
float chl_fade() {
    float dist = length(chl_position());
    return mix(1.0, ChunkVisibility, clamp((dist - 16.0) / 16.0, 0.0, 1.0));
}

#endif
