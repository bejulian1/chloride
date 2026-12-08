package no.chloride.anim;

import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.TerrainParticle;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.Chloride;
import no.chloride.core.Feature;

/**
 * The four particle groups of the Animations screen (Smoke, Rain Splash, Explosions, Other Particles). A group switched
 * off stops new particles of that group from being created; particles already alive finish normally.
 */
public final class ParticleGroups {
	public enum Group {
		SMOKE,
		RAIN_SPLASH,
		EXPLOSIONS,
		PARTICLES
	}

	private static final long[] BLOCKED = new long[Group.values().length];

	private ParticleGroups() {
	}

	public static Group of(ParticleType<?> type) {
		if (type == ParticleTypes.SMOKE || type == ParticleTypes.LARGE_SMOKE || type == ParticleTypes.WHITE_SMOKE
				|| type == ParticleTypes.CAMPFIRE_COSY_SMOKE || type == ParticleTypes.CAMPFIRE_SIGNAL_SMOKE) {
			return Group.SMOKE;
		}
		if (type == ParticleTypes.RAIN) {
			return Group.RAIN_SPLASH;
		}
		if (type == ParticleTypes.EXPLOSION || type == ParticleTypes.EXPLOSION_EMITTER || type == ParticleTypes.FLASH) {
			return Group.EXPLOSIONS;
		}
		return Group.PARTICLES;
	}

	private static boolean enabled(Group g, ChlorideConfig.Animations a) {
		return switch (g) {
			case SMOKE -> a.smoke;
			case RAIN_SPLASH -> a.rainSplash;
			case EXPLOSIONS -> a.explosions;
			case PARTICLES -> a.particles;
		};
	}

	/** May a particle of this kind be created now? Render thread (particle engine). */
	public static boolean allows(ParticleOptions options) {
		ChlorideConfig.Animations a = ChlorideConfig.get().animations;
		if (a.smoke && a.rainSplash && a.explosions && a.particles) {
			return true;
		}
		if (!Chloride.features().on(Feature.DETAILS)) {
			return true;
		}
		Group g = of(options.getType());
		if (enabled(g, a)) {
			return true;
		}
		BLOCKED[g.ordinal()]++;
		return false;
	}

	/** Particles added without going through {@code createParticle} (block breaking): only the block particles are known. */
	public static boolean allows(Particle particle) {
		if (!(particle instanceof TerrainParticle)) {
			return true;
		}
		ChlorideConfig.Animations a = ChlorideConfig.get().animations;
		if (a.particles || !Chloride.features().on(Feature.DETAILS)) {
			return true;
		}
		BLOCKED[Group.PARTICLES.ordinal()]++;
		return false;
	}

	/** How many particles of a group were not created (tests, F3). */
	public static long blocked(Group g) {
		return BLOCKED[g.ordinal()];
	}
}
