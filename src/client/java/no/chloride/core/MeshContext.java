package no.chloride.core;

/** Per-thread state of a {@link SectionMesher}. */
public interface MeshContext extends AutoCloseable {
	@Override
	void close();
}
