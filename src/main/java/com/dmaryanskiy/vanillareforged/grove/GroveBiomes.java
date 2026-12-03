package com.dmaryanskiy.vanillareforged.grove;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import com.dmaryanskiy.vanillareforged.VanillaReforged;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** Claims are surface-based; writes are coalesced at Minecraft's native biome resolution. */
public final class GroveBiomes {
	public static final ResourceKey<Biome> ANCIENT_GROVE = ResourceKey.create(Registries.BIOME, VanillaReforged.id("ancient_grove"));
	private static final class Walk {
		final Iterable<BlockPos> source;
		Iterator<BlockPos> iterator;

		Walk(Iterable<BlockPos> source) {
			this.source = source;
			iterator = source.iterator();
		}
	}

	private final ServerLevel level;
	private final GroveData data;
	private final GroveGraph graph;
	private final Map<BlockPos, Set<BlockPos>> claims = new HashMap<>();
	private final Map<Long, Set<BlockPos>> claimedChunks = new HashMap<>();
	private final Map<Long, Set<BlockPos>> originalChunks = new HashMap<>();
	private final Set<BlockPos> pending = new LinkedHashSet<>();
	private final ArrayDeque<Walk> walks = new ArrayDeque<>();
	private final Map<Iterable<BlockPos>, Walk> walking = new IdentityHashMap<>();

	public GroveBiomes(ServerLevel level, GroveData data, GroveGraph graph) {
		this.level = level;
		this.data = data;
		this.graph = graph;
		for (BlockPos quart : data.originalBiomes.keySet()) {
			originalChunks.computeIfAbsent(chunk(quart), key -> new HashSet<>()).add(quart);
		}
		for (BlockPos p : graph.samples().keySet()) {
			track(p, true);
		}
	}

	public void enqueue(Iterable<BlockPos> positions) {
		Walk walk = walking.get(positions);
		if (walk == null) {
			walk = new Walk(positions);
			walking.put(positions, walk);
			walks.add(walk);
		} else {
			walk.iterator = positions.iterator();
		}
	}

	public void track(BlockPos ground, boolean present) {
		for (BlockPos quart : cells(ground)) {
			if (present) {
				claims.computeIfAbsent(quart, key -> new HashSet<>()).add(ground);
				claimedChunks.computeIfAbsent(chunk(quart), key -> new HashSet<>()).add(quart);
			} else {
				Set<BlockPos> values = claims.get(quart);
				if (values != null) {
					values.remove(ground);
					if (values.isEmpty()) {
						claims.remove(quart);
						Set<BlockPos> chunkCells = claimedChunks.get(chunk(quart));
						chunkCells.remove(quart);
						if (chunkCells.isEmpty()) {
							claimedChunks.remove(chunk(quart));
						}
					}
				}
			}
			pending.add(quart);
		}
	}

	public void chunkLoaded(int x, int z) {
		long key = ChunkPos.pack(x, z);
		pending.addAll(claimedChunks.getOrDefault(key, Set.of()));
		pending.addAll(originalChunks.getOrDefault(key, Set.of()));
	}

	public void tick(int walkBudget, int writeBudget) {
		for (int i = 0; i < walkBudget && !walks.isEmpty(); i++) {
			Walk walk = walks.peek();
			if (walk.iterator.hasNext()) {
				pending.addAll(cells(walk.iterator.next()));
			} else {
				walks.remove();
				walking.remove(walk.source);
			}
		}
		Map<LevelChunk, Map<Integer, Map<BlockPos, Holder<Biome>>>> writes = new HashMap<>();
		for (int i = 0; i < writeBudget && !pending.isEmpty(); i++) {
			Iterator<BlockPos> it = pending.iterator();
			BlockPos quart = it.next();
			it.remove();
			var chunk = level.getChunk(quart.getX() >> 2, quart.getZ() >> 2, ChunkStatus.FULL, false);
			if (!(chunk instanceof LevelChunk loaded) || level.isOutsideBuildHeight(QuartPos.toBlock(quart.getY()))) {
				continue;
			}
			boolean restored = restored(quart);
			var registry = level.registryAccess().lookupOrThrow(Registries.BIOME);
			Holder<Biome> current = loaded.getNoiseBiome(quart.getX(), quart.getY(), quart.getZ());
			Identifier original = data.originalBiomes.get(quart);
			Holder<Biome> desired;
			if (restored) {
				desired = registry.getOrThrow(ANCIENT_GROVE);
				if (original == null && !current.is(ANCIENT_GROVE)) {
					data.originalBiomes.put(quart, current.unwrapKey().orElseThrow().identifier());
					originalChunks.computeIfAbsent(chunk(quart), key -> new HashSet<>()).add(quart);
					data.setDirty();
				}
			} else {
				if (original == null) {
					continue;
				}
				var source = registry.get(ResourceKey.create(Registries.BIOME, original));
				if (source.isEmpty()) {
					continue;
				}
				// Relinquish cells edited by another system instead of overwriting its new biome.
				desired = current.is(ANCIENT_GROVE) ? source.get() : current;
				data.originalBiomes.remove(quart);
				Set<BlockPos> originals = originalChunks.get(chunk(quart));
				originals.remove(quart);
				if (originals.isEmpty()) {
					originalChunks.remove(chunk(quart));
				}
				data.setDirty();
			}
			if (!current.equals(desired)) {
				int section = loaded.getSectionIndex(QuartPos.toBlock(quart.getY()));
				writes.computeIfAbsent(loaded, key -> new HashMap<>())
						.computeIfAbsent(section, key -> new HashMap<>()).put(quart, desired);
			}
		}
		for (var chunkWrite : writes.entrySet()) {
			LevelChunk chunk = chunkWrite.getKey();
			for (var sectionWrite : chunkWrite.getValue().entrySet()) {
				var section = chunk.getSection(sectionWrite.getKey());
				var before = section.getBiomes();
				Map<BlockPos, Holder<Biome>> changes = sectionWrite.getValue();
				section.fillBiomesFromNoise((x, y, z) -> changes.getOrDefault(new BlockPos(x, y, z), before.get(x & 3, y & 3, z & 3)),
						chunk.getPos().x() * 4, chunk.getSectionYFromSectionIndex(sectionWrite.getKey()) * 4, chunk.getPos().z() * 4);
			}
			chunk.markUnsaved();
		}
		if (!writes.isEmpty()) {
			level.getChunkSource().chunkMap.resendBiomesForChunks(new java.util.ArrayList<>(writes.keySet()));
		}
	}

	private boolean restored(BlockPos quart) {
		int closest = Integer.MAX_VALUE;
		boolean restored = false;
		int center = QuartPos.toBlock(quart.getY()) + 2;
		for (BlockPos ground : claims.getOrDefault(quart, Set.of())) {
			int distance = Math.abs(ground.getY() - center);
			if (distance < closest) {
				closest = distance;
				restored = graph.at(ground).stage() > 0;
			} else if (distance == closest) {
				restored |= graph.at(ground).stage() > 0;
			}
		}
		return restored;
	}

	public boolean settled() {
		return pending.isEmpty() && walks.isEmpty();
	}

	private static Set<BlockPos> cells(BlockPos ground) {
		Set<BlockPos> result = new HashSet<>();
		for (int dy : new int[]{0, 3}) {
			result.add(new BlockPos(QuartPos.fromBlock(ground.getX()), QuartPos.fromBlock(ground.getY() + dy), QuartPos.fromBlock(ground.getZ())));
		}
		return result;
	}

	private static long chunk(BlockPos quart) {
		return ChunkPos.pack(quart.getX() >> 2, quart.getZ() >> 2);
	}
}
