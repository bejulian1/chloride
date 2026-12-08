package no.chloride.anim;

import java.util.Locale;
import net.minecraft.resources.Identifier;
import no.chloride.config.ChlorideConfig;

/**
 * The five texture groups of the Animations screen. A sprite belongs to one group by its name; a group switched off
 * freezes its sprites on the frame they show (the logical clock keeps running, so they resume in phase).
 */
public enum AnimGroup {
	WATER,
	LAVA,
	FIRE,
	PORTAL,
	OTHER;

	/** Group of an animated sprite, from its texture name ({@code minecraft:block/water_still} → WATER). */
	public static AnimGroup of(Identifier name) {
		String path = name.getPath().toLowerCase(Locale.ROOT);
		int slash = path.lastIndexOf('/');
		String file = slash >= 0 ? path.substring(slash + 1) : path;
		if (file.contains("water")) {
			return WATER;
		}
		if (file.contains("lava")) {
			return LAVA;
		}
		if (file.contains("portal")) {
			return PORTAL;
		}
		if (file.contains("fire")) {
			return FIRE; // fire_0/1, soul_fire_*, campfire_fire, campfire_log_lit ...
		}
		return OTHER;
	}

	/** Is this group switched on in the settings? */
	public boolean enabled(ChlorideConfig.Animations a) {
		return switch (this) {
			case WATER -> a.water;
			case LAVA -> a.lava;
			case FIRE -> a.fire;
			case PORTAL -> a.portal;
			case OTHER -> a.otherTextures;
		};
	}

	/** Bit mask of the groups switched off ({@code 1 << ordinal}); 0 = every group animates. */
	public static int disabledMask(ChlorideConfig.Animations a) {
		int mask = 0;
		for (AnimGroup g : VALUES) {
			if (!g.enabled(a)) {
				mask |= 1 << g.ordinal();
			}
		}
		return mask;
	}

	static final AnimGroup[] VALUES = values();
}
