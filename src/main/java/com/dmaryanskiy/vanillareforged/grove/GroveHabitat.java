package com.dmaryanskiy.vanillareforged.grove;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;

/** Last-known terrain and roots remain available while their chunks are unloaded. */
public final class GroveHabitat {
	private final GroveSettings settings;
	private final Map<BlockPos, String> roots;
	private final Set<BlockPos> ground;
	private final Map<Long, NavigableMap<Integer, String>> rootColumns = new HashMap<>();
	private final Map<Long, NavigableSet<Integer>> groundColumns = new HashMap<>();
	private final Map<Long, Set<BlockPos>> chunkRoots = new HashMap<>();
	private final Set<BlockPos> terrainQueue = new LinkedHashSet<>();
	private final Set<BlockPos> sampleQueue = new LinkedHashSet<>();

	public GroveHabitat(GroveSettings settings, Map<BlockPos, String> roots, Set<BlockPos> ground) {
		this.settings = settings;
		this.roots = roots;
		this.ground = ground;
		roots.forEach(this::indexRoot);
		for (BlockPos p : ground) {
			groundColumns.computeIfAbsent(column(p), key -> new TreeSet<>()).add(p.getY());
			sampleQueue.add(p);
		}
	}

	public boolean setRoot(BlockPos pos, String species) {
		pos = pos.immutable();
		String old = roots.get(pos);
		if (java.util.Objects.equals(old, species)) {
			return false;
		}
		if (old != null) {
			roots.remove(pos);
			NavigableMap<Integer, String> values = rootColumns.get(column(pos));
			values.remove(pos.getY());
			if (values.isEmpty()) {
				rootColumns.remove(column(pos));
			}
			Set<BlockPos> chunk = chunkRoots.get(chunk(pos));
			chunk.remove(pos);
			if (chunk.isEmpty()) {
				chunkRoots.remove(chunk(pos));
			}
		}
		if (species != null) {
			roots.put(pos, species);
			indexRoot(pos, species);
		}
		refreshAround(pos);
		dirtyAround(pos);
		return true;
	}

	private void indexRoot(BlockPos p, String species) {
		rootColumns.computeIfAbsent(column(p), key -> new TreeMap<>()).put(p.getY(), species);
		chunkRoots.computeIfAbsent(chunk(p), key -> new java.util.HashSet<>()).add(p);
	}

	public Set<BlockPos> rootsInChunk(int x, int z) {
		return chunkRoots.getOrDefault(ChunkPos.pack(x, z), Set.of());
	}

	public boolean interested(BlockPos p) {
		return needed(p, 2 * settings.heightLimit() + 1);
	}

	public boolean needed(BlockPos p) {
		return needed(p, 2 * settings.heightLimit());
	}

	private boolean needed(BlockPos p, int vertical) {
		if (roots.isEmpty()) {
			return false;
		}
		for (int dx = -2; dx <= 2; dx++) {
			for (int dz = -2; dz <= 2; dz++) {
				NavigableMap<Integer, String> values = rootColumns.get(ChunkPos.pack(p.getX() + dx, p.getZ() + dz));
				Integer y = values == null ? null : values.ceilingKey(p.getY() - vertical);
				if (y != null && y <= p.getY() + vertical) {
					return true;
				}
			}
		}
		return false;
	}

	public void refreshAround(BlockPos root) {
		for (BlockPos p : BlockPos.betweenClosed(root.offset(-2, -2 * settings.heightLimit(), -2),
				root.offset(2, 2 * settings.heightLimit(), 2))) {
			terrainQueue.add(p.immutable());
		}
	}

	public void terrainChanged(BlockPos pos) {
		terrainQueue.add(pos.immutable());
		terrainQueue.add(pos.below());
	}

	public boolean setGround(BlockPos pos, boolean present) {
		pos = pos.immutable();
		if (present == ground.contains(pos)) {
			return false;
		}
		if (present) {
			ground.add(pos);
			groundColumns.computeIfAbsent(column(pos), key -> new TreeSet<>()).add(pos.getY());
		} else {
			ground.remove(pos);
			NavigableSet<Integer> heights = groundColumns.get(column(pos));
			heights.remove(pos.getY());
			if (heights.isEmpty()) {
				groundColumns.remove(column(pos));
			}
		}
		dirtyAround(pos);
		return true;
	}

	private void dirtyAround(BlockPos pos) {
		for (BlockPos p : BlockPos.betweenClosed(pos.offset(-1, -settings.heightLimit(), -1),
				pos.offset(1, settings.heightLimit(), 1))) {
			sampleQueue.add(p.immutable());
		}
	}

	public BlockPos nearest(int x, int z, int y) {
		NavigableSet<Integer> heights = groundColumns.get(ChunkPos.pack(x, z));
		if (heights == null) {
			return null;
		}
		Integer low = heights.floor(y);
		Integer high = heights.ceiling(y);
		Integer best = low == null ? high : high == null || y - low <= high - y ? low : high;
		return best != null && Math.abs(best - y) <= settings.heightLimit() ? new BlockPos(x, best, z) : null;
	}

	public GroveGraph.Sample sample(BlockPos pos) {
		if (!ground.contains(pos)) {
			return null;
		}
		List<BlockPos> window = new ArrayList<>(9);
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				BlockPos p = nearest(pos.getX() + dx, pos.getZ() + dz, pos.getY());
				if (p != null) {
					window.add(p);
				}
			}
		}
		int min = Integer.MAX_VALUE;
		int max = Integer.MIN_VALUE;
		double value = 0;
		int covered = 0;
		for (BlockPos p : window) {
			min = Math.min(min, p.getY());
			max = Math.max(max, p.getY());
			String root = roots.get(p);
			if (root != null) {
				value += settings.weight(root);
				covered++;
			}
		}
		if (max - min > settings.heightLimit() || value - settings.emptyGroundPenalty() * (9 - covered) <= 1.0e-9) {
			return null;
		}
		return new GroveGraph.Sample(roots.get(pos), roots.containsKey(pos));
	}

	public BlockPos pollTerrain() {
		return poll(terrainQueue);
	}

	public BlockPos pollSample() {
		return poll(sampleQueue);
	}

	public boolean terrainPending() {
		return !terrainQueue.isEmpty();
	}

	public boolean settled() {
		return terrainQueue.isEmpty() && sampleQueue.isEmpty();
	}

	private static BlockPos poll(Set<BlockPos> queue) {
		var iterator = queue.iterator();
		if (!iterator.hasNext()) {
			return null;
		}
		BlockPos pos = iterator.next();
		iterator.remove();
		return pos;
	}

	private static long column(BlockPos pos) {
		return ChunkPos.pack(pos.getX(), pos.getZ());
	}

	private static long chunk(BlockPos pos) {
		return ChunkPos.pack(pos.getX() >> 4, pos.getZ() >> 4);
	}
}
