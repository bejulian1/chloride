package no.chloride.graph;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.client.renderer.state.level.CameraEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import no.chloride.config.ChlorideConfig;
import no.chloride.core.AnyThread;
import no.chloride.core.DurationRing;
import no.chloride.core.Feature;
import no.chloride.core.Features;
import no.chloride.core.FrameInfo;
import no.chloride.core.MeshMeta;
import no.chloride.core.RenderThread;
import no.chloride.core.SectionEvents;
import no.chloride.core.SectionSlots;
import no.chloride.core.Stats;
import no.chloride.core.Visibility;
import no.chloride.core.VisibleSet;
import no.chloride.graph.mixin.FrustumAccessor;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

/**
 * Phase 2 {@link Visibility} (docs/02 kap. 11.2): Chloride's own visibility graph, with vanilla's list as the fallback.
 *
 * <p>Three ways to answer a frame, all writing the same {@link VisibleSnapshot} (one {@link VisibleSet#version()} line):
 * <ul>
 * <li>{@link #MODE_GRAPH} – {@link Feature#OWN_GRAPH} ("Chunk Culling") on: {@link SectionGraph} decides which sections
 * can be seen from the camera's section (occlusion, kept up to date by section events – it does not depend on where the
 * camera looks), and every frame whose camera differs only runs the frustum and fog pass over chunk columns. Vanilla's
 * {@code visibleSections} is not read.</li>
 * <li>{@link #MODE_TIGHT} – the feature is on but the graph cannot answer (no section at the camera yet, a captured
 * frustum, a camera that sees through blocks): vanilla's list, tightened with this frame's frustum, fog and the
 * no-geometry test – phase 1's engine.</li>
 * <li>{@link #MODE_VANILLA} – the feature is off (also: vetoed after an error): vanilla's list as it is, in vanilla's
 * order, plus fog culling when that switch is on.</li>
 * </ul>
 * Without graph's hooks (safe mode at start-up, a renderer conflict) none of this exists and core's own mirror of
 * vanilla's list answers.
 *
 * <p>Two caches, one behind the other. The <em>search</em> (which sections can be seen from the camera's section) only
 * runs when the camera enters another section or the world changed – never because the camera turned. The <em>set</em>
 * (what of that is drawn this frame) is cut again in every frame whose cull matrix, camera position, fog limits or
 * switches differ: to the view from the eye itself ({@link ViewCone#setView}) and to the fog limits at the camera's very
 * position, so no section outside the picture is handed on because the camera happens to be moving. That pass is a
 * walk over chunk columns, not a search; its result is written to the back tables and published – with a new version –
 * only when members, order or a face mask differ. Same frame again: {@link #update} returns at once. Nothing is
 * allocated per frame.
 *
 * <p>The cull matrix is not always the picture: vanilla leaves view bobbing, the damage tilt and the nausea/portal
 * distortion out of it. {@link #viewSlack} bounds how far those turn and shift the picture this frame, and the view is
 * opened by exactly that much – nothing while the camera stands, flies or is turned by the mouse.
 *
 * <p>{@code -Dchloride.graphGuard=true} (experimental, for measurements) brings phase 2's guard band back instead: the
 * set is cut to a larger volume than the view ({@link ViewCone#setGuarded}: a few degrees on every side, a few blocks
 * back), and while the camera's view stays inside that volume the set stays as it is – no pass, no new version. That
 * saves the pass and draws about a tenth more sections while the camera moves.
 */
public final class BfsVisibility implements Visibility, SectionEvents.Listener {
	/** The own graph answered. */
	public static final int MODE_GRAPH = 0;
	/** Vanilla's list, tightened (graph on but not able to answer this frame). */
	public static final int MODE_TIGHT = 1;
	/** Vanilla's list as it is (Chunk Culling off). */
	public static final int MODE_VANILLA = 2;

	private static final int FLAG_FOG = 4, FLAG_INITIALIZED = 8, FLAG_CAPTURED = 16;

	/**
	 * {@code -Dchloride.graph.vanillaRefresh=false}: leave vanilla's search alone (A/B; brings docs/06 kap. 3's horizon
	 * hole back after a render-distance rise at rest).
	 */
	private static final boolean VANILLA_REFRESH = !"false".equalsIgnoreCase(System.getProperty("chloride.graph.vanillaRefresh"));
	/**
	 * Vanilla's search is started over once no section got its first mesh for this long (see {@link #refreshVanillaSearch});
	 * {@code -Dchloride.graph.vanillaRefreshQuietMs=<ms>} for measurements.
	 */
	static final long VANILLA_REFRESH_QUIET_NANOS = Long.getLong("chloride.graph.vanillaRefreshQuietMs", 250L) * 1_000_000L;
	/**
	 * … or sooner, once no section got its first mesh for this long while nothing waits to be built and the camera has not
	 * moved for {@link #VANILLA_REFRESH_QUIET_NANOS}: at rest the burst is then built, and waiting longer only delays the
	 * sections vanilla's search dropped (an F3+A at rest settled 250 ms later with the quiet window alone).
	 */
	static final long VANILLA_REFRESH_BUILT_NANOS = 50_000_000L;
	/** {@code -Dchloride.graphGuard=true}: keep a guard band around the view instead of cutting every frame (experimental). */
	private static final boolean GUARD = "true".equalsIgnoreCase(System.getProperty("chloride.graphGuard"));
	/**
	 * Blocks around the view that are kept: a block model may reach up to one block out of its own block, and so out of
	 * the section box the view is tested against.
	 */
	public static final float VIEW_MARGIN = 1.0F;
	/** View bobbing turns the picture by at most 3° (roll) + 5° (pitch) per unit of bob, and shifts the eye by less than 1.2 blocks per unit. */
	private static final float BOB_DEGREES = 8.0F, BOB_SHIFT = 1.2F;
	/** Bob below this turns the picture by less than the box test's own slack at any distance: none. */
	private static final float BOB_NONE = 1e-4F;
	/** Degrees at full damage tilt strength; and the most a dying camera rolls. */
	private static final float HURT_DEGREES = 14.0F;
	/** Turns (degrees) below this are none; beyond {@link #MAX_TURN_DEGREES} the view is not opened but vanilla's backed-off frustum used. */
	private static final float TURN_NONE = 1e-3F, MAX_TURN_DEGREES = 45.0F;
	/** The guard band around the view (see {@link ViewCone}): degrees every side is opened by, */
	static final float GUARD_DEGREES = 1.5F;
	/** … more degrees on the sides the camera is turning towards, */
	static final float GUARD_LEAD_DEGREES = 4.0F;
	/**
	 * … blocks the eye is pulled back, so that the camera can also step sideways and back inside the volume: a quarter
	 * block per chunk of render distance, within these bounds (the cost in sections is the same share at every distance),
	 */
	static final float GUARD_BACK_MIN = 2.0F, GUARD_BACK_MAX = 5.0F;
	/** … and blocks the camera may move before the set is cut again (the fog test allows for the same distance). */
	static final double GUARD_MOVE = 4.0;
	/** A turn counts as going on when the last cut was no longer ago than this. */
	private static final long GUARD_LEAD_NANOS = 300_000_000L;
	/** A camera that has not turned or moved for this long gets the set cut to its exact frustum: no band at rest. */
	private static final long GUARD_REST_NANOS = 200_000_000L;

	private final Features features;
	private final SectionSlots slots;
	private final SectionGraph graph = new SectionGraph();
	private final VisibleSnapshot set = new VisibleSnapshot();

	// -- stats (fixed ids from docs/02 kap. 10.7 plus graph.*)
	private final LongAdder statVisible, statFogCulled, statFogCulled2, statFrustumCulled, statEmptyCulled, statOccluded, statCacheHits,
			statGuardHits, statRecomputes, statVersions, statRebuilds, statIncremental;
	private final DurationRing statNanos, statNanos2;

	// -- cache key of the current set
	private boolean keyValid;
	private final Matrix4f keyMatrix = new Matrix4f();
	private double keyCamX, keyCamY, keyCamZ, keyFrustumX, keyFrustumY, keyFrustumZ, keyCylinder, keySphere;
	private int keyFlags = -1;
	private float keyTurn, keyMargin;
	/**
	 * This frame's slack between cull matrix and picture ({@link #viewSlack}): the sine of the angle the picture may be
	 * turned by (negative: too far to open the view for), and the blocks kept around the view.
	 */
	private float viewTurn, viewMargin = VIEW_MARGIN;
	/** Vanilla's list or a section changed (the fallbacks' dirty mark). */
	private boolean listDirty = true;
	private int listVersion;

	// -- planes of this frame's section frustum
	private final FrustumIntersection planes = new FrustumIntersection();
	private final double[] apex = new double[3];

	// -- own graph: the volume the current set was cut to; with the guard band also where the camera was then
	private final ViewCone cone = new ViewCone();
	private boolean guardValid;
	private double guardCamX, guardCamY, guardCamZ, guardMove;
	private long guardBuilt;
	private long guardHits;
	/** When the camera last turned or moved. */
	private long cameraChanged;

	// -- isBoxVisible: planes of the camera's own cull frustum, refreshed when its matrix changes
	private final FrustumIntersection boxPlanes = new FrustumIntersection();
	private final Matrix4f boxKey = new Matrix4f();
	private boolean boxKeyValid;

	// -- sections vanilla's search marked empty off the render thread: (slot, generation) pairs
	private final Object markLock = new Object();
	private int[] marks = new int[2048];
	private int[] marksBack = new int[2048];
	private int markCount;
	private volatile boolean marksPending;

	// -- block-entity sections of vanilla's list
	private final ObjectArrayList<SectionRenderDispatcher.RenderSection> blockEntityList = new ObjectArrayList<>();
	private @Nullable Object blockEntitySource, blockEntityFirst, blockEntityLast;
	private int blockEntitySize = -1, blockEntityListVersion = -1, blockEntityGraphVersion = -1;
	private long blockEntityRebuilds;

	private volatile boolean broken;

	// -- vanilla's search started over once first meshes stop arriving (refreshVanillaSearch)
	private boolean refreshPending;
	private long lastFirstMesh;
	/** Where the camera was while a restart was pending, and when it last moved (only kept up to date while one is). */
	private double refreshCamX = Double.NaN, refreshCamY, refreshCamZ;
	private long refreshCamMoved;
	private final LongAdder statVanillaRefreshes;

	// -- last frame, for tests and F3
	private @Nullable CameraRenderState lastCamera;
	private int lastMode = MODE_VANILLA;
	private int lastTotal, lastOccluded, lastFrustumCulled, lastEmptyCulled, lastFogCulled;
	private boolean lastViewExact;
	private long lastNanos;
	private long recomputes, cacheHits;

	BfsVisibility(Features features, SectionSlots slots, Stats stats) {
		this.features = features;
		this.slots = slots;
		statVisible = stats.counter("graph.visible");
		statFogCulled = stats.counter("graph.fogculled");
		statFogCulled2 = stats.counter("graph.fogCulled");
		statFrustumCulled = stats.counter("graph.frustumculled");
		statEmptyCulled = stats.counter("graph.emptyculled");
		statOccluded = stats.counter("graph.occluded");
		statCacheHits = stats.counter("graph.cache.hits");
		statGuardHits = stats.counter("graph.guard.hits");
		statRecomputes = stats.counter("graph.recomputes");
		statVersions = stats.counter("graph.versions");
		statRebuilds = stats.counter("graph.rebuilds");
		statIncremental = stats.counter("graph.incremental");
		statNanos = stats.timer("graph.update.nanos");
		statVanillaRefreshes = stats.counter("graph.vanillaRefreshes");
		statNanos2 = stats.timer("graph.nanos");
		int capacity = slots.capacity();
		graph.ensureCapacity(capacity);
		set.ensureSlotCapacity(capacity);
	}

	// ------------------------------------------------------------------ Visibility

	@Override
	@RenderThread
	public VisibleSet update(CameraRenderState camera, FrameInfo frame) {
		long start = System.nanoTime();
		lastCamera = camera;
		if (refreshPending) {
			if (camera.pos.x != refreshCamX || camera.pos.y != refreshCamY || camera.pos.z != refreshCamZ) {
				refreshCamX = camera.pos.x;
				refreshCamY = camera.pos.y;
				refreshCamZ = camera.pos.z;
				refreshCamMoved = start;
			}
			long quiet = start - lastFirstMesh;
			if (quiet >= VANILLA_REFRESH_QUIET_NANOS || quiet >= VANILLA_REFRESH_BUILT_NANOS && start - refreshCamMoved >= VANILLA_REFRESH_QUIET_NANOS
					&& Minecraft.getInstance().levelRenderer.hasRenderedAllSections()) {
				refreshVanillaSearch();
			}
		}
		Frustum cull = camera.cullFrustum;
		Matrix4f matrix = ((FrustumAccessor) cull).chloride$graphMatrix();
		double camX = camera.pos.x, camY = camera.pos.y, camZ = camera.pos.z;

		boolean own = !broken && features.on(Feature.OWN_GRAPH);
		int flags = 0;
		if (camera.initialized) {
			flags |= FLAG_INITIALIZED;
		}
		if (camera.isFrustumCaptured) {
			flags |= FLAG_CAPTURED;
		}
		double cylinder = Double.POSITIVE_INFINITY, sphere = Double.POSITIVE_INFINITY;
		FogData fog = camera.fogData;
		// only an opaque fog colour hides the terrain completely (the shader mixes by fogValue × alpha)
		if (camera.initialized && features.on(Feature.FOG_CULLING) && frame.fogEndBlocks < Float.MAX_VALUE && fog != null && fog.color.w >= 1.0F) {
			cylinder = Culling.fogLimit(fog.renderDistanceEnd);
			sphere = Culling.fogLimit(fog.environmentalEnd);
			if (cylinder != Double.POSITIVE_INFINITY || sphere != Double.POSITIVE_INFINITY) {
				flags |= FLAG_FOG;
			}
		}

		int mode = own && camera.initialized ? MODE_TIGHT : MODE_VANILLA;
		if (own) {
			try {
				drainMarks();
				if (mode == MODE_TIGHT && !camera.isFrustumCaptured && camera.smartCull) {
					long fullBefore = graph.fullRuns(), incrementalBefore = graph.incrementalRuns();
					boolean ready = graph.sync(Mth.floor(camX) >> 4, Mth.floor(camY) >> 4, Mth.floor(camZ) >> 4, frame.renderDistanceChunks, start);
					statRebuilds.add(graph.fullRuns() - fullBefore);
					statIncremental.add(graph.incrementalRuns() - incrementalBefore);
					if (ready) {
						mode = MODE_GRAPH;
					}
				}
			} catch (Throwable t) {
				fail(t);
				mode = MODE_VANILLA;
			}
		}
		flags |= mode;
		if (mode == MODE_GRAPH && !GUARD) {
			viewSlack(camera);
		} else {
			viewTurn = 0;
			viewMargin = VIEW_MARGIN;
		}

		boolean sameCamera = keyValid && camX == keyCamX && camY == keyCamY && camZ == keyCamZ && cull.getCamX() == keyFrustumX
				&& cull.getCamY() == keyFrustumY && cull.getCamZ() == keyFrustumZ && keyMatrix.equals(matrix);
		if (!sameCamera) {
			cameraChanged = start;
		}
		boolean resting = start - cameraChanged > GUARD_REST_NANOS;
		if (keyValid && flags == keyFlags && cylinder == keyCylinder && sphere == keySphere && viewTurn == keyTurn && viewMargin == keyMargin
				&& (mode == MODE_GRAPH ? !graph.membershipDirty() : !listDirty)) {
			// (guard band: a camera at rest gives the band back – one last cut, to the exact frustum)
			if (sameCamera && !(mode == MODE_GRAPH && guardValid && resting)) {
				cacheHits++;
				statCacheHits.increment();
				finish(start, mode);
				return set;
			}
			// guard band: the camera turned or moved – still inside the volume the set was cut to?
			if (!sameCamera && mode == MODE_GRAPH && guardValid) {
				double dx = camX - guardCamX, dy = camY - guardCamY, dz = camZ - guardCamZ;
				if (dx * dx + dy * dy + dz * dz <= guardMove * guardMove) {
					// The volume was built from the backed-off eye of its own frame, pulled further back: whatever this
					// frame's eye sees lies inside it when the eye and its view pyramid do. (The eye, not its backed-off
					// twin – that one jumps by 4 blocks with the camera's place in its 8-block cell; the volume keeps
					// at least the 4 blocks of the frame it was built for behind every eye it accepts.)
					if (cone.covers(matrix, cull.getCamX(), cull.getCamY(), cull.getCamZ())) {
						keyCamX = camX;
						keyCamY = camY;
						keyCamZ = camZ;
						keyFrustumX = cull.getCamX();
						keyFrustumY = cull.getCamY();
						keyFrustumZ = cull.getCamZ();
						keyMatrix.set(matrix);
						cacheHits++;
						guardHits++;
						statCacheHits.increment();
						statGuardHits.increment();
						finish(start, mode);
						return set;
					}
				}
			}
		}

		keyValid = true;
		keyFlags = flags;
		keyCamX = camX;
		keyCamY = camY;
		keyCamZ = camZ;
		keyCylinder = cylinder;
		keySphere = sphere;
		keyTurn = viewTurn;
		keyMargin = viewMargin;
		keyFrustumX = cull.getCamX();
		keyFrustumY = cull.getCamY();
		keyFrustumZ = cull.getCamZ();
		keyMatrix.set(matrix);

		if (mode == MODE_GRAPH) {
			try {
				fromGraph(matrix, cull, camX, camY, camZ, cylinder, sphere, start, !resting, frame.renderDistanceChunks);
			} catch (Throwable t) {
				fail(t);
				mode = MODE_VANILLA;
				keyFlags = (flags & ~3) | mode;
			}
		}
		if (mode != MODE_GRAPH) {
			fromVanillaList(matrix, cull, camX, camY, camZ, mode == MODE_TIGHT, cylinder, sphere);
		}
		if (set.commit()) {
			statVersions.increment();
		}
		recomputes++;
		statRecomputes.increment();
		finish(start, mode);
		return set;
	}

	private void finish(long start, int mode) {
		lastMode = mode;
		long nanos = System.nanoTime() - start;
		lastNanos = nanos;
		statNanos.record(nanos);
		statNanos2.record(nanos);
		// per frame, whether the frame was computed or answered from the cache: what this frame's set left out
		statVisible.add(set.count());
		statOccluded.add(lastOccluded);
		statFogCulled.add(lastFogCulled);
		statFogCulled2.add(lastFogCulled);
		statFrustumCulled.add(lastFrustumCulled);
		statEmptyCulled.add(lastEmptyCulled);
	}

	/**
	 * How far this frame's picture may differ from the cull matrix, into {@link #viewTurn} and {@link #viewMargin}.
	 * Vanilla builds the cull frustum from the camera's rotation and a plain perspective (the larger of the current and
	 * the configured field of view); the picture itself is drawn with that projection times a pose it leaves out of the
	 * cull frustum ({@code GameRenderer.renderLevel}):
	 * <ul>
	 * <li>the damage tilt – a roll of up to 14° × the tilt strength for half a second after a hit – and the roll of a
	 * dying camera (under 4°);</li>
	 * <li>view bobbing while walking – a roll of 3° and a pitch of 5° per unit of bob (bob is at most 0.1), and a shift
	 * of the eye of about one block per unit;</li>
	 * <li>the nausea/portal distortion – a stretch by {@code 1/skew} along a turning axis, which bends a ray by at most
	 * {@code asin((1 − skew) / (1 + skew))} (13° at full strength).</li>
	 * </ul>
	 * Each is bounded from the same state vanilla draws from; turns add up. Zero for a camera that stands, flies or is
	 * turned by the mouse – then the view is the cull matrix seen from the eye, nothing more.
	 */
	private void viewSlack(CameraRenderState camera) {
		Minecraft mc = Minecraft.getInstance();
		Options options = mc.options;
		float degrees = 0, shift = 0;
		CameraEntityRenderState entity = camera.entityRenderState;
		if (entity != null) {
			if (entity.isLiving) {
				if (entity.isDeadOrDying) {
					degrees += Math.abs(40.0F - 8000.0F / (Math.min(entity.deathTime, 20.0F) + 200.0F));
				}
				if (entity.hurtTime >= 0 && entity.hurtDuration > 0) {
					float hurt = entity.hurtTime / entity.hurtDuration;
					float tilt = Math.abs(Mth.sin(hurt * hurt * hurt * hurt * (float) Math.PI) * HURT_DEGREES * options.damageTiltStrength().get().floatValue());
					degrees += tilt == tilt ? tilt : HURT_DEGREES;
				}
			}
			if (entity.isPlayer && options.bobView().get()) {
				float bob = Math.abs(entity.bob);
				if (bob > BOB_NONE) {
					degrees += BOB_DEGREES * bob;
					shift += BOB_SHIFT * bob;
				}
			}
		}
		double radians = degrees > TURN_NONE ? Math.toRadians(degrees) : 0;
		LocalPlayer player = mc.player;
		if (player != null) {
			float scale = options.screenEffectScale().get().floatValue();
			float intensity = Math.max(Math.max(player.portalEffectIntensity, player.oPortalEffectIntensity), player.hasEffect(MobEffects.NAUSEA) ? 1.0F : 0.0F)
					* scale * scale;
			if (intensity > 0) {
				float skew = 5.0F / (intensity * intensity + 5.0F) - intensity * 0.04F;
				skew *= skew;
				radians += skew > 0 && skew <= 1 ? Math.asin((1.0F - skew) / (1.0F + skew)) : Math.PI;
			}
		}
		viewMargin = VIEW_MARGIN + shift;
		viewTurn = radians == 0 ? 0 : radians <= Math.toRadians(MAX_TURN_DEGREES) ? (float) Math.sin(radians) : -1;
	}

	/**
	 * The own graph: the sections it can see from the camera's section, cut to this frame's view and fog. The view is
	 * the cull matrix seen from the eye ({@link ViewCone#setView}), opened by {@link #viewSlack}; a view that is no plain
	 * perspective, or turned too far, is cut the way vanilla cuts its own list instead – the six planes of the matrix
	 * from the backed-off camera. (With {@code -Dchloride.graphGuard=true}: that backed-off cut with a guard band, so
	 * that the next frames, a little turned or moved, are answered by the same set.)
	 */
	private void fromGraph(Matrix4f matrix, Frustum cull, double camX, double camY, double camZ, double cylinder, double sphere, long now, boolean guard,
			int renderDistance) {
		boolean guarded = false;
		double slack = 0;
		if (!GUARD && viewTurn >= 0 && cone.setView(matrix, cull.getCamX(), cull.getCamY(), cull.getCamZ(), viewTurn, viewMargin)) {
			lastViewExact = true;
		} else {
			lastViewExact = false;
			planes.set(matrix, false);
			Culling.backOff(planes, matrix, cull.getCamX(), cull.getCamY(), cull.getCamZ(), apex);
			float back = Math.max(GUARD_BACK_MIN, Math.min(GUARD_BACK_MAX, renderDistance * 0.25F));
			if (GUARD && guard) {
				guarded = cone.setGuarded(matrix, apex[0], apex[1], apex[2], GUARD_DEGREES, GUARD_LEAD_DEGREES, back, now - guardBuilt < GUARD_LEAD_NANOS);
			}
			if (!guarded) {
				cone.setExact(matrix, apex[0], apex[1], apex[2]);
			}
			slack = guarded ? Math.min(GUARD_MOVE, back) : 0;
		}
		guardValid = false;
		set.beginDrawn();
		graph.emit(set, cone, camX, camY, camZ, cylinder + slack, sphere + slack);
		guardValid = guarded;
		guardCamX = camX;
		guardCamY = camY;
		guardCamZ = camZ;
		guardMove = slack;
		guardBuilt = now;
		int total = graph.geometrySections(), reachable = graph.reachableSections(), fogged = graph.fogCulled();
		lastTotal = total;
		lastOccluded = total - reachable;
		lastFogCulled = fogged;
		lastFrustumCulled = Math.max(0, reachable - fogged - set.pending());
		lastEmptyCulled = 0;
	}

	/**
	 * Vanilla's list ({@code LevelRenderer.visibleSections()}: occlusion-culled, front to back, rebuilt every 2° of
	 * rotation or after a graph update). {@code tighten}: drop sections without geometry and re-test against this
	 * frame's frustum.
	 */
	private void fromVanillaList(Matrix4f matrix, Frustum cull, double camX, double camY, double camZ, boolean tighten, double cylinder, double sphere) {
		double fx = 0, fy = 0, fz = 0;
		if (tighten) {
			planes.set(matrix, false);
			Culling.backOff(planes, matrix, cull.getCamX(), cull.getCamY(), cull.getCamZ(), apex);
			fx = apex[0];
			fy = apex[1];
			fz = apex[2];
		}
		boolean fogOn = cylinder != Double.POSITIVE_INFINITY || sphere != Double.POSITIVE_INFINITY;
		guardValid = false;
		ObjectArrayList<SectionRenderDispatcher.RenderSection> list = Minecraft.getInstance().levelRenderer.visibleSections();
		int n = list.size();
		Object[] sections = list.elements();
		set.begin();
		int frustumCulled = 0, emptyCulled = 0, fogCulled = 0;
		for (int i = 0; i < n; i++) {
			SectionRenderDispatcher.RenderSection s = (SectionRenderDispatcher.RenderSection) sections[i];
			long node = s.getSectionNode();
			int ox = SectionPos.sectionToBlockCoord(SectionPos.x(node));
			int oy = SectionPos.sectionToBlockCoord(SectionPos.y(node));
			int oz = SectionPos.sectionToBlockCoord(SectionPos.z(node));
			boolean renderable = s.getSectionMesh().hasRenderableLayers();
			if (tighten) {
				if (!renderable) {
					emptyCulled++;
					continue;
				}
				if (!Culling.sectionInFrustum(planes, fx, fy, fz, ox, oy, oz)) {
					frustumCulled++;
					continue;
				}
			}
			if (fogOn && Culling.fogged(camX, camY, camZ, ox, oy, oz, cylinder, sphere)) {
				fogCulled++;
				continue;
			}
			set.emit(s.index, Culling.faceMask(camX, camY, camZ, ox, oy, oz), renderable);
		}
		listDirty = false;
		lastViewExact = false;
		lastTotal = n;
		lastOccluded = 0;
		lastFrustumCulled = frustumCulled;
		lastEmptyCulled = emptyCulled;
		lastFogCulled = fogCulled;
	}

	@Override
	@RenderThread
	public VisibleSet current() {
		return set;
	}

	@Override
	@RenderThread
	public boolean isSectionDrawn(long sectionNode) {
		return set.isDrawn(slots.slotOf(sectionNode));
	}

	@Override
	@RenderThread
	public boolean isBoxVisible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
		Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
		if (camera == null || !camera.isInitialized()) {
			return true;
		}
		Frustum f = camera.getCullFrustum();
		Matrix4f m = ((FrustumAccessor) f).chloride$graphMatrix();
		if (!boxKeyValid || !boxKey.equals(m)) {
			boxKey.set(m);
			boxPlanes.set(m, false);
			boxKeyValid = true;
		}
		double cx = f.getCamX(), cy = f.getCamY(), cz = f.getCamZ();
		int r = boxPlanes.intersectAab((float) (minX - cx), (float) (minY - cy), (float) (minZ - cz), (float) (maxX - cx), (float) (maxY - cy),
				(float) (maxZ - cz));
		return r == FrustumIntersection.INSIDE || r == FrustumIntersection.INTERSECT;
	}

	@Override
	@RenderThread
	public void invalidate() {
		keyValid = false;
		guardValid = false;
		boxKeyValid = false;
		listDirty = true;
		graph.requestFull();
	}

	/** The graph threw: Chunk Culling is vetoed for the session and vanilla's list answers from this frame on. */
	private void fail(Throwable t) {
		if (!broken) {
			broken = true;
			ChlorideConfig.LOG.error("Chloride graph: the visibility graph failed – falling back to vanilla visibility", t);
			features.fail(Feature.OWN_GRAPH, t);
		}
		keyValid = false;
		guardValid = false;
		listDirty = true;
	}

	// ------------------------------------------------------------------ triggers

	/** Whether vanilla's search will be started over once new sections stop arriving (tests: the world has not settled). */
	@RenderThread
	public boolean vanillaRefreshPending() {
		return refreshPending;
	}

	/**
	 * Vanilla's search is incremental between camera moves: a section that gets its first mesh is searched on from, and
	 * a far neighbour (more than 60 blocks out) is only entered when every section of its line-of-sight walk towards the
	 * camera already has a search node. While chunks arrive and are built in a burst – a render-distance rise or F3+A
	 * with the camera at rest – that walk often crosses sections the search has not reached yet; the neighbour is
	 * dropped, and only a full search (a new 8-block camera cell) looks again. Its sections are then never listed and so
	 * never built: the far tree crown missing at the horizon after render distance 12 → 20 (docs/06 kap. 3 and 8).
	 *
	 * <p>So once sections stop getting their first mesh for {@link #VANILLA_REFRESH_QUIET_NANOS} (at rest: once the burst
	 * is built, {@link #VANILLA_REFRESH_BUILT_NANOS}), vanilla's own search is started over – what moving the camera by 8
	 * blocks would do. It runs on vanilla's background thread and lists what vanilla's strict search lists from here with
	 * the burst built: the dropped sections, and nothing vanilla would not list after a camera move (docs/06 kap. 8.3:
	 * building what Chloride's looser graph reaches drew hidden caves). If that lists new sections, their first meshes
	 * start the next round; at rest it stops after the last of them.
	 * Chloride's own graph is not touched.
	 */
	private void refreshVanillaSearch() {
		refreshPending = false;
		Minecraft mc = Minecraft.getInstance();
		if (mc.levelRenderer != null && mc.level != null) {
			mc.levelRenderer.sectionOcclusionGraph().invalidate();
			statVanillaRefreshes.increment();
		}
	}

	/** Vanilla rebuilt or cleared its visible list. */
	void markVanillaListChanged() {
		listDirty = true;
		listVersion++;
	}

	/**
	 * Vanilla's own search found an uncompiled section to be air and swapped the empty mesh in directly – no mesh is
	 * published for that, and it happens on vanilla's search thread as often as on the render thread. Queued, applied
	 * at the next {@link #update} when the slot still holds the same section.
	 */
	@AnyThread
	void vanillaMarkedEmpty(int slot) {
		int generation = slots.generation(slot);
		synchronized (markLock) {
			if (markCount + 2 > marks.length) {
				marks = Arrays.copyOf(marks, marks.length * 2);
			}
			marks[markCount++] = slot;
			marks[markCount++] = generation;
		}
		marksPending = true;
	}

	private void drainMarks() {
		if (!marksPending) {
			return;
		}
		int[] taken;
		int n;
		synchronized (markLock) {
			marksPending = false;
			taken = marks;
			n = markCount;
			if (marksBack.length < taken.length) {
				marksBack = new int[taken.length];
			}
			marks = marksBack;
			marksBack = taken;
			markCount = 0;
		}
		for (int i = 0; i < n; i += 2) {
			int slot = taken[i];
			if (slots.generation(slot) == taken[i + 1] && slots.nodeOf(slot) != SectionSlots.NO_NODE) {
				graph.markEmpty(slot);
			}
		}
	}

	@Override
	public void onCapacity(int newCapacity) {
		listDirty = true;
		set.ensureSlotCapacity(newCapacity);
		try {
			graph.ensureCapacity(newCapacity);
		} catch (Throwable t) {
			fail(t);
		}
	}

	@Override
	public void onSlotAssigned(int slot, long sectionNode) {
		listDirty = true;
		set.forget(slot);
		try {
			graph.assign(slot, sectionNode);
		} catch (Throwable t) {
			fail(t);
		}
	}

	@Override
	public void onSlotCleared(int slot) {
		listDirty = true;
		set.forget(slot);
		try {
			graph.remove(slot);
		} catch (Throwable t) {
			fail(t);
		}
	}

	@Override
	public void onMeshPublished(int slot, @Nullable MeshMeta meta) {
		listDirty = true;
		try {
			if (VANILLA_REFRESH && graph.neverBuilt(slot)) {
				refreshPending = true;
				lastFirstMesh = System.nanoTime();
			}
			graph.publish(slot, meta);
		} catch (Throwable t) {
			fail(t);
		}
	}

	@Override
	public void onAllChanged() {
		listDirty = true;
		graph.requestFull();
	}

	@Override
	public void onLevelChanged(@Nullable ClientLevel level) {
		invalidate();
	}

	// ------------------------------------------------------------------ block entities

	/**
	 * For {@code LevelExtractor.extractVisibleBlockEntities}: the sections of vanilla's visible list that have block
	 * entities, in the same order. Vanilla walks every visible section each frame only to find the few that have any;
	 * this list is rebuilt only when vanilla's list or the set of sections with block entities changed. Vanilla's own
	 * loop body (fade-in test, the section's current block entities) still runs on what is returned, so a section
	 * listed without block entities costs nothing but one look.
	 *
	 * @return {@code all} itself when Chunk Culling is off or the graph failed
	 */
	@RenderThread
	ObjectArrayList<SectionRenderDispatcher.RenderSection> blockEntitySections(ObjectArrayList<SectionRenderDispatcher.RenderSection> all) {
		if (broken || !features.on(Feature.OWN_GRAPH)) {
			return all;
		}
		try {
			int n = all.size();
			Object[] elements = all.elements();
			Object first = n > 0 ? elements[0] : null, last = n > 0 ? elements[n - 1] : null;
			int graphVersion = graph.blockEntityVersion();
			if (blockEntitySource != all || blockEntitySize != n || blockEntityFirst != first || blockEntityLast != last
					|| blockEntityListVersion != listVersion || blockEntityGraphVersion != graphVersion) {
				ObjectArrayList<SectionRenderDispatcher.RenderSection> out = blockEntityList;
				out.clear();
				for (int i = 0; i < n; i++) {
					SectionRenderDispatcher.RenderSection s = (SectionRenderDispatcher.RenderSection) elements[i];
					if (graph.hasBlockEntities(s.index)) {
						out.add(s);
					}
				}
				blockEntitySource = all;
				blockEntitySize = n;
				blockEntityFirst = first;
				blockEntityLast = last;
				blockEntityListVersion = listVersion;
				blockEntityGraphVersion = graphVersion;
				blockEntityRebuilds++;
			}
			return blockEntityList;
		} catch (Throwable t) {
			fail(t);
			return all;
		}
	}

	// ------------------------------------------------------------------ F3 and tests

	void appendDebug(List<String> lines) {
		long total = recomputes + cacheHits;
		String mode = lastMode == MODE_GRAPH ? "own" : lastMode == MODE_TIGHT ? "vanilla+" : "vanilla";
		lines.add(String.format(Locale.ROOT,
				"Chloride graph [%s]: %d/%d sections (occluded -%d, frustum -%d, empty -%d, fog -%d) v%d · search %d full %d incr · cache %d%% · %.1f µs", mode,
				set.count(), lastTotal, lastOccluded, lastFrustumCulled, lastEmptyCulled, lastFogCulled, set.version(), graph.fullRuns(),
				graph.incrementalRuns(), total == 0 ? 0 : cacheHits * 100 / total, lastNanos / 1000.0));
	}

	/** The camera of the last {@link #update}, or null before the first frame. */
	public @Nullable CameraRenderState lastCamera() {
		return lastCamera;
	}

	/** Who answered the last frame: {@link #MODE_GRAPH}, {@link #MODE_TIGHT} or {@link #MODE_VANILLA}. */
	public int lastMode() {
		return lastMode;
	}

	/** Frames whose set was cut again (the view and fog pass, or the walk over vanilla's list). */
	public long recomputes() {
		return recomputes;
	}

	/** Frames answered from the cache. */
	public long cacheHits() {
		return cacheHits;
	}

	/**
	 * Of the cache hits, the frames whose camera had turned or moved but stayed inside the guard band of the set – 0
	 * unless {@link #guardBand()}.
	 */
	public long guardHits() {
		return guardHits;
	}

	/** {@code -Dchloride.graphGuard=true}: the set is cut with a guard band instead of to every frame's view. */
	public static boolean guardBand() {
		return GUARD;
	}

	/** The last computed set of the own graph was cut to the view from the eye (not to vanilla's backed-off frustum). */
	public boolean lastViewExact() {
		return lastViewExact;
	}

	/** The sine of the angle the last frame's view was opened by for bobbing, damage tilt and nausea (negative: too far, see {@link #lastViewExact}). */
	public float lastViewTurn() {
		return viewTurn;
	}

	/** Blocks kept around the last frame's view: {@link #VIEW_MARGIN} plus the eye's shift from view bobbing. */
	public float lastViewMargin() {
		return viewMargin;
	}

	/** Full searches of the own graph (camera in a new section, render distance, lost connectivity). */
	public long fullRebuilds() {
		return graph.fullRuns();
	}

	/** Searches that only continued from newly published meshes. */
	public long incrementalRuns() {
		return graph.incrementalRuns();
	}

	/** Nanoseconds of the last full search. */
	public long lastFullNanos() {
		return graph.lastFullNanos();
	}

	/** Sections considered in the last computed frame: all with geometry (own graph) or vanilla's list (fallbacks). */
	public int lastTotal() {
		return lastTotal;
	}

	/** Own graph: sections with geometry no ray from the camera's section reaches. */
	public int lastOccluded() {
		return lastOccluded;
	}

	public int lastFrustumCulled() {
		return lastFrustumCulled;
	}

	public int lastEmptyCulled() {
		return lastEmptyCulled;
	}

	public int lastFogCulled() {
		return lastFogCulled;
	}

	/** Nanoseconds of the last {@link #update}. */
	public long lastNanos() {
		return lastNanos;
	}

	/** Times the block-entity section list was rebuilt. */
	public long blockEntityRebuilds() {
		return blockEntityRebuilds;
	}

	/** Test hook: the next {@link #update} runs the frustum and fog pass again (the search is left alone). */
	public void invalidateFrame() {
		keyValid = false;
		guardValid = false;
	}

	/** Test hook: what the graph knows of the slot – bit 1 live, 2 open air, 4 compiled, 8 geometry, 16 block entities. */
	public int mirrorFlags(int slot) {
		return graph.flags(slot);
	}

	/** Test hook: the slot's effective 36-bit face connectivity (0 uncompiled, all bits for open air). */
	public long mirrorConnectivity(int slot) {
		return graph.connectivity(slot);
	}

	/** Test hook: the own graph's search can see the slot from the camera's section (any view direction). */
	public boolean reachable(int slot) {
		return graph.active(slot);
	}

	/** The state of the own graph in one line, for logs. */
	public String describeGraph() {
		return graph.describe();
	}

	/** Test hook: the search has work waiting (a full search is due or published meshes are queued). */
	public boolean searchPending() {
		return graph.pending() || marksPending;
	}
}
