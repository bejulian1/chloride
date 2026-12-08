package no.chloride.core.impl;

import com.mojang.renderpearl.api.commands.RenderPass;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import no.chloride.core.FrameInfo;
import no.chloride.core.LightOverlay;
import no.chloride.core.MeshContext;
import no.chloride.core.MeshMeta;
import no.chloride.core.MeshTarget;
import no.chloride.core.Rebuilds;
import no.chloride.core.SectionMesher;
import no.chloride.core.SpriteUsage;
import no.chloride.core.StagedMesh;
import no.chloride.core.TerrainDraw;
import no.chloride.core.TerrainStore;
import no.chloride.core.TerrainVertexFormat;
import no.chloride.core.Visibility;
import no.chloride.core.VisibleSet;
import org.joml.Matrix4fc;
import org.jspecify.annotations.Nullable;

/** Core's vanilla fallbacks: what {@link no.chloride.core.Chloride} answers until a module provides the contract. */
public final class Fallbacks {
	private Fallbacks() {
	}

	/** {@code build()} → null: vanilla's compiler builds every section. */
	public static final class VanillaMesher implements SectionMesher {
		private static final MeshContext NO_CONTEXT = () -> {
		};

		@Override
		public MeshContext newContext() {
			return NO_CONTEXT;
		}

		@Override
		public @Nullable MeshMeta build(MeshContext ctx, SectionPos pos, RenderSectionRegion region, MeshTarget target) {
			return null;
		}
	}

	/** {@code prepare()} → null: vanilla prepares the frame; format block28. */
	public static final class VanillaTerrainDraw implements TerrainDraw {
		@Override
		public TerrainVertexFormat format() {
			return Block28Format.INSTANCE;
		}

		@Override
		public @Nullable ChunkSectionsToRender prepare(VisibleSet visible, Matrix4fc modelView, boolean respectTranslucentOrder, FrameInfo frame) {
			return null;
		}

		@Override
		public int drawSections(RenderPass pass, ChunkSectionLayer layer, SectionFilter filter) {
			return 0;
		}
	}

	/** Phase 1 has no own storage. */
	public static final class NoTerrainStore implements TerrainStore {
		@Override
		public StagedMesh stage() {
			throw new UnsupportedOperationException("no TerrainStore provided (phase 2, gpu)");
		}

		@Override
		public void submit(int slot, int generation, StagedMesh mesh, MeshMeta meta) {
			throw new UnsupportedOperationException("no TerrainStore provided (phase 2, gpu)");
		}

		@Override
		public void uploadPending(long budgetBytes, int budgetSections) {
		}

		@Override
		public void remove(int slot) {
		}

		@Override
		public long gpuBytesUsed() {
			return 0;
		}

		@Override
		public long gpuBytesReserved() {
			return 0;
		}
	}

	/** Every sprite counts as used: vanilla animates everything. */
	public static final class AllSprites implements SpriteUsage {
		@Override
		public int animatedId(TextureAtlasSprite sprite) {
			return -1;
		}

		@Override
		public int animatedCount() {
			return 0;
		}

		@Override
		public void pin(TextureAtlasSprite sprite) {
		}

		@Override
		public void onVisibleSet(VisibleSet visible) {
		}

		@Override
		public void setWholeWorldScope(boolean on) {
		}
	}

	public static final class NoLights implements LightOverlay {
		@Override
		public boolean active() {
			return false;
		}

		@Override
		public int blockLight(int x, int y, int z) {
			return 0;
		}
	}

	/** Vanilla's own rebuild orders. */
	public static final class VanillaRebuilds implements Rebuilds {
		@Override
		public void all() {
			Minecraft.getInstance().levelExtractor.allChanged();
		}

		@Override
		public void section(int sectionX, int sectionY, int sectionZ) {
			Minecraft.getInstance().levelExtractor.setSectionDirty(sectionX, sectionY, sectionZ);
		}

		@Override
		public void blocks(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
			Minecraft.getInstance().levelExtractor.setBlocksDirty(minX, minY, minZ, maxX, maxY, maxZ);
		}
	}

	/**
	 * Mirrors {@code LevelRenderer.visibleSections()} (already front to back), face mask = every bucket. Lazy: the list
	 * is only copied when someone reads the set, so an unused fallback costs nothing per frame.
	 */
	public static final class VanillaVisibility implements Visibility, VisibleSet {
		private int[] slots = new int[0];
		private byte[] masks = new byte[0];
		private int count;
		private int version;
		private long materializedFrame = -1;
		private long frameIndex;
		private @Nullable Frustum frustum;

		@Override
		public VisibleSet update(CameraRenderState camera, FrameInfo frame) {
			frameIndex = frame.index;
			frustum = camera.cullFrustum;
			return this;
		}

		@Override
		public VisibleSet current() {
			return this;
		}

		@Override
		public boolean isSectionDrawn(long sectionNode) {
			LevelRenderer lr = Minecraft.getInstance().levelRenderer;
			BlockPos origin = SectionPos.of(sectionNode).origin();
			return lr.isSectionCompiledAndVisible(origin, 0L);
		}

		@Override
		public boolean isBoxVisible(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
			Frustum f = frustum;
			return f == null || f.isVisible(new AABB(minX, minY, minZ, maxX, maxY, maxZ));
		}

		@Override
		public void invalidate() {
			materializedFrame = -1;
		}

		@Override
		public int version() {
			materialize();
			return version;
		}

		@Override
		public int count() {
			materialize();
			return count;
		}

		@Override
		public int[] slots() {
			materialize();
			return slots;
		}

		@Override
		public byte[] faceMasks() {
			materialize();
			return masks;
		}

		private void materialize() {
			if (materializedFrame == frameIndex) {
				return;
			}
			materializedFrame = frameIndex;
			ObjectArrayList<SectionRenderDispatcher.RenderSection> list = Minecraft.getInstance().levelRenderer.visibleSections();
			int n = list.size();
			boolean changed = n != count;
			if (slots.length < n) {
				int cap = Math.max(n, slots.length * 2);
				slots = Arrays.copyOf(slots, cap);
				masks = Arrays.copyOf(masks, cap);
			}
			for (int i = 0; i < n; i++) {
				int s = list.get(i).index;
				if (slots[i] != s) {
					slots[i] = s;
					changed = true;
				}
				masks[i] = MeshMeta.ALL_FACES;
			}
			count = n;
			if (changed) {
				version++;
			}
		}
	}
}
