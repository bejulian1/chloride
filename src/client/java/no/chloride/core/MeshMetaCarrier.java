package no.chloride.core;

import org.jspecify.annotations.Nullable;

/**
 * Implemented by core's mixins on {@code SectionCompiler.Results} and {@code CompiledSectionMesh}: carries the
 * {@link MeshMeta} of a Chloride-built section from the build to {@link SectionEvents.Listener#onMeshPublished}. The mesh
 * module casts {@code Results} to this and sets the meta; core copies it into the compiled mesh.
 */
public interface MeshMetaCarrier {
	@Nullable MeshMeta chloride$meshMeta();

	void chloride$setMeshMeta(@Nullable MeshMeta meta);
}
