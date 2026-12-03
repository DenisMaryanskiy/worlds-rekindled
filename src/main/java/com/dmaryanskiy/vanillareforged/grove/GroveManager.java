package com.dmaryanskiy.vanillareforged.grove;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

public final class GroveManager {
	private static final int SCAN_BUDGET = 2048;
	private static final int TERRAIN_BUDGET = 256;
	private static final int SAMPLE_BUDGET = 256;
	private static final int GRAPH_BUDGET = 512;
	private static final int BIOME_BUDGET = 32;
	private final ServerLevel level;
	private final GroveData data;
	private final GroveHabitat habitat;
	private final GroveGraph graph;
	private final GroveBiomes biomes;
	private final ArrayDeque<Scan> scans = new ArrayDeque<>();
	private final Set<Long> queuedSections = new HashSet<>();
	private final Set<BlockPos> refreshRoots = new LinkedHashSet<>();
	private final ArrayDeque<BlockPos> oldGround;
	private final Set<Long> loadedChunks = new LinkedHashSet<>();
	private long ticks;

	public GroveManager(ServerLevel level, GroveSettings settings) {
		this.level = level;
		data = level.getDataStorage().computeIfAbsent(GroveData.TYPE);
		habitat = new GroveHabitat(settings, data.roots, data.ground);
		graph = new GroveGraph(settings, this::conversionChanged);
		data.attach(graph);
		biomes = new GroveBiomes(level, data, graph);
		refreshRoots.addAll(data.roots.keySet());
		oldGround = new ArrayDeque<>(data.ground);
	}

	private void conversionChanged(Iterable<BlockPos> points) {
		biomes.enqueue(points);
	}

	public void changed(BlockPos pos, BlockState before, BlockState after) {
		if (GrovePlants.ancient(before) || GrovePlants.ancient(after)) {
			readRoot(GrovePlants.upper(before) || GrovePlants.upper(after) ? pos.below() : pos);
		}
		if (habitat.interested(pos)) {
			habitat.terrainChanged(pos);
		}
	}

	private void readRoot(BlockPos plant) {
		var chunk = level.getChunk(plant.getX() >> 4, plant.getZ() >> 4, ChunkStatus.FULL, false);
		if (chunk == null || level.isOutsideBuildHeight(plant)) {
			return;
		}
		if (habitat.setRoot(plant.below(), GrovePlants.species(chunk.getBlockState(plant)))) {
			data.setDirty();
		}
	}

	public void chunkLoaded(LevelChunk chunk) {
		long key = chunk.getPos().pack();
		loadedChunks.add(key);
		queueScans(chunk);
		biomes.chunkLoaded(chunk.getPos().x(), chunk.getPos().z());
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				for (BlockPos root : habitat.rootsInChunk(chunk.getPos().x() + dx, chunk.getPos().z() + dz)) {
					if (root.getX() >= chunk.getPos().getMinBlockX() - 2 && root.getX() <= chunk.getPos().getMaxBlockX() + 2
							&& root.getZ() >= chunk.getPos().getMinBlockZ() - 2 && root.getZ() <= chunk.getPos().getMaxBlockZ() + 2) {
						refreshRoots.add(root);
					}
				}
			}
		}
	}

	public void chunkUnloaded(LevelChunk chunk) {
		loadedChunks.remove(chunk.getPos().pack());
	}

	private void queueScans(LevelChunk chunk) {
		Set<Integer> savedSections = new HashSet<>();
		for (BlockPos root : habitat.rootsInChunk(chunk.getPos().x(), chunk.getPos().z())) {
			savedSections.add(SectionPos.blockToSectionCoord(root.getY() + 1));
		}
		for (int i = 0; i < chunk.getSections().length; i++) {
			int sectionY = chunk.getSectionYFromSectionIndex(i);
			if (savedSections.contains(sectionY) || chunk.getSection(i).maybeHas(GrovePlants::ancient)) {
				long id = SectionPos.asLong(chunk.getPos().x(), sectionY, chunk.getPos().z());
				if (queuedSections.add(id)) {
					scans.add(new Scan(id));
				}
			}
		}
	}

	public void tick() {
		if (++ticks % 20 == 0 && scans.isEmpty() && !loadedChunks.isEmpty()) {
			var iterator = loadedChunks.iterator();
			long key = iterator.next();
			iterator.remove();
			loadedChunks.add(key);
			var chunk = level.getChunk(ChunkPos.getX(key), ChunkPos.getZ(key), ChunkStatus.FULL, false);
			if (chunk instanceof LevelChunk loaded) {
				queueScans(loaded);
			}
		}
		for (int i = 0; i < SCAN_BUDGET && !scans.isEmpty(); i++) {
			Scan scan = scans.peek();
			if (scan.step()) {
				scans.remove();
				queuedSections.remove(scan.section);
			}
		}
		for (int i = 0; i < 2 && !refreshRoots.isEmpty(); i++) {
			var iterator = refreshRoots.iterator();
			BlockPos root = iterator.next();
			iterator.remove();
			habitat.refreshAround(root);
		}
		for (int i = 0; i < 64 && !oldGround.isEmpty(); i++) {
			habitat.terrainChanged(oldGround.remove());
		}
		for (int i = 0; i < TERRAIN_BUDGET; i++) {
			BlockPos p = habitat.pollTerrain();
			if (p == null) {
				break;
			}
			if (!habitat.needed(p)) {
				if (habitat.setGround(p, false)) {
					data.setDirty();
				}
				continue;
			}
			var chunk = level.getChunk(p.getX() >> 4, p.getZ() >> 4, ChunkStatus.FULL, false);
			if (chunk != null && !level.isOutsideBuildHeight(p) && !level.isOutsideBuildHeight(p.above())) {
				BlockState soil = chunk.getBlockState(p);
				BlockState above = chunk.getBlockState(p.above());
				boolean valid = soil.is(GrovePlants.SOIL) && above.getFluidState().isEmpty()
						&& !above.isCollisionShapeFullBlock(level, p.above());
				if (habitat.setGround(p, valid)) {
					data.setDirty();
				}
			}
		}
		if (!habitat.terrainPending()) {
			for (int i = 0; i < SAMPLE_BUDGET; i++) {
				BlockPos pos = habitat.pollSample();
				if (pos == null) {
					break;
				}
				GroveGraph.Sample before = graph.sampleAt(pos);
				GroveGraph.Sample after = habitat.sample(pos);
				if (!java.util.Objects.equals(before, after)) {
					graph.put(pos, after);
					if ((before == null) != (after == null)) {
						biomes.track(pos, after != null);
					}
					data.setDirty();
				}
			}
			if (graph.tick(GRAPH_BUDGET) > 0) {
				data.setDirty();
			}
		}
		if (scans.isEmpty() && refreshRoots.isEmpty() && oldGround.isEmpty() && habitat.settled() && graph.settled()) {
			biomes.tick(256, BIOME_BUDGET);
		}
	}

	public GroveGraph.Snapshot at(BlockPos pos) {
		BlockPos ground = habitat.nearest(pos.getX(), pos.getZ(), pos.getY() - 1);
		return ground == null ? GroveGraph.Snapshot.EMPTY : graph.at(ground);
	}

	public boolean settled() {
		return scans.isEmpty() && refreshRoots.isEmpty() && oldGround.isEmpty()
				&& habitat.settled() && graph.settled() && biomes.settled();
	}

	public GroveData data() {
		return data;
	}

	private final class Scan {
		final long section;
		int cursor;

		Scan(long section) {
			this.section = section;
		}

		boolean step() {
			var chunk = level.getChunk(SectionPos.x(section), SectionPos.z(section), ChunkStatus.FULL, false);
			if (chunk == null) {
				return true;
			}
			int x = SectionPos.x(section) * 16 + (cursor & 15);
			int z = SectionPos.z(section) * 16 + (cursor >> 4 & 15);
			int y = SectionPos.y(section) * 16 + (cursor >> 8);
			BlockPos pos = new BlockPos(x, y, z);
			BlockState state = chunk.getBlockState(pos);
			if (GrovePlants.ancient(state) && !GrovePlants.upper(state) || data.roots.containsKey(pos.below())) {
				readRoot(pos);
			}
			return ++cursor == 4096;
		}
	}
}
