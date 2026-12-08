package no.chloride.ui;

import com.google.common.collect.ImmutableList;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.OptionsList;
import net.minecraft.client.gui.components.ResettableOptionWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.client.gui.screens.options.UnsupportedGraphicsWarningScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.GpuWarnlistManager;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import no.chloride.ChlorideMod;
import no.chloride.config.ChlorideConfig;
import org.jspecify.annotations.Nullable;

/**
 * Base of every Chloride settings screen: rows of vanilla widgets laid out by {@link ChlorideLayout} (two columns,
 * full-width rows, Done in the middle at the bottom, the version texts in the corners), or vanilla's scrolling
 * {@link OptionsList} when the window is too small. Each button has a tooltip (docs/03 kap. 6) and is kept in step
 * with the setting it shows, so a change made elsewhere (a graphics preset, All ON, Reset, F11) shows up at once.
 *
 * <p>Vanilla settings are vanilla's own {@link OptionInstance}s (saved in {@code options.txt}); Chloride settings are
 * {@link OptionInstance}s made here that write straight to {@link ChlorideConfig#get()} (saved in
 * {@code config/chloride.json} by Done/Esc).
 */
public abstract class ChlorideOptionsScreen extends OptionsSubScreen implements SettingsScreen {
	private static final Duration TOOLTIP_DELAY = Duration.ofMillis(500);

	private final List<Row> rows = new ArrayList<>();
	private final List<Entry> entries = new ArrayList<>();
	private final GpuWarnlistManager gpuWarnlist;
	private @Nullable ChlorideLayout geometry;
	private @Nullable Button done;
	private Component leftText = Component.empty();
	private Component rightText = Component.empty();

	protected ChlorideOptionsScreen(Screen lastScreen, Component title) {
		super(lastScreen, Minecraft.getInstance().options, title);
		this.gpuWarnlist = Minecraft.getInstance().getGpuWarnlistManager();
	}

	/** Adds this screen's rows with {@link #row} and {@link #full}. Called on every (re)build. */
	protected abstract void addRows();

	// ------------------------------------------------------------------ rows and entries

	protected final void row(Entry left, @Nullable Entry right) {
		rows.add(new Row(left, right, false));
	}

	protected final void full(Entry entry) {
		rows.add(new Row(entry, null, true));
	}

	/** A vanilla option; tooltip {@code chloride.vanilla.<id>.tooltip}. */
	protected final Entry vanilla(String id, OptionInstance<?> option) {
		return new Entry("vanilla." + id, "chloride.vanilla." + id + ".tooltip", option, null, null);
	}

	/** An option made here whose truth lives elsewhere ({@code source}); tooltip {@code chloride.vanilla.<id>.tooltip}. */
	protected final Entry derived(String id, OptionInstance<?> option, Supplier<?> source) {
		return new Entry("vanilla." + id, "chloride.vanilla." + id + ".tooltip", option, source, null);
	}

	/** A Chloride setting ({@link ChlorideOptions}); tooltip {@code chloride.option.<path>.tooltip}. */
	protected final Entry setting(ChlorideOptions.Setting<?> s) {
		return new Entry(s.path(), "chloride.option." + s.path() + ".tooltip", s.option(), s.source(), null);
	}

	/** A plain button {@code chloride.button.<name>} with tooltip {@code chloride.button.<name>.tooltip}. */
	protected final Entry button(String name, Button.OnPress press) {
		return new Entry("button." + name, "chloride.button." + name + ".tooltip", null, null,
				(x, y, w) -> Button.builder(Component.translatable("chloride.button." + name), press).bounds(x, y, w, ChlorideLayout.BUTTON_HEIGHT).build());
	}

	/** Opens a sub-screen made from this one. */
	protected final Button.OnPress open(Function<Screen, Screen> child) {
		return b -> minecraft.gui.setScreen(child.apply(this));
	}

	@FunctionalInterface
	protected interface WidgetFactory {
		AbstractWidget create(int x, int y, int width);
	}

	/** One button on the screen and what it is bound to. */
	public final class Entry {
		private final String id;
		private final String tooltipKey;
		private final @Nullable OptionInstance<?> option;
		private final @Nullable Supplier<?> source;
		private final @Nullable WidgetFactory factory;
		private BooleanSupplier active = () -> true;
		private @Nullable String inactiveReason;
		private @Nullable Supplier<Component> tooltipOverride;
		private @Nullable AbstractWidget widget;
		private @Nullable Object lastSeen;
		private @Nullable Component shownTooltip;
		private @Nullable Tooltip shownTip;

		private Entry(String id, String tooltipKey, @Nullable OptionInstance<?> option, @Nullable Supplier<?> source, @Nullable WidgetFactory factory) {
			this.id = id;
			this.tooltipKey = tooltipKey;
			this.option = option;
			this.source = source;
			this.factory = factory;
		}

		/** Greyed out while {@code condition} is false; the tooltip then gets the line {@code reasonKey} (may be null). */
		public Entry activeWhen(BooleanSupplier condition, @Nullable String reasonKey) {
			this.active = condition;
			this.inactiveReason = reasonKey;
			return this;
		}

		/** Shown but not usable yet in this version (docs/03 kap. 2). */
		public Entry unavailable() {
			return activeWhen(() -> false, "chloride.option.unavailable");
		}

		/** Replaces the tooltip text (key-based by default). */
		public Entry tooltip(Supplier<Component> text) {
			this.tooltipOverride = text;
			return this;
		}

		/** {@code quality.betterGrass}, {@code vanilla.graphics}, {@code button.shaders} ... */
		public String id() {
			return id;
		}

		public @Nullable AbstractWidget widget() {
			return widget;
		}

		public @Nullable OptionInstance<?> option() {
			return option;
		}

		/** The tooltip text shown now (also when tooltips are switched off), for tests. */
		public Component tooltipText() {
			Component main = tooltipOverride != null ? tooltipOverride.get() : Component.translatable(tooltipKey);
			if (!active.getAsBoolean() && inactiveReason != null) {
				return Component.empty().append(main).append(CommonComponents.NEW_LINE)
						.append(Component.translatable(inactiveReason).withStyle(ChatFormatting.GRAY));
			}
			return main;
		}

		private AbstractWidget build(Options options, int x, int y, int width) {
			AbstractWidget w = factory != null ? factory.create(x, y, width) : Objects.requireNonNull(option).createButton(options, x, y, width);
			w.setTooltipDelay(TOOLTIP_DELAY);
			this.widget = w;
			this.lastSeen = option != null ? option.get() : null;
			this.shownTooltip = null;
			this.shownTip = null;
			return w;
		}

		@SuppressWarnings("unchecked")
		private void refresh(boolean tooltips) {
			AbstractWidget w = widget;
			if (w == null) {
				return;
			}
			w.active = active.getAsBoolean();
			if (option != null) {
				if (source != null) {
					Object truth = source.get();
					if (!Objects.equals(truth, option.get())) {
						((OptionInstance<Object>) option).set(truth);
					}
				}
				Object now = option.get();
				if (!Objects.equals(now, lastSeen)) {
					lastSeen = now;
					if (w instanceof ResettableOptionWidget r) {
						r.resetValue();
					}
				}
			}
			// vanilla's widgets put their own tooltip back on every value change, so ours is set every time
			Component tip = tooltips ? tooltipText() : null;
			if (!Objects.equals(tip, shownTooltip) || (tip != null && shownTip == null)) {
				shownTooltip = tip;
				shownTip = tip == null ? null : Tooltip.create(tip);
			}
			w.setTooltip(shownTip);
		}

		private void applyUnsaved() {
			if (widget instanceof OptionInstance.OptionInstanceSliderButton<?> slider) {
				slider.applyUnsavedValue();
			}
		}
	}

	private record Row(Entry left, @Nullable Entry right, boolean full) {
	}

	// ------------------------------------------------------------------ building

	@Override
	protected final void addOptions() {
		// not used: init() builds the screen itself
	}

	@Override
	protected void init() {
		rows.clear();
		entries.clear();
		layout.removeChildren();
		list = null;
		done = null;
		addRows();
		leftText = Component.translatable("chloride.version", ChlorideMod.version());
		rightText = Component.translatable("chloride.minecraft_version", SharedConstants.getCurrentVersion().name());
		ChlorideLayout g = ChlorideLayout.compute(width, height, rows.size(), font.width(leftText), font.width(rightText));
		geometry = g;
		if (g.listMode()) {
			initList();
		} else {
			initGrid(g);
		}
		refreshEntries();
	}

	private void initGrid(ChlorideLayout g) {
		for (int r = 0; r < rows.size(); r++) {
			Row row = rows.get(r);
			int y = g.rowY(r);
			if (row.full()) {
				addRenderableWidget(place(row.left(), g.columnX(0), y, ChlorideLayout.BLOCK_WIDTH));
			} else {
				addRenderableWidget(place(row.left(), g.columnX(0), y, ChlorideLayout.COLUMN_WIDTH));
				if (row.right() != null) {
					addRenderableWidget(place(row.right(), g.columnX(1), y, ChlorideLayout.COLUMN_WIDTH));
				}
			}
		}
		done = addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, b -> onClose())
				.bounds(g.doneX, g.doneY, g.doneWidth, ChlorideLayout.BUTTON_HEIGHT).build());
	}

	private void initList() {
		layout.addTitleHeader(title, font);
		OptionsList l = layout.addToContents(new OptionsList(minecraft, width, this));
		list = l;
		boolean single = width < 320;
		for (Row row : rows) {
			if (row.full()) {
				l.addBig(place(row.left(), 0, 0, ChlorideLayout.BLOCK_WIDTH));
			} else if (single) {
				l.addBig(place(row.left(), 0, 0, ChlorideLayout.COLUMN_WIDTH));
				if (row.right() != null) {
					l.addBig(place(row.right(), 0, 0, ChlorideLayout.COLUMN_WIDTH));
				}
			} else {
				AbstractWidget left = place(row.left(), 0, 0, ChlorideLayout.COLUMN_WIDTH);
				AbstractWidget right = row.right() == null ? null : place(row.right(), 0, 0, ChlorideLayout.COLUMN_WIDTH);
				l.addSmall(left, right);
			}
		}
		done = layout.addToFooter(Button.builder(CommonComponents.GUI_DONE, b -> onClose()).width(200).build());
		layout.visitWidgets(w -> addRenderableWidget(w));
		super.repositionElements();
	}

	private AbstractWidget place(Entry e, int x, int y, int width) {
		entries.add(e);
		return e.build(options, x, y, width);
	}

	@Override
	protected void repositionElements() {
		// window or GUI scale changed: the layout (and maybe the mode) changes with it
		applyUnsaved();
		rebuildWidgets();
	}

	// ------------------------------------------------------------------ keeping buttons in step

	private void refreshEntries() {
		boolean tooltips = ChlorideConfig.get().ui.showTooltips;
		for (Entry e : entries) {
			e.refresh(tooltips);
		}
	}

	@Override
	public void tick() {
		super.tick();
		refreshEntries();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		boolean handled = super.mouseClicked(event, doubleClick);
		if (handled) {
			refreshEntries();
			checkGpuWarning();
		}
		return handled;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		boolean handled = super.keyPressed(event);
		if (handled && minecraft.gui.screen() == this) {
			refreshEntries();
		}
		return handled;
	}

	/** Vanilla's options call this after an automatic change (graphics preset → Custom). */
	@Override
	public void resetOption(OptionInstance<?> option) {
		super.resetOption(option);
		for (Entry e : entries) {
			if (e.option == option && e.widget instanceof ResettableOptionWidget r) {
				r.resetValue();
				e.lastSeen = option.get();
			}
		}
	}

	/** Fabulous! / Improved Transparency on a GPU vanilla warns about: vanilla's own warning, as on vanilla's screen. */
	private void checkGpuWarning() {
		if (!gpuWarnlist.isShowingWarning()) {
			return;
		}
		List<Component> message = new ArrayList<>();
		Component it = Component.translatable("options.improvedTransparency").withStyle(ChatFormatting.ITALIC);
		message.add(Component.translatable("options.graphics.warning.message", it, it));
		message.add(CommonComponents.NEW_LINE);
		for (String[] w : new String[][] {
				{"options.graphics.warning.renderer", gpuWarnlist.getRendererWarnings()},
				{"options.graphics.warning.vendor", gpuWarnlist.getVendorWarnings()},
				{"options.graphics.warning.version", gpuWarnlist.getVersionWarnings()}}) {
			if (w[1] != null) {
				message.add(CommonComponents.NEW_LINE);
				message.add(Component.translatable(w[0], w[1]).withStyle(ChatFormatting.GRAY));
			}
		}
		minecraft.gui.setScreen(new UnsupportedGraphicsWarningScreen(
				Component.translatable("options.graphics.warning.title").withStyle(ChatFormatting.RED), message,
				ImmutableList.of(
						new UnsupportedGraphicsWarningScreen.ButtonOption(Component.translatable("options.graphics.warning.accept"), b -> {
							options.improvedTransparency().set(true);
							gpuWarnlist.dismissWarning();
							minecraft.gui.setScreen(this);
						}),
						new UnsupportedGraphicsWarningScreen.ButtonOption(Component.translatable("options.graphics.warning.cancel"), b -> {
							gpuWarnlist.dismissWarning();
							options.improvedTransparency().set(false);
							minecraft.gui.setScreen(this);
						}))) {
			// vanilla's constructor is protected; an anonymous sub-class is the public way in
		});
	}

	// ------------------------------------------------------------------ closing

	private void applyUnsaved() {
		for (Entry e : entries) {
			e.applyUnsaved();
		}
	}

	/** Done and Esc: apply, save both files, back to the previous screen (docs/03 kap. 7). */
	@Override
	public void onClose() {
		applyUnsaved();
		ChlorideConfig.save();
		options.save();
		beforeLeaving();
		minecraft.gui.setScreen(lastScreen);
	}

	/** Extra work of a screen when Done/Esc leaves it, before the previous screen is shown. */
	protected void beforeLeaving() {
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float a) {
		super.extractRenderState(graphics, mouseX, mouseY, a);
		ChlorideLayout g = geometry;
		if (g == null || g.listMode()) {
			return;
		}
		graphics.centeredText(font, title, width / 2, g.titleY, 0xFFFFFFFF);
		boolean safe = ChlorideConfig.safeModeActive();
		Component safeText = Component.translatable("chloride.safe_mode.active");
		if (safe && g.roomy) {
			graphics.centeredText(font, safeText, width / 2, 22, ChlorideLayout.SAFE_MODE_COLOR);
		}
		graphics.text(font, leftText, 2, g.versionY(), safe && !g.roomy ? ChlorideLayout.SAFE_MODE_COLOR : ChlorideLayout.VERSION_COLOR);
		graphics.text(font, rightText, g.rightTextX(), g.versionY(), ChlorideLayout.VERSION_COLOR);
		if (safe && !g.roomy && mouseX >= 2 && mouseX < 2 + g.leftTextWidth && mouseY >= g.versionY() && mouseY < g.versionY() + 9) {
			graphics.setTooltipForNextFrame(safeText, mouseX, mouseY);
		}
	}

	// ------------------------------------------------------------------ for tests

	/** The layout in use (null before the first init). */
	public @Nullable ChlorideLayout geometry() {
		return geometry;
	}

	/** Every bound button, in row order. */
	public List<Entry> entries() {
		return Collections.unmodifiableList(entries);
	}

	public @Nullable Entry entry(String id) {
		for (Entry e : entries) {
			if (e.id.equals(id)) {
				return e;
			}
		}
		return null;
	}

	public @Nullable Button doneButton() {
		return done;
	}

	public int rowCount() {
		return rows.size();
	}
}
