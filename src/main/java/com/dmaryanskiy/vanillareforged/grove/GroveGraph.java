package com.dmaryanskiy.vanillareforged.grove;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Surface topology and scores only: this graph never reads or loads world chunks. */
public final class GroveGraph {
	public record Sample(String species, boolean covered) {
	}

	public record Snapshot(int stage, double score, int area) {
		public static final Snapshot EMPTY = new Snapshot(0, 0, 0);
	}

	public record StoredGrove(int stage, List<BlockPos> members) {
	}

	private final Map<BlockPos, Node> nodes = new HashMap<>();
	private final Set<Grove> dirtyGroves = Collections.newSetFromMap(new IdentityHashMap<>());
	private final Set<BlockPos> seeds = new LinkedHashSet<>();
	private final GroveSettings settings;
	private final Consumer<Iterable<BlockPos>> conversionChanged;
	private Rebuild rebuild;

	public GroveGraph(GroveSettings settings, Consumer<Iterable<BlockPos>> conversionChanged) {
		this.settings = settings;
		this.conversionChanged = conversionChanged;
	}

	public void put(BlockPos pos, Sample sample) {
		pos = pos.immutable();
		Node old = nodes.get(pos);
		if (old == null && sample == null || old != null && old.sample.equals(sample)) {
			return;
		}
		if (rebuild != null && rebuild.touches(pos, old)) {
			rebuild.cancel();
			rebuild = null;
		}
		if (old != null && sample != null) {
			Grove owner = old.owner();
			if (owner != null && !dirtyGroves.contains(owner)) {
				int before = owner.stage;
				owner.add(old.sample, -1);
				owner.add(sample, 1);
				old.sample = sample;
				owner.calculate(settings);
				if ((before > 0) != (owner.stage > 0)) {
					conversionChanged.accept(owner.members);
				}
				return;
			}
			old.sample = sample;
		} else if (sample == null) {
			nodes.remove(pos);
		} else {
			nodes.put(pos, new Node(sample));
		}
		if (old != null && old.owner() != null) {
			dirtyGroves.add(old.owner());
		}
		seeds.add(pos);
		for (BlockPos neighbor : neighbors(pos)) {
			Node node = nodes.get(neighbor);
			if (node.owner() != null) {
				dirtyGroves.add(node.owner());
			}
			seeds.add(neighbor);
		}
	}

	public int tick(int budget) {
		int used = 0;
		while (used < budget) {
			if (rebuild == null) {
				if (dirtyGroves.isEmpty() && seeds.isEmpty()) {
					break;
				}
				rebuild = new Rebuild();
			}
			used++;
			if (rebuild.step()) {
				rebuild.publication.published = true;
				rebuild = null;
			}
		}
		return used;
	}

	public boolean settled() {
		return rebuild == null && dirtyGroves.isEmpty() && seeds.isEmpty();
	}

	public Snapshot at(BlockPos pos) {
		Node node = nodes.get(pos);
		Grove owner = node == null ? null : node.owner();
		return owner == null ? Snapshot.EMPTY : new Snapshot(owner.stage, owner.score, owner.members.size());
	}

	public Sample sampleAt(BlockPos pos) {
		Node node = nodes.get(pos);
		return node == null ? null : node.sample;
	}

	public Map<BlockPos, Sample> samples() {
		Map<BlockPos, Sample> result = new HashMap<>();
		nodes.forEach((p, node) -> result.put(p, node.sample));
		return result;
	}

	public List<StoredGrove> storedGroves() {
		Map<Grove, List<BlockPos>> groups = new IdentityHashMap<>();
		nodes.forEach((p, n) -> groups.computeIfAbsent(n.owner(), key -> new ArrayList<>()).add(p));
		return groups.entrySet().stream().map(e -> new StoredGrove(e.getKey() == null ? 0 : e.getKey().stage, e.getValue())).toList();
	}

	public void restore(Map<BlockPos, Sample> samples, List<StoredGrove> groves) {
		nodes.clear();
		dirtyGroves.clear();
		seeds.clear();
		rebuild = null;
		samples.forEach((p, s) -> nodes.put(p.immutable(), new Node(s)));
		for (StoredGrove stored : groves) {
			Grove grove = new Grove(null);
			grove.stage = Math.clamp(stored.stage, 0, 4);
			for (BlockPos p : stored.members) {
				Node node = nodes.get(p);
				if (node != null && node.previous == null) {
					grove.members.add(p);
					grove.add(node.sample, 1);
					node.previous = grove;
				}
			}
			if (!grove.members.isEmpty()) {
				dirtyGroves.add(grove);
			}
		}
		seeds.addAll(nodes.keySet());
	}

	private List<BlockPos> neighbors(BlockPos pos) {
		List<BlockPos> result = new ArrayList<>();
		for (Direction side : Direction.Plane.HORIZONTAL) {
			for (int dy = -settings.heightLimit(); dy <= settings.heightLimit(); dy++) {
				BlockPos neighbor = pos.relative(side).offset(0, dy, 0);
				if (nodes.containsKey(neighbor)) {
					result.add(neighbor);
				}
			}
		}
		return result;
	}

	private static final class Node {
		Sample sample;
		Grove previous;
		Grove pending;

		Node(Sample sample) {
			this.sample = sample;
		}

		Grove owner() {
			return pending != null && pending.publication.published ? pending : previous;
		}

		void stage(Grove grove) {
			previous = owner();
			pending = grove;
		}
	}

	private static final class Publication {
		boolean published;
	}

	private static final class Grove {
		final Publication publication;
		final Set<BlockPos> members = new HashSet<>();
		final Map<String, Integer> counts = new HashMap<>();
		int covered;
		int perimeter;
		int stage;
		double score;
		boolean hadRestoredMembers;
		boolean hadUnrestoredMembers;

		Grove(Publication publication) {
			this.publication = publication;
		}

		void add(Sample sample, int sign) {
			if (sample.species != null) {
				counts.merge(sample.species, sign, Integer::sum);
				counts.values().removeIf(n -> n == 0);
			}
			covered += sample.covered ? sign : 0;
		}

		void calculate(GroveSettings settings) {
			score = settings.score(counts, members.size(), covered, perimeter);
			stage = settings.stage(score, stage);
		}
	}

	private final class Rebuild {
		final Publication publication = new Publication();
		final Set<Grove> sources = Collections.newSetFromMap(new IdentityHashMap<>());
		final ArrayDeque<Iterator<BlockPos>> iterators = new ArrayDeque<>();
		final Set<BlockPos> initialSeeds = new HashSet<>(seeds);
		final Set<BlockPos> visited = new HashSet<>();
		final ArrayDeque<BlockPos> frontier = new ArrayDeque<>();
		Grove current;

		Rebuild() {
			iterators.add(initialSeeds.iterator());
			seeds.clear();
			for (Grove grove : dirtyGroves) {
				include(grove);
			}
			dirtyGroves.clear();
		}

		void include(Grove grove) {
			if (sources.add(grove)) {
				iterators.add(grove.members.iterator());
			}
		}

		boolean touches(BlockPos pos, Node old) {
			if (visited.contains(pos) || old != null && sources.contains(old.owner())) {
				return true;
			}
			for (BlockPos neighbor : neighbors(pos)) {
				if (visited.contains(neighbor) || sources.contains(nodes.get(neighbor).owner())) {
					return true;
				}
			}
			return false;
		}

		void cancel() {
			dirtyGroves.addAll(sources);
			seeds.addAll(initialSeeds);
		}

		boolean step() {
			if (frontier.isEmpty()) {
				if (current != null) {
					current.calculate(settings);
					if (current.stage > 0 && current.hadUnrestoredMembers || current.stage == 0 && current.hadRestoredMembers) {
						conversionChanged.accept(current.members);
					}
					current = null;
				}
				if (iterators.isEmpty()) {
					return true;
				}
				Iterator<BlockPos> source = iterators.peek();
				if (!source.hasNext()) {
					iterators.remove();
					return false;
				}
				BlockPos seed = source.next();
				if (!nodes.containsKey(seed) || !visited.add(seed)) {
					return false;
				}
				current = new Grove(publication);
				frontier.add(seed);
			}
			BlockPos pos = frontier.remove();
			Node node = nodes.get(pos);
			Grove prior = node.owner();
			if (prior != null) {
				include(prior);
				current.stage = Math.max(current.stage, prior.stage);
				current.hadRestoredMembers |= prior.stage > 0;
				current.hadUnrestoredMembers |= prior.stage == 0;
			}
			current.members.add(pos);
			current.add(node.sample, 1);
			node.stage(current);
			for (Direction side : Direction.Plane.HORIZONTAL) {
				boolean connected = false;
				for (int dy = -settings.heightLimit(); dy <= settings.heightLimit(); dy++) {
					BlockPos neighbor = pos.relative(side).offset(0, dy, 0);
					if (nodes.containsKey(neighbor)) {
						connected = true;
						if (visited.add(neighbor)) {
							frontier.add(neighbor);
						}
					}
				}
				if (!connected) {
					current.perimeter++;
				}
			}
			return false;
		}
	}
}
