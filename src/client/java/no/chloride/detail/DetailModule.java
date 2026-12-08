package no.chloride.detail;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import no.chloride.core.Chloride;
import no.chloride.core.ChlorideModule;
import no.chloride.core.FrameHooks;
import no.chloride.core.ModuleContext;
import org.jspecify.annotations.Nullable;

/**
 * Module A5 (detail): the switches of the Details, Quality (Clear Water) and Other screens that vanilla has no option
 * for ({@link Details}), and the Show FPS overlay ({@link FpsHud}).
 *
 * <p>Hooks ({@code chloride.detail.mixins.json}): {@code SkyRenderer} (sky, sun and moon, stars), {@code FogRenderer} and
 * {@code WaterFogEnvironment} (fog, fog start, clear water), {@code CloudRenderer} (height), {@code WeatherEffectRenderer}
 * (rain and snow), {@code CapeLayer}, {@code Biome} (swamp colours), {@code ItemEntityRenderer} (dropped items) and
 * {@code MinecraftServer} (autosave). Held item names and the FPS line go through Fabric's HUD element registry.
 */
public final class DetailModule implements ChlorideModule {
	public static final Identifier FPS_ELEMENT = Identifier.fromNamespaceAndPath("chloride", "fps");

	private static @Nullable FpsHud fps;
	private static @Nullable Boolean lastPlainSwamps;

	@Override
	public void init(ModuleContext ctx) {
		FpsHud hud = new FpsHud();
		fps = hud;
		ctx.frameHooks().addListener(hud);
		HudElementRegistry.addLast(FPS_ELEMENT, hud);
		HudElementRegistry.replaceElement(VanillaHudElements.HELD_ITEM_TOOLTIP, DetailModule::heldItemName);
		ctx.frameHooks().addListener(new FrameHooks.Listener() {
			@Override
			public void clientTick() {
				watchSwampColors();
			}
		});
	}

	private static HudElement heldItemName(HudElement vanilla) {
		return (graphics, deltaTracker) -> {
			if (!Details.hideHeldItemName()) {
				vanilla.extractRenderState(graphics, deltaTracker);
			}
		};
	}

	/** Swamp colours are baked into chunk meshes: a change rebuilds the loaded chunks once. */
	private static void watchSwampColors() {
		boolean plain = Details.plainSwamps();
		Boolean last = lastPlainSwamps;
		lastPlainSwamps = plain;
		if (last != null && last != plain && Minecraft.getInstance().level != null) {
			Details.count(Details.Hook.SWAMP_COLORS);
			Chloride.rebuilds().all();
		}
	}

	// ------------------------------------------------------------------ inspection (tests)

	/** The FPS line shown last, or null. */
	public static @Nullable String fpsText() {
		FpsHud h = fps;
		return h == null ? null : h.lastText();
	}

	/** The 1 % low on the FPS line shown last (-1 = no frames yet). */
	public static int fpsLow() {
		FpsHud h = fps;
		return h == null ? -1 : h.lastLow();
	}

	/** Frame times recorded so far (up to the ring size). */
	public static int fpsFrames() {
		FpsHud h = fps;
		return h == null ? 0 : h.frames();
	}

	/** The 1 % low formula used by the overlay, for tests. */
	public static int onePercentLow(long[] frameNanos, int n) {
		return FpsHud.onePercentLow(frameNanos, n);
	}

	/** The overlay text for given numbers, for tests. */
	public static String formatFps(int fps, int low) {
		return FpsHud.format(fps, low);
	}
}
