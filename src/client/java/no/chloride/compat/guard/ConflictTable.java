package no.chloride.compat.guard;

import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/** Total renderer replacements. Detection only needs Fabric metadata and class resource names. */
public enum ConflictTable {
	SODIUM("sodium", "Sodium", "net/caffeinemc/mods/sodium/client/SodiumClientMod.class"),
	VULKANMOD("vulkanmod", "VulkanMod", "net/vulkanmod/Initializer.class"),
	NVIDIUM("nvidium", "Nvidium", "me/cortex/nvidium/Nvidium.class"),
	CANVAS("canvas", "Canvas", "grondag/canvas/CanvasMod.class");

	public final String id;
	public final String displayName;
	public final String marker;

	ConflictTable(String id, String displayName, String marker) {
		this.id = id;
		this.displayName = displayName;
		this.marker = marker;
	}

	public record Match(ConflictTable renderer, String evidence) {
		public String reason() {
			return renderer.displayName + " (" + evidence + ")";
		}
	}

	public static @Nullable Match detect(Predicate<String> modLoaded, Predicate<String> resourcePresent) {
		for (ConflictTable renderer : values()) {
			if (modLoaded.test(renderer.id)) {
				return new Match(renderer, renderer.id);
			}
		}
		for (ConflictTable renderer : values()) {
			if (resourcePresent.test(renderer.marker)) {
				return new Match(renderer, renderer.marker);
			}
		}
		return null;
	}
}
