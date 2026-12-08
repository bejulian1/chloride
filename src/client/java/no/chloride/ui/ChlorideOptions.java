package no.chloride.ui;

import com.mojang.serialization.Codec;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;
import no.chloride.config.ChlorideConfig;

/**
 * Chloride's own settings as vanilla {@link OptionInstance}s, so they get vanilla's {@code CycleButton} and slider widgets.
 * Cycle buttons get the value only (vanilla's {@code CycleButton} puts the name in front itself); sliders get
 * "Name: value". Each one reads and writes {@link ChlorideConfig#get()} (looked up on every use, so Reset – which replaces the config
 * object – is followed). A geometry setting also asks {@link UiRebuilds} for one chunk rebuild when the screens close.
 */
public final class ChlorideOptions {
	private ChlorideOptions() {
	}

	/** One setting: its JSON path ({@code quality.betterGrass}), the option the widget edits and the value in the config. */
	public record Setting<T>(String path, OptionInstance<T> option, Supplier<T> source) {
	}

	/** ON / OFF with Chloride's own words. */
	public static Setting<Boolean> bool(String path, Function<ChlorideConfig, Boolean> get, BiConsumer<ChlorideConfig, Boolean> set, boolean geometry) {
		Supplier<Boolean> source = () -> get.apply(ChlorideConfig.get());
		OptionInstance<Boolean> o = new OptionInstance<>("chloride.option." + path, OptionInstance.noTooltip(),
				(cap, v) -> onOff(v), OptionInstance.BOOLEAN_VALUES, source.get(),
				writer(get, set, geometry));
		return new Setting<>(path, o, source);
	}

	/** A cycle through {@code values} in order. */
	@SafeVarargs
	public static <E> Setting<E> choice(String path, Function<E, Component> label, Function<ChlorideConfig, E> get, BiConsumer<ChlorideConfig, E> set,
			boolean geometry, E... values) {
		List<E> list = Arrays.asList(values);
		Supplier<E> source = () -> get.apply(ChlorideConfig.get());
		Codec<E> codec = Codec.INT.xmap(list::get, list::indexOf);
		OptionInstance<E> o = new OptionInstance<>("chloride.option." + path, OptionInstance.noTooltip(),
				(cap, v) -> label.apply(v), new OptionInstance.Enum<>(list, codec), source.get(),
				writer(get, set, geometry));
		return new Setting<>(path, o, source);
	}

	/** A slider over {@code min..max}. */
	public static Setting<Integer> slider(String path, int min, int max, Function<Integer, Component> label, Function<ChlorideConfig, Integer> get,
			BiConsumer<ChlorideConfig, Integer> set, boolean geometry) {
		Supplier<Integer> source = () -> Math.max(min, Math.min(max, get.apply(ChlorideConfig.get())));
		OptionInstance<Integer> o = new OptionInstance<>("chloride.option." + path, OptionInstance.noTooltip(),
				(cap, v) -> Options.genericValueLabel(cap, label.apply(v)), new OptionInstance.IntRange(min, max), source.get(),
				writer(get, set, geometry));
		return new Setting<>(path, o, source);
	}

	/** A slider over fixed steps; a value from the file between two steps is shown at the nearest one. */
	public static Setting<Integer> steps(String path, List<Integer> steps, Function<Integer, Component> label, Function<ChlorideConfig, Integer> get,
			BiConsumer<ChlorideConfig, Integer> set) {
		Supplier<Integer> source = () -> nearest(steps, get.apply(ChlorideConfig.get()));
		OptionInstance<Integer> o = new OptionInstance<>("chloride.option." + path, OptionInstance.noTooltip(),
				(cap, v) -> Options.genericValueLabel(cap, label.apply(v)), new OptionInstance.SliderableEnum<>(steps, Codec.INT), source.get(),
				writer(get, set, false));
		return new Setting<>(path, o, source);
	}

	private static <T> OptionInstance.ValueUpdateListener<T> writer(Function<ChlorideConfig, T> get, BiConsumer<ChlorideConfig, T> set, boolean geometry) {
		return v -> {
			ChlorideConfig c = ChlorideConfig.get();
			if (!Objects.equals(get.apply(c), v)) {
				set.accept(c, v);
				if (geometry) {
					UiRebuilds.request();
				}
			}
		};
	}

	static int nearest(List<Integer> steps, int value) {
		int best = steps.getFirst();
		for (int s : steps) {
			if (Math.abs(s - value) < Math.abs(best - value)) {
				best = s;
			}
		}
		return best;
	}

	// ------------------------------------------------------------------ value words

	public static Component onOff(boolean on) {
		return Component.translatable(on ? "chloride.value.on" : "chloride.value.off");
	}

	public static Component mode(ChlorideConfig.Mode m) {
		return Component.translatable(switch (m) {
			case OFF -> "chloride.value.off";
			case FAST -> "chloride.value.fast";
			case FANCY -> "chloride.value.fancy";
		});
	}

	public static Component mipmapType(ChlorideConfig.MipmapType m) {
		return Component.translatable(switch (m) {
			case NEAREST -> "chloride.value.nearest";
			case BILINEAR -> "chloride.value.bilinear";
			case TRILINEAR -> "chloride.value.trilinear";
		});
	}

	public static Component quality2(ChlorideConfig.Quality2 q) {
		return Component.translatable(q == ChlorideConfig.Quality2.FAST ? "chloride.value.fast" : "chloride.value.fancy");
	}

	public static Component percent(int v) {
		return Component.translatable("chloride.value.percent", v);
	}

	public static Component signedBlocks(int v) {
		return Component.translatable("chloride.value.blocks", v > 0 ? "+" + v : Integer.toString(v));
	}

	public static Component duration(int seconds) {
		return seconds < 60 ? Component.translatable("chloride.value.seconds", seconds)
				: Component.translatable("chloride.value.minutes", seconds / 60);
	}
}
