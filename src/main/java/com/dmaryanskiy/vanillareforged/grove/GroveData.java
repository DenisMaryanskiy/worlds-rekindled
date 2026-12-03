package com.dmaryanskiy.vanillareforged.grove;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dmaryanskiy.vanillareforged.VanillaReforged;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public final class GroveData extends SavedData {
	public record Root(BlockPos pos, String species) {
		static final Codec<Root> CODEC = RecordCodecBuilder.create(i -> i.group(
				BlockPos.CODEC.fieldOf("pos").forGetter(Root::pos),
				Codec.STRING.fieldOf("species").forGetter(Root::species)).apply(i, Root::new));
	}

	public record Node(BlockPos pos, String species, boolean covered) {
		static final Codec<Node> CODEC = RecordCodecBuilder.create(i -> i.group(
				BlockPos.CODEC.fieldOf("pos").forGetter(Node::pos),
				Codec.STRING.optionalFieldOf("species", "").forGetter(Node::species),
				Codec.BOOL.fieldOf("covered").forGetter(Node::covered)).apply(i, Node::new));
	}

	public record Group(int stage, List<BlockPos> members) {
		static final Codec<Group> CODEC = RecordCodecBuilder.create(i -> i.group(
				Codec.intRange(0, 4).fieldOf("stage").forGetter(Group::stage),
				BlockPos.CODEC.listOf().fieldOf("members").forGetter(Group::members)).apply(i, Group::new));
	}

	public record OriginalBiome(BlockPos quart, Identifier biome) {
		static final Codec<OriginalBiome> CODEC = RecordCodecBuilder.create(i -> i.group(
				BlockPos.CODEC.fieldOf("quart").forGetter(OriginalBiome::quart),
				Identifier.CODEC.fieldOf("biome").forGetter(OriginalBiome::biome)).apply(i, OriginalBiome::new));
	}

	public static final Codec<GroveData> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.intRange(1, 1).optionalFieldOf("schema", 1).forGetter(d -> 1),
			Root.CODEC.listOf().optionalFieldOf("roots", List.of()).forGetter(GroveData::storedRoots),
			BlockPos.CODEC.listOf().optionalFieldOf("ground", List.of()).forGetter(d -> new ArrayList<>(d.ground)),
			Node.CODEC.listOf().optionalFieldOf("nodes", List.of()).forGetter(GroveData::storedNodes),
			Group.CODEC.listOf().optionalFieldOf("groups", List.of()).forGetter(GroveData::storedGroups),
			OriginalBiome.CODEC.listOf().optionalFieldOf("original_biomes", List.of()).forGetter(GroveData::storedBiomes)
	).apply(i, GroveData::new));
	public static final SavedDataType<GroveData> TYPE = new SavedDataType<>(
			VanillaReforged.id("ancient_groves"), GroveData::new, CODEC, null);

	final Map<BlockPos, String> roots = new HashMap<>();
	final Set<BlockPos> ground = new HashSet<>();
	final Map<BlockPos, Identifier> originalBiomes = new HashMap<>();
	private List<Node> nodes = List.of();
	private List<Group> groups = List.of();
	private GroveGraph graph;

	public GroveData() {
	}

	private GroveData(int schema, List<Root> roots, List<BlockPos> ground, List<Node> nodes,
			List<Group> groups, List<OriginalBiome> originals) {
		roots.forEach(r -> this.roots.put(r.pos, r.species));
		this.ground.addAll(ground);
		this.nodes = nodes;
		this.groups = groups;
		originals.forEach(b -> originalBiomes.put(b.quart, b.biome));
	}

	public void attach(GroveGraph graph) {
		this.graph = graph;
		Map<BlockPos, GroveGraph.Sample> samples = new HashMap<>();
		for (Node node : nodes) {
			samples.put(node.pos, new GroveGraph.Sample(node.species.isEmpty() ? null : node.species, node.covered));
		}
		graph.restore(samples, groups.stream().map(g -> new GroveGraph.StoredGrove(g.stage, g.members)).toList());
		nodes = List.of();
		groups = List.of();
	}

	private List<Root> storedRoots() {
		return roots.entrySet().stream().map(e -> new Root(e.getKey(), e.getValue())).toList();
	}

	private List<Node> storedNodes() {
		return graph == null ? nodes : graph.samples().entrySet().stream()
				.map(e -> new Node(e.getKey(), e.getValue().species() == null ? "" : e.getValue().species(), e.getValue().covered())).toList();
	}

	private List<Group> storedGroups() {
		return graph == null ? groups : graph.storedGroves().stream().map(g -> new Group(g.stage(), g.members())).toList();
	}

	private List<OriginalBiome> storedBiomes() {
		return originalBiomes.entrySet().stream().map(e -> new OriginalBiome(e.getKey(), e.getValue())).toList();
	}
}
