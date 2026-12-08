package no.chloride.gpu.mixin;

import com.mojang.blaze3d.vertex.StagingBuffer;
import com.mojang.blaze3d.vertex.UberGpuBuffer;
import com.mojang.renderpearl.api.device.GpuDevice;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import no.chloride.gpu.UploadBudget;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Staged buffers that can wait for a later frame ({@link UploadBudget}). A waiting buffer is out of vanilla's sight;
 * when its turn comes it is staged again, alone, and vanilla's own {@code uploadStagedAllocations} copies it – so
 * freeing the old allocation, finding room, the copy and the callback all stay vanilla's. Every call is made under the
 * dispatcher's copy lock, like every other access to these maps.
 */
@Mixin(UberGpuBuffer.class)
abstract class UberGpuBufferMixin implements UploadBudget.Staged {
	@Shadow
	@Final
	private Object2ObjectOpenHashMap<Object, Object> stagedAllocations;
	@Shadow
	@Final
	private ObjectOpenHashSet<Object> skippedStagedAllocations;
	@Unique
	private final Object2ObjectOpenHashMap<Object, Object> chloride$gpu$waiting = new Object2ObjectOpenHashMap<>();

	@Shadow
	public abstract boolean uploadStagedAllocations(GpuDevice gpuDevice, StagingBuffer.Uploader uploader);

	@Unique
	private static void chloride$gpu$release(Object entry) {
		((StagedEntryAccess) entry).chloride$gpu$buffer().close();
	}

	@Override
	public void chloride$gpu$stash(UploadBudget.Lane lane) {
		if (!stagedAllocations.isEmpty()) {
			for (Object2ObjectMap.Entry<Object, Object> staged : stagedAllocations.object2ObjectEntrySet()) {
				Object key = staged.getKey();
				if (skippedStagedAllocations.contains(key)) {
					chloride$gpu$release(staged.getValue());   // its mesh was dropped after it was staged: vanilla would skip it too
					continue;
				}
				Object older = chloride$gpu$waiting.put(key, staged.getValue());
				if (older != null) {
					chloride$gpu$release(older);
				}
				lane.enqueue(key);
			}
			stagedAllocations.clear();
		}
		// vanilla empties this set in every frame's upload; a buffer nothing goes up in this frame would keep every
		// released mesh in it. Whatever it named is dealt with: staged buffers above, waiting ones in removeAllocation.
		if (!skippedStagedAllocations.isEmpty()) {
			skippedStagedAllocations.clear();
		}
	}

	@Override
	public long chloride$gpu$upload(Object key, GpuDevice device, StagingBuffer.Uploader uploader) {
		if (chloride$gpu$waiting.isEmpty()) {
			return -1L;
		}
		Object entry = chloride$gpu$waiting.remove(key);
		if (entry == null) {
			return -1L;
		}
		long bytes = ((StagedEntryAccess) entry).chloride$gpu$buffer().size();
		stagedAllocations.put(key, entry);
		return uploadStagedAllocations(device, uploader) ? bytes | UploadBudget.RESIZED : bytes;
	}

	@Override
	public void chloride$gpu$restore() {
		if (chloride$gpu$waiting.isEmpty()) {
			return;
		}
		for (Object2ObjectMap.Entry<Object, Object> waiting : chloride$gpu$waiting.object2ObjectEntrySet()) {
			if (stagedAllocations.containsKey(waiting.getKey())) {
				chloride$gpu$release(waiting.getValue());   // a newer buffer for the same mesh has been staged since
			} else {
				stagedAllocations.put(waiting.getKey(), waiting.getValue());
			}
		}
		chloride$gpu$waiting.clear();
	}

	@Override
	public int chloride$gpu$waiting() {
		return chloride$gpu$waiting.size();
	}

	@Override
	public boolean chloride$gpu$waits(Object key) {
		return chloride$gpu$waiting.containsKey(key);
	}

	@Override
	public long chloride$gpu$waitingBytes(Object key) {
		if (chloride$gpu$waiting.isEmpty()) {
			return -1L;
		}
		Object entry = chloride$gpu$waiting.get(key);
		return entry == null ? -1L : ((StagedEntryAccess) entry).chloride$gpu$buffer().size();
	}

	/** The mesh is let go while its buffer waits: the buffer will never be needed. */
	@Inject(method = "removeAllocation", at = @At("HEAD"))
	private void chloride$gpu$dropWaiting(Object allocationKey, CallbackInfo ci) {
		if (!chloride$gpu$waiting.isEmpty()) {
			Object entry = chloride$gpu$waiting.remove(allocationKey);
			if (entry != null) {
				chloride$gpu$release(entry);
			}
		}
	}

	@Inject(method = "close", at = @At("HEAD"))
	private void chloride$gpu$closeWaiting(CallbackInfo ci) {
		for (Object entry : chloride$gpu$waiting.values()) {
			chloride$gpu$release(entry);
		}
		chloride$gpu$waiting.clear();
	}
}
