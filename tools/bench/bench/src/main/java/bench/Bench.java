package bench;

import com.mojang.blaze3d.systems.RenderSystem;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Chloride phase 0B baseline harness. Driven from the head of every frame ({@code Minecraft.runTick}); measures the real frame
 * loop (not the one-frame-per-tick loop of the client GameTest API). Mode {@code prepare} makes the seeded world and the scenes
 * once; mode {@code bench} opens a copy of that world and runs the measuring plan.
 */
public final class Bench implements ClientModInitializer {
	static final Logger LOG = LoggerFactory.getLogger("chloridebench");
	static final String MODE = System.getProperty("bench.mode", "bench");
	static final String CONFIG = System.getProperty("bench.config", "vanilla");
	static final String RUN = System.getProperty("bench.run", "r0");
	static final String PLAN = System.getProperty("bench.plan", "full");
	static final Path OUT = Path.of(System.getProperty("bench.out", "/tmp/chloride-f2-bench/out"));
	static final String WORLD = "chloridebench";
	static final double FLY_SPEED = 30.0;   // blocks per second

	interface Step {
		default void start(long now) {}

		/** @return true when the step is finished */
		boolean tick(long now);
	}

	private static final ArrayDeque<Step> script = new ArrayDeque<>();
	private static Step current;
	private static int phase;   // 0 = wait for title, 1 = wait for world, 2 = script, 3 = done
	private static long phaseStart;
	private static final long bootStart = System.nanoTime();
	static Recorder recorder;
	/** Bench mode: leave swapchain acquire/blit/present out (see MinecraftMixin) and pace on a GPU fence instead. */
	public static volatile boolean noPresent;
	/** true: wait for this frame's own GPU work after submit (CPU and GPU in series; the wait is then the GPU's remaining time). */
	public static volatile boolean syncGpu;
	private static final com.sun.management.ThreadMXBean TMX = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

	// pan / fly state (render thread + client tick)
	private static double panDegPerSec;
	private static float panYaw0;
	private static long panStart;
	static volatile boolean flying;
	private static double flyX0, flyY, flyZ0, flyDx, flyDz;
	private static int flyTicks;

	@Override
	public void onInitializeClient() {
		LOG.info("[bench] mode={} config={} run={} plan={} out={}", MODE, CONFIG, RUN, PLAN, OUT);
	}

	// ------------------------------------------------------------------------------------------------ hooks

	public static void frame() {
		long now = System.nanoTime();
		Minecraft mc = Minecraft.getInstance();
		try {
			Recorder r = recorder;
			if (r != null) {
				r.onFrame(now);
			}
			Probe.uploadNsFrame = 0;
			if (panDegPerSec != 0 && mc.player != null) {
				float yaw = panYaw0 + (float) ((now - panStart) / 1e9 * panDegPerSec);
				mc.player.setYRot(yaw);
				mc.player.yRotO = yaw;
				mc.player.setYHeadRot(yaw);
			}
			drive(mc, now);
		} catch (Throwable t) {
			LOG.error("[bench] FAILED", t);
			note("FAILED " + t);
			noPresent = false;
			phase = 3;
			mc.stop();
		}
	}

	public static void clientTickEnd() {
		if (!flying) {
			return;
		}
		LocalPlayer p = Minecraft.getInstance().player;
		if (p == null) {
			return;
		}
		flyTicks++;
		double d = FLY_SPEED * flyTicks / 20.0;
		p.setPos(flyX0 + flyDx * d, flyY, flyZ0 + flyDz * d);
		p.setDeltaMovement(0, 0, 0);
	}

	private static void drive(Minecraft mc, long now) throws Exception {
		switch (phase) {
			case 0 -> {
				if (mc.isGameLoadFinished() && mc.gui.overlay() == null && mc.gui.screen() instanceof TitleScreen) {
					Files.createDirectories(OUT);
					applyOptions(mc, 12);
					var info = RenderSystem.getDevice().getDeviceInfo();
					note("device backend=" + info.backendName() + " gpu=" + info.name() + " vendor=" + info.vendorName() + " driver=" + info.driverInfo()
						+ " window=" + mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight());
					StringBuilder mods = new StringBuilder();
					for (String id : List.of("minecraft", "fabricloader", "fabric-api", "fabric-renderer-indigo", "sodium", "chloride", "claude_optimalisering", "claude_kvikksteg", "claude_skarpblikk", "claude_lyssnar", "chloridebench")) {
						mods.append(id).append('=').append(FabricLoader.getInstance().getModContainer(id)
							.map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("-")).append(' ');
					}
					note("mods " + mods + "total=" + FabricLoader.getInstance().getAllMods().size());
					StringBuilder props = new StringBuilder();
					for (String k : new java.util.TreeSet<>(System.getProperties().stringPropertyNames())) {
						if (k.startsWith("chloride.")) props.append(k).append('=').append(System.getProperty(k)).append(' ');
					}
					note("chlorideProps " + props + "jvm=" + ManagementFactory.getRuntimeMXBean().getInputArguments());
					if (!info.backendName().toLowerCase(Locale.ROOT).contains("vulkan") || !info.name().contains("RTX 2080")) {
						throw new IllegalStateException("not the RTX 2080 on Vulkan: " + info.backendName() + " / " + info.name());
					}
					if (MODE.equals("prepare")) {
						Prepare.createWorld(mc);
					} else {
						mc.createWorldOpenFlows().openWorld(WORLD, () -> note("openWorld cancelled"));
					}
					phase = 1;
					phaseStart = now;
				} else if (now - bootStart > 240e9) {
					throw new IllegalStateException("title screen not reached; screen=" + mc.gui.screen() + " overlay=" + mc.gui.overlay());
				}
			}
			case 1 -> {
				if (mc.level != null && mc.player != null && mc.gui.screen() == null && mc.getSingleplayerServer() != null) {
					note("world open after " + (now - phaseStart) / 1_000_000 + " ms");
					if (MODE.equals("prepare")) {
						Prepare.script(script);
					} else {
						benchScript(mc);
					}
					phase = 2;
				} else if (now - phaseStart > 300e9) {
					throw new IllegalStateException("world did not open; screen=" + mc.gui.screen());
				}
			}
			case 2 -> {
				if (current == null) {
					current = script.poll();
					if (current == null) {
						note("DONE");
						noPresent = false;
						phase = 3;
						mc.stop();
						return;
					}
					current.start(now);
				}
				if (current.tick(now)) {
					current = null;
				}
			}
			default -> {
			}
		}
	}

	static void applyOptions(Minecraft mc, int rd) {
		Options o = mc.options;
		o.renderDistance().set(rd);
		o.simulationDistance().set(8);
		o.fov().set(70);
		o.enableVsync().set(false);
		o.framerateLimit().set(260);
		o.inactivityFpsLimit().set(InactivityFpsLimit.MINIMIZED);
		o.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
		o.pauseOnLostFocus = false;
		o.guiScale().set(2);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	static synchronized void note(String line) {
		LOG.info("[bench] {}", line);
		try {
			Files.createDirectories(OUT);
			Files.writeString(OUT.resolve("log-" + CONFIG + "-" + RUN + ".txt"), System.currentTimeMillis() + " " + line + "\n",
				StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) {
			LOG.warn("[bench] note", e);
		}
	}

	static synchronized void result(String json) {
		try {
			Files.writeString(OUT.resolve("results-" + CONFIG + "-" + RUN + ".jsonl"), json + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
		} catch (IOException e) {
			LOG.warn("[bench] result", e);
		}
	}

	static void cmd(String... commands) {
		IntegratedServer s = Minecraft.getInstance().getSingleplayerServer();
		s.execute(() -> {
			for (String c : commands) {
				s.getCommands().performPrefixedCommand(s.createCommandSourceStack().withSuppressedOutput(), c);
			}
		});
	}

	static Step run(Runnable r) {
		return now -> {
			r.run();
			return true;
		};
	}

	static Step sleep(double seconds) {
		return new Step() {
			long t0;

			@Override
			public void start(long now) {
				t0 = now;
			}

			@Override
			public boolean tick(long now) {
				return now - t0 >= seconds * 1e9;
			}
		};
	}

	static Step until(String what, double maxSeconds, BooleanSupplier cond) {
		return new Step() {
			long t0;

			@Override
			public void start(long now) {
				t0 = now;
			}

			@Override
			public boolean tick(long now) {
				if (cond.getAsBoolean()) {
					return true;
				}
				if (now - t0 > maxSeconds * 1e9) {
					note("TIMEOUT waiting for " + what);
					return true;
				}
				return false;
			}
		};
	}

	/** CPU time (ns) per thread id of every live Java thread. */
	static Map<Long, long[]> threadSnapshot(Map<Long, String> names) {
		long[] ids = TMX.getAllThreadIds();
		long[] cpu = TMX.getThreadCpuTime(ids);
		long[] alloc = TMX.getThreadAllocatedBytes(ids);
		ThreadInfo[] infos = TMX.getThreadInfo(ids);
		Map<Long, long[]> m = new HashMap<>();
		for (int i = 0; i < ids.length; i++) {
			if (infos[i] != null && cpu[i] >= 0) {
				m.put(ids[i], new long[]{cpu[i], Math.max(0, alloc[i])});
				names.put(ids[i], infos[i].getThreadName());
			}
		}
		return m;
	}

	static String group(String threadName) {
		if (threadName.equals("Render thread") || threadName.equals("Server thread")) {
			return threadName;
		}
		return threadName.replaceAll("[0-9]+", "#");
	}

	/** CPU ns of everything except the render and the server thread since the snapshot. */
	static long backgroundCpu(Map<Long, long[]> before) {
		Map<Long, String> names = new HashMap<>();
		Map<Long, long[]> after = threadSnapshot(names);
		long sum = 0;
		for (var e : after.entrySet()) {
			String n = names.get(e.getKey());
			if (n.equals("Render thread") || n.equals("Server thread")) {
				continue;
			}
			long[] b = before.get(e.getKey());
			sum += e.getValue()[0] - (b == null ? 0 : b[0]);
		}
		return sum;
	}

	private static final com.sun.management.OperatingSystemMXBean OSMX =
		(com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();

	/** {total jiffies, busy jiffies} of the whole machine from /proc/stat. */
	static long[] procStat() {
		try {
			String[] f = Files.readAllLines(Path.of("/proc/stat")).get(0).trim().split("\\s+");
			long total = 0;
			for (int i = 1; i < f.length && i <= 8; i++) {
				total += Long.parseLong(f[i]);
			}
			long idle = Long.parseLong(f[4]) + Long.parseLong(f[5]);
			return new long[]{total, total - idle};
		} catch (Exception e) {
			return new long[]{0, 0};
		}
	}

	static long[] gc() {
		long n = 0, ms = 0;
		for (GarbageCollectorMXBean g : ManagementFactory.getGarbageCollectorMXBeans()) {
			n += Math.max(0, g.getCollectionCount());
			ms += Math.max(0, g.getCollectionTime());
		}
		return new long[]{n, ms};
	}

	/** Counts the client's loaded chunks and non-empty 16³ sections inside the render-distance square. */
	static int[] clientSections(Minecraft mc) {
		ClientLevel lv = mc.level;
		LocalPlayer p = mc.player;
		int rd = mc.options.getEffectiveRenderDistance();
		int cx = p.chunkPosition().x(), cz = p.chunkPosition().z();
		int chunks = 0, sections = 0;
		for (int x = cx - rd; x <= cx + rd; x++) {
			for (int z = cz - rd; z <= cz + rd; z++) {
				LevelChunk c = lv.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
				if (c == null || c.isEmpty()) {
					continue;
				}
				chunks++;
				for (LevelChunkSection s : c.getSections()) {
					if (!s.hasOnlyAir()) {
						sections++;
					}
				}
			}
		}
		return new int[]{chunks, sections};
	}

	/** Waits until the client's chunk count has stopped changing and the worker threads have gone quiet. */
	static Step settle(String what, double minSeconds, double maxSeconds) {
		return new Step() {
			long t0, windowStart, lastChange;
			int lastChunks = -1, quiet;
			Map<Long, long[]> snap;

			@Override
			public void start(long now) {
				t0 = windowStart = lastChange = now;
				snap = threadSnapshot(new HashMap<>());
			}

			@Override
			public boolean tick(long now) {
				if (now - windowStart < 500_000_000L) {
					return false;
				}
				Minecraft mc = Minecraft.getInstance();
				int chunks = mc.level.getChunkSource().getLoadedChunksCount();
				if (chunks != lastChunks) {
					lastChunks = chunks;
					lastChange = now;
				}
				long bg = backgroundCpu(snap);
				snap = threadSnapshot(new HashMap<>());
				double load = bg / (double) (now - windowStart);
				windowStart = now;
				quiet = load < 0.20 ? quiet + 1 : 0;
				boolean done = now - t0 >= minSeconds * 1e9 && now - lastChange >= 3e9 && quiet >= 4;
				if (done || now - t0 > maxSeconds * 1e9) {
					note((done ? "settled " : "SETTLE TIMEOUT ") + what + " after " + (now - t0) / 1_000_000 + " ms, client chunks=" + chunks
						+ " bgLoad=" + String.format(Locale.ROOT, "%.2f", load));
					return true;
				}
				return false;
			}
		};
	}

	/** Highest foreign load (cores) of the passes finished since the current unit started; which attempt of the unit is running. */
	static double lastForeign;
	static int attempt = 1;
	static final double MAX_FOREIGN = Double.parseDouble(System.getProperty("bench.maxForeign", "7.5"));
	static final double CALM_WAIT = Double.parseDouble(System.getProperty("bench.calmWait", "90"));
	static final int TRIES = Integer.getInteger("bench.tries", 3);
	static final double CALM_LIMIT = Double.parseDouble(System.getProperty("bench.calmLimit", "6"));

	/** Waits (at most {@code maxSeconds}) until other processes have used less than one core for three one-second windows in a row. */
	static Step calm(double maxSeconds) {
		return new Step() {
			long t0, windowStart, cpu0;
			long[] stat0;
			int quiet;

			@Override
			public void start(long now) {
				t0 = windowStart = now;
				stat0 = procStat();
				cpu0 = OSMX.getProcessCpuTime();
				quiet = 0;
			}

			@Override
			public boolean tick(long now) {
				if (now - windowStart < 1_000_000_000L) {
					return false;
				}
				long[] stat1 = procStat();
				long cpu1 = OSMX.getProcessCpuTime();
				double dTotal = stat1[0] - stat0[0], dBusy = stat1[1] - stat0[1];
				double busy = dTotal <= 0 ? 0 : dBusy / dTotal * Runtime.getRuntime().availableProcessors();
				double own = (cpu1 - cpu0) / (double) (now - windowStart);
				double foreign = Math.max(0, busy - own);
				stat0 = stat1;
				cpu0 = cpu1;
				windowStart = now;
				quiet = foreign < CALM_LIMIT ? quiet + 1 : 0;
				if (quiet >= 3) {
					if (now - t0 > 6e9) {
						note("calm after " + (now - t0) / 1_000_000 + " ms");
					}
					return true;
				}
				if (now - t0 > maxSeconds * 1e9) {
					note("NOT CALM after " + (now - t0) / 1_000_000 + " ms (foreign " + fmt(foreign) + " cores)");
					return true;
				}
				return false;
			}
		};
	}

	/** Runs the unit's steps; when a pass in it was disturbed by other processes (foreign load above the limit), runs the whole unit again. */
	static Step unit(String what, int tries, java.util.function.Supplier<List<Step>> steps) {
		return new Step() {
			ArrayDeque<Step> q;
			Step cur;
			int n;

			@Override
			public void start(long now) {
				n = 1;
				begin();
			}

			void begin() {
				q = new ArrayDeque<>(steps.get());
				cur = null;
				lastForeign = 0;
				attempt = n;
			}

			@Override
			public boolean tick(long now) {
				if (cur == null) {
					cur = q.poll();
					if (cur == null) {
						if (lastForeign > MAX_FOREIGN && n < tries) {
							note("retry " + what + " (try " + n + " had " + fmt(lastForeign) + " foreign cores)");
							n++;
							begin();
							return false;
						}
						attempt = 1;
						return true;
					}
					cur.start(now);
				}
				if (cur.tick(now)) {
					cur = null;
				}
				return false;
			}
		};
	}

	// ------------------------------------------------------------------------------------------------ recorder

	static final class Recorder {
		static final int CAP = 400_000;
		final String name;
		final long[] ts = new long[CAP];
		final float[][] seg = new float[7][CAP];   // tick, pre, render, submit, present, post, upload (ms), by frame
		final float[] gpuUtil = new float[CAP];
		int n = -1;   // index of the frame that has started; -1 before the first head
		long prevHead;
		final long wallStart = System.currentTimeMillis();
		final Map<Long, String> names = new HashMap<>();
		final Map<Long, long[]> threads0 = threadSnapshot(names);
		final long[] gc0 = gc();
		final int mesh0 = Probe.meshCount.get();
		final long meshBytes0 = Probe.meshVertexBytes.sum(), meshNonEmpty0 = Probe.meshNonEmpty.sum(), meshSync0 = Probe.meshOnRenderThread.sum();
		boolean sampleGpu;
		final long[] stat0 = procStat();
		final long procCpu0 = OSMX.getProcessCpuTime();
		final long nano0 = System.nanoTime();
		final Map<String, Long> chl0 = chlorideStats();
		final long prepNs0 = Probe.prepNs, prepCalls0 = Probe.prepCalls, prepMax0 = Probe.prepMaxReset();
		final long meshCpu0 = Probe.meshCpuNs.sum(), meshAlloc0 = Probe.meshAllocBytes.sum(), meshWall0 = Probe.meshWallNs.sum(), meshCalls0 = Probe.meshCalls.sum();
		final long upN0 = Probe.uploadNsTotal;

		Recorder(String name) {
			this.name = name;
		}

		void onFrame(long now) {
			if (n >= 0 && n < CAP) {
				// the frame that just ended
				ts[n] = now - prevHead;
				seg[0][n] = (Probe.renderFrameHead - prevHead) / 1e6f;
				seg[1][n] = (Probe.beforeRender - Probe.renderFrameHead) / 1e6f;
				seg[2][n] = (Probe.afterRender - Probe.beforeRender) / 1e6f;
				seg[3][n] = (Probe.afterSubmit - Probe.afterRender) / 1e6f;
				boolean presented = Probe.afterPresent >= Probe.afterSubmit;
				seg[4][n] = presented ? (Probe.afterPresent - Probe.afterSubmit) / 1e6f : Probe.gpuWaitNs / 1e6f;
				seg[5][n] = presented ? (now - Probe.afterPresent) / 1e6f : (now - Probe.afterSubmit - Probe.gpuWaitNs) / 1e6f;
				seg[6][n] = Probe.uploadNsFrame / 1e6f;
				if (sampleGpu) {
					gpuUtil[n] = (float) Minecraft.getInstance().getGpuUtilization();
				}
			}
			n++;
			prevHead = now;
		}

		/** Ends the pass: statistics as one JSON line, raw frames as CSV. */
		String finish(String extraJson) {
			int frames = Math.max(0, Math.min(n, CAP));
			long wallEnd = System.currentTimeMillis();
			double[] ms = new double[frames];
			double total = 0;
			for (int i = 0; i < frames; i++) {
				ms[i] = ts[i] / 1e6;
				total += ms[i];
			}
			double[] sorted = ms.clone();
			Arrays.sort(sorted);
			StringBuilder j = new StringBuilder("{");
			kv(j, "config", CONFIG).append(',');
			kv(j, "run", RUN).append(',');
			kv(j, "pass", name).append(',');
			kv(j, "pacing", noPresent ? (syncGpu ? "nopresent-sync" : "nopresent-1inflight") : "present").append(',');
			num(j, "wallStartMs", wallStart).append(',');
			num(j, "wallEndMs", wallEnd).append(',');
			num(j, "frames", frames).append(',');
			num(j, "seconds", total / 1000).append(',');
			if (frames > 10) {
				double median = pct(sorted, 0.50), p99 = pct(sorted, 0.99);
				int worstN = Math.max(1, frames / 100);
				double worst = 0;
				for (int i = frames - worstN; i < frames; i++) {
					worst += sorted[i];
				}
				worst /= worstN;
				int worstN01 = Math.max(1, frames / 1000);
				double worst01 = 0;
				for (int i = frames - worstN01; i < frames; i++) {
					worst01 += sorted[i];
				}
				worst01 /= worstN01;
				int over16 = 0, over33 = 0, over50 = 0;
				for (double v : ms) {
					if (v > 16.667) over16++;
					if (v > 33.333) over33++;
					if (v > 50) over50++;
				}
				num(j, "avgFps", frames / (total / 1000)).append(',');
				num(j, "medianFps", 1000 / median).append(',');
				num(j, "low1Fps", 1000 / worst).append(',');
				num(j, "low01Fps", 1000 / worst01).append(',');
				num(j, "medianMs", median).append(',');
				num(j, "p95Ms", pct(sorted, 0.95)).append(',');
				num(j, "p99Ms", p99).append(',');
				num(j, "p999Ms", pct(sorted, 0.999)).append(',');
				num(j, "maxMs", sorted[frames - 1]).append(',');
				num(j, "worst1pctMeanMs", worst).append(',');
				num(j, "over16ms", over16).append(',');
				num(j, "over33ms", over33).append(',');
				num(j, "over50ms", over50).append(',');
				// mean of each loop segment over all frames, and over the slowest 1 % of frames
				String[] segNames = {"tick", "pre", "render", "submit", noPresent ? "gpuWait" : "present", "post", "upload"};
				Integer[] order = new Integer[frames];
				for (int i = 0; i < frames; i++) order[i] = i;
				Arrays.sort(order, (a, b) -> Double.compare(ms[b], ms[a]));
				j.append("\"segMeanMs\":{");
				for (int s = 0; s < 7; s++) {
					double sum = 0;
					for (int i = 0; i < frames; i++) sum += seg[s][i];
					num(j, segNames[s], sum / frames).append(s < 6 ? "," : "},");
				}
				j.append("\"segWorst1pctMs\":{");
				for (int s = 0; s < 7; s++) {
					double sum = 0;
					for (int i = 0; i < worstN; i++) sum += seg[s][order[i]];
					num(j, segNames[s], sum / worstN).append(s < 6 ? "," : "},");
				}
				if (sampleGpu) {
					double gsum = 0, gms = 0;
					int gn = 0;
					for (int i = 0; i < frames; i++) {
						if (gpuUtil[i] > 0) {
							gsum += gpuUtil[i];
							gms += gpuUtil[i] / 100.0 * ms[i];
							gn++;
						}
					}
					num(j, "gpuUtilTimerPct", gn == 0 ? 0 : gsum / gn).append(',');
					num(j, "gpuMsPerFrameTimer", gn == 0 ? 0 : gms / gn).append(',');
				}
			}
			// threads
			Map<Long, String> names1 = new HashMap<>(names);
			Map<Long, long[]> t1 = threadSnapshot(names1);
			Map<String, double[]> groups = new TreeMap<>();
			for (var e : t1.entrySet()) {
				long[] b = threads0.get(e.getKey());
				double cpuMs = (e.getValue()[0] - (b == null ? 0 : b[0])) / 1e6;
				double allocMb = (e.getValue()[1] - (b == null ? 0 : b[1])) / 1048576.0;
				double[] g = groups.computeIfAbsent(group(names1.get(e.getKey())), k -> new double[3]);
				g[0] += cpuMs;
				g[1] += allocMb;
				g[2]++;
			}
			j.append("\"threads\":{");
			boolean first = true;
			for (var e : groups.entrySet()) {
				if (e.getValue()[0] < 5 && e.getValue()[1] < 1) {
					continue;
				}
				if (!first) j.append(',');
				first = false;
				j.append('"').append(e.getKey().replace("\"", "'")).append("\":[").append(fmt(e.getValue()[0])).append(',').append(fmt(e.getValue()[1]))
					.append(',').append((int) e.getValue()[2]).append(']');
			}
			j.append("},");
			// whole machine: busy cores, this JVM's cores, and the rest (other agents' jobs)
			long[] stat1 = procStat();
			double dTotal = stat1[0] - stat0[0], dBusy = stat1[1] - stat0[1];
			double busyCores = dTotal <= 0 ? 0 : dBusy / dTotal * Runtime.getRuntime().availableProcessors();
			double ownCores = (OSMX.getProcessCpuTime() - procCpu0) / (double) Math.max(1, System.nanoTime() - nano0);
			num(j, "machineBusyCores", busyCores).append(',');
			num(j, "jvmCores", ownCores).append(',');
			num(j, "foreignCores", Math.max(0, busyCores - ownCores)).append(',');
			lastForeign = Math.max(lastForeign, Math.max(0, busyCores - ownCores));
			num(j, "try", attempt).append(',');
			long[] gc1 = gc();
			num(j, "gcCount", gc1[0] - gc0[0]).append(',');
			num(j, "gcMs", gc1[1] - gc0[1]).append(',');
			// vanilla mesher
			int m1 = Math.min(Probe.meshCount.get(), Probe.MESH_CAP);
			int mn = Math.max(0, m1 - mesh0);
			num(j, "meshSections", mn).append(',');
			if (mn > 0) {
				double[] mm = new double[mn];
				double msum = 0;
				for (int i = 0; i < mn; i++) {
					mm[i] = Probe.meshNs.get(mesh0 + i) / 1e6;
					msum += mm[i];
				}
				Arrays.sort(mm);
				long nonEmpty = Probe.meshNonEmpty.sum() - meshNonEmpty0;
				num(j, "meshNonEmpty", nonEmpty).append(',');
				num(j, "meshOnRenderThread", Probe.meshOnRenderThread.sum() - meshSync0).append(',');
				num(j, "meshTotalMs", msum).append(',');
				num(j, "meshMeanMs", msum / mn).append(',');
				num(j, "meshMedianMs", pct(mm, 0.5)).append(',');
				num(j, "meshP90Ms", pct(mm, 0.9)).append(',');
				num(j, "meshP99Ms", pct(mm, 0.99)).append(',');
				num(j, "meshMaxMs", mm[mn - 1]).append(',');
				num(j, "meshVertexMb", (Probe.meshVertexBytes.sum() - meshBytes0) / 1048576.0).append(',');
			}
			// identical probes for vanilla and Chloride: the call to SectionCompiler.compile seen from its caller, and the draw preparation
			long mc2 = Probe.meshCalls.sum() - meshCalls0;
			num(j, "cmpCalls", mc2).append(',');
			num(j, "cmpWallMs", (Probe.meshWallNs.sum() - meshWall0) / 1e6).append(',');
			num(j, "cmpCpuMs", (Probe.meshCpuNs.sum() - meshCpu0) / 1e6).append(',');
			num(j, "cmpAllocMb", (Probe.meshAllocBytes.sum() - meshAlloc0) / 1048576.0).append(',');
			num(j, "prepCalls", Probe.prepCalls - prepCalls0).append(',');
			num(j, "prepMs", (Probe.prepNs - prepNs0) / 1e6).append(',');
			num(j, "prepMaxMs", Probe.prepMaxNs / 1e6).append(',');
			num(j, "uploadMs", (Probe.uploadNsTotal - upN0) / 1e6).append(',');
			double upMax = 0;
			for (int i = 0; i < frames; i++) upMax = Math.max(upMax, seg[6][i]);
			num(j, "uploadMaxMs", upMax).append(',');
			Map<String, Long> chl1 = chlorideStats();
			if (!chl1.isEmpty()) {
				j.append("\"chl\":{");
				boolean f1 = true;
				for (var e : chl1.entrySet()) {
					String k = e.getKey();
					boolean gauge = k.endsWith(".median") || k.endsWith(".p99") || k.contains("vram") || k.startsWith("compat.") || k.endsWith("maxMicros");
					long v = gauge ? e.getValue() : e.getValue() - chl0.getOrDefault(k, 0L);
					if (!f1) j.append(',');
					f1 = false;
					j.append('"').append(k).append("\":").append(v);
				}
				j.append("},");
			}
			if (extraJson != null && !extraJson.isEmpty()) {
				j.append(extraJson).append(',');
			}
			Minecraft mc = Minecraft.getInstance();
			kv(j, "sectionStats", safe(() -> mc.levelExtractor.sectionStatistics())).append(',');
			num(j, "renderedSections", safeInt(() -> mc.levelExtractor.countRenderedSections())).append(',');
			num(j, "rd", mc.options.getEffectiveRenderDistance());
			j.append('}');
			try {
				Path dir = OUT.resolve("frames");
				Files.createDirectories(dir);
				StringBuilder csv = new StringBuilder("ms,tick,pre,render,submit," + (noPresent ? "gpuWait" : "present") + ",post,upload\n");
				for (int i = 0; i < frames; i++) {
					csv.append(fmt(ms[i]));
					for (int s = 0; s < 7; s++) csv.append(',').append(fmt(seg[s][i]));
					csv.append('\n');
				}
				Files.writeString(dir.resolve(CONFIG + "-" + RUN + "-" + name + ".csv"), csv);
			} catch (IOException e) {
				LOG.warn("[bench] csv", e);
			}
			return j.toString();
		}
	}

	private static Object chlStats;
	private static java.lang.reflect.Method chlSnapshot;
	private static boolean chlTried;

	/** Chloride's own counters (no.chloride.core.Stats.snapshot()), read by reflection; empty without Chloride. */
	@SuppressWarnings("unchecked")
	static Map<String, Long> chlorideStats() {
		try {
			if (!chlTried) {
				chlTried = true;
				if (FabricLoader.getInstance().isModLoaded("chloride")) {
					Class<?> c = Class.forName("no.chloride.core.Chloride");
					chlStats = c.getMethod("stats").invoke(null);
					chlSnapshot = Class.forName("no.chloride.core.Stats").getMethod("snapshot");
				}
			}
			if (chlSnapshot != null) {
				return new TreeMap<>((Map<String, Long>) chlSnapshot.invoke(chlStats));
			}
		} catch (Throwable t) {
			LOG.warn("[bench] chloride stats", t);
			chlSnapshot = null;
		}
		return Map.of();
	}

	interface ThrowingSupplier<T> {
		T get() throws Exception;
	}

	static String safe(ThrowingSupplier<String> s) {
		try {
			return String.valueOf(s.get());
		} catch (Throwable t) {
			return "ERR " + t;
		}
	}

	static int safeInt(ThrowingSupplier<Integer> s) {
		try {
			return s.get();
		} catch (Throwable t) {
			return -1;
		}
	}

	static double pct(double[] sorted, double q) {
		if (sorted.length == 0) return 0;
		double pos = q * (sorted.length - 1);
		int lo = (int) Math.floor(pos), hi = Math.min(sorted.length - 1, lo + 1);
		return sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo);
	}

	static String fmt(double v) {
		return String.format(Locale.ROOT, "%.4f", v);
	}

	static StringBuilder kv(StringBuilder j, String k, String v) {
		return j.append('"').append(k).append("\":\"").append(v.replace("\\", "/").replace("\"", "'")).append('"');
	}

	static StringBuilder num(StringBuilder j, String k, double v) {
		return j.append('"').append(k).append("\":").append(fmt(v));
	}

	// ------------------------------------------------------------------------------------------------ measuring steps

	static Step measure(String name, double seconds, double pan) {
		return new Step() {
			long t0;

			@Override
			public void start(long now) {
				t0 = now;
				LocalPlayer p = Minecraft.getInstance().player;
				panYaw0 = p.getYRot();
				panStart = now;
				panDegPerSec = pan;
				recorder = new Recorder(name);
			}

			@Override
			public boolean tick(long now) {
				if (now - t0 < seconds * 1e9) {
					return false;
				}
				Recorder r = recorder;
				recorder = null;
				panDegPerSec = 0;
				int[] cs = clientSections(Minecraft.getInstance());
				String json = r.finish("\"clientChunks\":" + cs[0] + ",\"clientSections\":" + cs[1]);
				result(json);
				note("pass " + name + " done: " + brief(json));
				return true;
			}
		};
	}

	/** Vanilla's own profiler (F3+L) plus the GPU timer query for a few seconds; the report ZIP lands in debug/profiling. */
	static Step profile(String name, double seconds) {
		return new Step() {
			long t0;

			@Override
			public void start(long now) {
				t0 = now;
				Minecraft mc = Minecraft.getInstance();
				mc.debugClientMetricsStart(c -> note("profile " + name + ": " + c.getString()));
				recorder = new Recorder(name);
				recorder.sampleGpu = true;
			}

			@Override
			public boolean tick(long now) {
				if (now - t0 < seconds * 1e9) {
					return false;
				}
				Recorder r = recorder;
				recorder = null;
				Minecraft.getInstance().debugClientMetricsStart(c -> {
				});   // a second call stops the recording
				String json = r.finish("");
				result(json);
				note("pass " + name + " done: " + brief(json));
				return true;
			}
		};
	}

	/**
	 * {@code turn == 0}: throws every compiled section away (what F3+A and a resource reload do) and measures, camera at rest, until
	 * the workers are quiet again. {@code turn > 0}: no reload, one full turn at that many degrees per second and then until quiet –
	 * the sections that only come into view when looking around.
	 */
	static Step reload(String name, double turn) {
		return new Step() {
			long t0, windowStart, lastBusy;
			int quiet;
			Map<Long, long[]> snap;
			int[] cs;

			@Override
			public void start(long now) {
				Minecraft mc = Minecraft.getInstance();
				cs = clientSections(mc);
				recorder = new Recorder(name);
				snap = threadSnapshot(new HashMap<>());
				if (turn == 0) {
					mc.levelExtractor.allChanged();
				} else {
					panYaw0 = mc.player.getYRot();
					panStart = now;
					panDegPerSec = turn;
				}
				t0 = windowStart = lastBusy = now;
			}

			@Override
			public boolean tick(long now) {
				boolean turning = turn > 0 && now - t0 < 360.0 / turn * 1e9;
				if (!turning) {
					panDegPerSec = 0;
				}
				if (now - windowStart < 250_000_000L) {
					return false;
				}
				long bg = backgroundCpu(snap);
				snap = threadSnapshot(new HashMap<>());
				double load = bg / (double) (now - windowStart);
				windowStart = now;
				if (load >= 0.20) {
					lastBusy = now;
					quiet = 0;
				} else {
					quiet++;
				}
				if ((!turning && quiet >= 6 && now - t0 > 2e9) || now - t0 > 180e9) {
					Recorder r = recorder;
					recorder = null;
					panDegPerSec = 0;
					double busyMs = (lastBusy - t0) / 1e6;
					String json = r.finish("\"reloadBusyMs\":" + fmt(busyMs) + ",\"clientChunks\":" + cs[0] + ",\"clientSections\":" + cs[1]);
					result(json);
					note("pass " + name + " done: busy " + fmt(busyMs) + " ms, sections " + cs[1] + "; " + brief(json));
					return true;
				}
				return false;
			}
		};
	}

	static Step fly(String name, double x0, double y, double z0, double dx, double dz, double seconds) {
		return new Step() {
			long t0;

			@Override
			public void start(long now) {
				t0 = now;
				flyX0 = x0;
				flyY = y;
				flyZ0 = z0;
				flyDx = dx;
				flyDz = dz;
				flyTicks = 0;
				recorder = new Recorder(name);
				flying = true;
			}

			@Override
			public boolean tick(long now) {
				if (now - t0 < seconds * 1e9) {
					return false;
				}
				flying = false;
				Recorder r = recorder;
				recorder = null;
				LocalPlayer p = Minecraft.getInstance().player;
				String json = r.finish("\"flownBlocks\":" + fmt(Math.hypot(p.getX() - x0, p.getZ() - z0)));
				result(json);
				note("pass " + name + " done: " + brief(json));
				return true;
			}
		};
	}

	/** The main render target as PNG: proof of what was actually rendered while present is left out. */
	static Step shot(String name) {
		return run(() -> {
			Minecraft mc = Minecraft.getInstance();
			Path png = OUT.resolve("shots").resolve(CONFIG + "-" + RUN + "-" + name + ".png");
			try {
				Files.createDirectories(png.getParent());
			} catch (IOException e) {
				throw new RuntimeException(e);
			}
			net.minecraft.client.Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> {
				try (image) {
					image.writeToFile(png);
				} catch (IOException e) {
					note("screenshot failed " + e);
				}
			});
		});
	}

	static String brief(String json) {
		StringBuilder b = new StringBuilder();
		for (String k : new String[]{"frames", "avgFps", "medianFps", "low1Fps", "medianMs", "p99Ms", "maxMs", "meshSections", "meshMeanMs", "gpuUtilTimerPct", "foreignCores"}) {
			int i = json.indexOf("\"" + k + "\":");
			if (i >= 0) {
				int e = json.indexOf(',', i);
				b.append(json, i + 1, e < 0 ? json.length() - 1 : e).append(' ');
			}
		}
		return b.toString().replace("\"", "");
	}

	// ------------------------------------------------------------------------------------------------ plan

	static void benchScript(Minecraft mc) throws IOException {
		Properties sc = new Properties();
		try (var in = Files.newInputStream(OUT.resolve("scenes.properties"))) {
			sc.load(in);
		}
		double secs = Double.parseDouble(System.getProperty("bench.seconds", "12"));
		boolean quick = PLAN.equals("quick");
		boolean present = Boolean.getBoolean("bench.present");
		script.add(run(() -> cmd("gamemode spectator @p", "time set 6000", "weather clear")));
		script.add(sleep(2));
		script.add(run(() -> {
			mc.gui.hud.getChat().clearMessages(true);
			note("options " + mc.options.dumpOptionsForReport().replace('\n', ' '));
			noPresent = !present;
			note("pacing " + (noPresent ? "no present, one frame in flight (GPU fence)" : "swapchain present"));
		}));
		if (PLAN.equals("split")) {
			// where does the GPU time go: the normal view of scene A against the same spot looking straight up (no terrain in
			// the frustum), each both pipelined and with CPU and GPU in series
			for (int rd : new int[]{12, 20}) {
				script.add(run(() -> {
					applyOptions(mc, rd);
					mc.options.save();
				}));
				String at = "tp @p " + sc.getProperty("A.x") + " " + sc.getProperty("A.y") + " " + sc.getProperty("A.z") + " " + sc.getProperty("A.yaw") + " ";
				String id = "A_rd" + rd;
				script.add(run(() -> cmd(at + sc.getProperty("A.pitch"))));
				script.add(settle(id, 6, 240));
				script.add(sleep(4));
				for (String[] view : new String[][]{{"view", sc.getProperty("A.pitch")}, {"sky", "-90"}, {"down", "90"}}) {
					script.add(run(() -> cmd(at + view[1])));
					script.add(sleep(3));
					script.add(measure(id + "_" + view[0] + "_fixed", 6, 0));
					script.add(run(() -> syncGpu = true));
					script.add(sleep(1));
					script.add(measure(id + "_" + view[0] + "_sync", 5, 0));
					script.add(run(() -> syncGpu = false));
					script.add(sleep(0.5));
				}
			}
			return;
		}
		if (PLAN.equals("shots")) {
			// phase 2B picture control: sun and clouds stand still, so two configs differ only where the renderer differs
			script.add(run(() -> {
				cmd("gamerule advance_time false", "gamerule doDaylightCycle false", "gamerule advance_weather false", "gamerule doWeatherCycle false",
					"time set 6000", "weather clear");
				mc.options.cloudStatus().set(net.minecraft.client.CloudStatus.OFF);
			}));
			for (int rd : new int[]{12, 20}) {
				script.add(run(() -> {
					applyOptions(mc, rd);
					mc.options.save();
				}));
				for (String scene : new String[]{"A", "B"}) {
					String tp = "tp @p " + sc.getProperty(scene + ".x") + " " + sc.getProperty(scene + ".y") + " " + sc.getProperty(scene + ".z") + " "
						+ sc.getProperty(scene + ".yaw") + " " + sc.getProperty(scene + ".pitch");
					String id = scene + "_rd" + rd;
					script.add(run(() -> cmd(tp)));
					script.add(settle(id, 6, 240));
					script.add(sleep(4));
					script.add(shot(id + "_shot"));
					script.add(sleep(1));
					// a second view of the same scene: turned 135 degrees, looking further down (slopes, water edge)
					script.add(run(() -> cmd(tp.substring(0, tp.lastIndexOf(' ', tp.lastIndexOf(' ') - 1)) + " "
						+ (Double.parseDouble(sc.getProperty(scene + ".yaw")) + 135) + " 28")));
					script.add(settle(id + " turned", 4, 120));
					script.add(sleep(3));
					script.add(shot(id + "_shot2"));
					script.add(sleep(1));
				}
			}
			return;
		}
		if (PLAN.equals("flyprof")) {
			// where the render thread's time goes while new chunks stream in: the flight with vanilla's profiler on for its 10 s window
			int rd = Integer.getInteger("bench.rd", 20);
			double cx = Double.parseDouble(sc.getProperty("C.x")), cy = Double.parseDouble(sc.getProperty("C.y")), cz = Double.parseDouble(sc.getProperty("C.z"));
			script.add(run(() -> {
				applyOptions(mc, rd);
				mc.options.save();
			}));
			script.add(run(() -> cmd("tp @p " + cx + " " + cy + " " + cz + " -90 20")));
			script.add(settle("C_rd" + rd, 6, 240));
			script.add(sleep(3));
			script.add(calm(CALM_WAIT));
			script.add(new Step() {
				final Step flight = fly("C_rd" + rd + "_flyprof", cx, cy, cz, 1, 0, 24);
				long t0;
				boolean profiling;

				@Override
				public void start(long now) {
					t0 = now;
					flight.start(now);
				}

				@Override
				public boolean tick(long now) {
					if (!profiling && now - t0 > 8e9) {
						profiling = true;   // runs for vanilla's fixed 10 seconds and then writes its report by itself
						Minecraft.getInstance().debugClientMetricsStart(c -> note("profile flight: " + c.getString()));
					}
					return flight.tick(now);
				}
			});
			script.add(sleep(8));
			return;
		}
		int[] rds = quick || PLAN.equals("rd12") ? new int[]{12} : PLAN.equals("rd20") ? new int[]{20} : PLAN.equals("rd32") ? new int[]{32} : new int[]{12, 20, 32};
		String only = System.getProperty("bench.scenes", "ABC");
		boolean lite = Boolean.getBoolean("bench.lite");   // frame-time passes only (fixed, pan, sync, flight)
		for (int rd : rds) {
			script.add(run(() -> {
				applyOptions(mc, rd);
				mc.options.save();
			}));
			for (String scene : rd == 32 ? new String[]{"A"} : new String[]{"A", "B"}) {
				if (!only.contains(scene)) {
					continue;
				}
				String tp = "tp @p " + sc.getProperty(scene + ".x") + " " + sc.getProperty(scene + ".y") + " " + sc.getProperty(scene + ".z") + " "
					+ sc.getProperty(scene + ".yaw") + " " + sc.getProperty(scene + ".pitch");
				String id = scene + "_rd" + rd;
				script.add(run(() -> cmd(tp)));
				script.add(settle(id, 6, 240));
				script.add(sleep(4));   // warm-up at rest
				script.add(unit(id + "_fixed", TRIES, () -> List.of(calm(CALM_WAIT), measure(id + "_fixed", secs, 0))));
				script.add(shot(id));
				// every compiled section thrown away: first what the camera sees, then one turn for everything around it
				if (!lite) {
				script.add(unit(id + "_reload/turn", Math.min(2, TRIES), () -> List.of(run(() -> cmd(tp)), sleep(1), calm(CALM_WAIT), reload(id + "_reload", 0),
					reload(id + "_turn", 45))));
				script.add(run(() -> cmd(tp)));
				script.add(settle(id + " after reload", 3, 120));
				}
				script.add(unit(id + "_pan", TRIES, () -> List.of(run(() -> cmd(tp)), sleep(1.5), calm(CALM_WAIT), measure(id + "_pan", quick ? secs : 18, 20))));
				script.add(run(() -> cmd(tp)));
				script.add(sleep(1.5));
				// CPU and GPU in series: the wait after submit is the GPU time the CPU did not overlap
				script.add(unit(id + "_sync", TRIES, () -> List.of(calm(CALM_WAIT), run(() -> syncGpu = true), sleep(1), measure(id + "_sync", 5, 0),
					run(() -> syncGpu = false))));
				if (!lite) {
					script.add(unit(id + "_profile", TRIES, () -> List.of(calm(CALM_WAIT), profile(id + "_profile", quick ? 4 : 6), sleep(3))));
				}
				script.add(sleep(1));
			}
			if (rd == 32 || !only.contains("C")) {
				continue;   // the flight corridor is only generated for render distance 20
			}
			double cx = Double.parseDouble(sc.getProperty("C.x")), cy = Double.parseDouble(sc.getProperty("C.y")), cz = Double.parseDouble(sc.getProperty("C.z"));
			script.add(unit("C_rd" + rd + "_fly", Math.min(2, TRIES), () -> List.of(run(() -> cmd("tp @p " + cx + " " + cy + " " + cz + " -90 20")),
				settle("C_rd" + rd, 6, 240), sleep(3), calm(CALM_WAIT), fly("C_rd" + rd + "_fly", cx, cy, cz, 1, 0, quick ? 15 : 45), sleep(1))));
		}
	}
}
