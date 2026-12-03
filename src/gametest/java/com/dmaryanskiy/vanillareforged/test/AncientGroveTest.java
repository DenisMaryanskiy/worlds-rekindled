package com.dmaryanskiy.vanillareforged.test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.dmaryanskiy.vanillareforged.grove.AncientGroves;
import com.dmaryanskiy.vanillareforged.grove.GroveBiomes;
import com.dmaryanskiy.vanillareforged.grove.GroveData;
import com.dmaryanskiy.vanillareforged.grove.GroveGraph;
import com.dmaryanskiy.vanillareforged.grove.GroveHabitat;
import com.dmaryanskiy.vanillareforged.grove.GrovePlants;
import com.dmaryanskiy.vanillareforged.grove.GroveSettings;
import com.mojang.serialization.JsonOps;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

public class AncientGroveTest {
	private static final String FIELD = "vanillareforged-test:grove_field";

	@GameTest
	public void translatedFootprintsMatchThePythonSimulation(GameTestHelper helper) {
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				Map<BlockPos, String> roots = new HashMap<>();
				Set<BlockPos> soil = plane(-8, -8, 24, 24, 64);
				for (int x = 0; x < 8; x++) {
					for (int z = 0; z < 8; z++) {
						roots.put(new BlockPos(x + dx, 64, z + dz), "torchflower");
					}
				}
				GroveGraph graph = build(roots, soil);
				GroveGraph.Snapshot state = graph.at(new BlockPos(dx, 64, dz));
				helper.assertValueEqual(state.area(), 96, "deduplicated surface area");
				helper.assertTrue(Math.abs(state.score() - 5.279180804095749) < 1.0e-9, "same score as independent Python model");
				helper.assertValueEqual(graph.storedGroves().size(), 1, "one connected grove");
			}
		}
		helper.succeed();
	}

	@GameTest
	public void stackedLayersKeepIndependentCounts(GameTestHelper helper) {
		Map<BlockPos, String> roots = new HashMap<>();
		Set<BlockPos> soil = plane(-2, -2, 12, 12, 64);
		soil.addAll(plane(-2, -2, 12, 12, 72));
		for (int x = 0; x < 8; x++) {
			for (int z = 0; z < 8; z++) {
				roots.put(new BlockPos(x, 64, z), "torchflower");
				roots.put(new BlockPos(x, 72, z), "pitcher");
			}
		}
		GroveGraph graph = build(roots, soil);
		helper.assertValueEqual(graph.storedGroves().size(), 2, "two independent habitats");
		helper.assertValueEqual(graph.at(new BlockPos(0, 64, 0)).area(), 96, "lower habitat area");
		helper.assertValueEqual(graph.at(new BlockPos(0, 72, 0)).area(), 96, "upper habitat area");
		helper.succeed();
	}

	@GameTest
	public void aGradualHillCanRiseBeyondTheLocalHeightLimit(GameTestHelper helper) {
		Map<BlockPos, String> roots = new HashMap<>();
		Set<BlockPos> soil = new HashSet<>();
		for (int x = -2; x < 26; x++) {
			for (int z = -2; z < 8; z++) {
				BlockPos p = new BlockPos(x, 64 + Math.floorDiv(x, 3), z);
				soil.add(p);
				if (x >= 0 && x < 24 && z >= 0 && z < 6) {
					roots.put(p, "torchflower");
				}
			}
		}
		helper.assertValueEqual(build(roots, soil).storedGroves().size(), 1, "a connected hillside");
		helper.succeed();
	}

	@GameTest
	public void aBridgeCanMergeAndSplitWithoutDoubleCounting(GameTestHelper helper) {
		GroveGraph graph = new GroveGraph(GroveSettings.DEFAULT, points -> {});
		Map<BlockPos, GroveGraph.Sample> expected = new HashMap<>();
		for (int start : new int[]{0, 10}) {
			for (BlockPos p : plane(start, 0, 5, 5, 64)) {
				expected.put(p, new GroveGraph.Sample("torchflower", true));
			}
		}
		expected.forEach(graph::put);
		settle(helper, graph);
		helper.assertValueEqual(graph.storedGroves().size(), 2, "initially separate");
		for (int x = 5; x < 10; x++) {
			BlockPos p = new BlockPos(x, 64, 2);
			expected.put(p, new GroveGraph.Sample("torchflower", true));
			graph.put(p, expected.get(p));
		}
		settle(helper, graph);
		helper.assertValueEqual(graph.storedGroves().size(), 1, "joined by a bridge");
		helper.assertValueEqual(graph.at(new BlockPos(0, 64, 0)).area(), 55, "cycles counted once");
		BlockPos gap = new BlockPos(7, 64, 2);
		graph.put(gap, null);
		expected.remove(gap);
		settle(helper, graph);
		helper.assertValueEqual(graph.storedGroves().size(), 2, "split after clearing a link");
		helper.assertValueEqual(graph.samples(), expected, "all remaining nodes preserved");
		helper.succeed();
	}

	@GameTest
	public void editsDuringABudgetedRebuildDoNotPublishStaleState(GameTestHelper helper) {
		GroveGraph graph = new GroveGraph(GroveSettings.DEFAULT, points -> {});
		Map<BlockPos, GroveGraph.Sample> expected = new HashMap<>();
		for (BlockPos p : plane(0, 0, 12, 12, 64)) {
			expected.put(p, new GroveGraph.Sample("torchflower", true));
		}
		expected.forEach(graph::put);
		graph.tick(17);
		for (int x = 0; x < 12; x++) {
			BlockPos p = new BlockPos(x, 64, 6);
			graph.put(p, null);
			expected.remove(p);
		}
		settle(helper, graph);
		GroveGraph fresh = new GroveGraph(GroveSettings.DEFAULT, points -> {});
		expected.forEach(fresh::put);
		settle(helper, fresh);
		helper.assertValueEqual(graph.samples(), fresh.samples(), "latest samples after cancellation");
		helper.assertValueEqual(graph.storedGroves().size(), 2, "two components after rebuilding");
		helper.assertTrue(Math.abs(graph.at(new BlockPos(0, 64, 0)).score() - fresh.at(new BlockPos(0, 64, 0)).score()) < 1.0e-9,
				"same score as a full recalculation");
		helper.succeed();
	}

	@GameTest
	public void stableEditsAvoidTopologyRebuilds(GameTestHelper helper) {
		GroveGraph graph = new GroveGraph(GroveSettings.DEFAULT, points -> {});
		for (BlockPos p : plane(0, 0, 8, 8, 64)) {
			graph.put(p, new GroveGraph.Sample("torchflower", true));
		}
		settle(helper, graph);
		double before = graph.at(new BlockPos(0, 64, 0)).score();
		graph.put(new BlockPos(0, 64, 0), new GroveGraph.Sample("pitcher", true));
		helper.assertValueEqual(graph.tick(32), 0, "no graph traversal for species-only change");
		helper.assertTrue(graph.at(new BlockPos(0, 64, 0)).score() > before, "grove-wide variety recalculated");
		helper.succeed();
	}

	@GameTest
	public void cachedGroundIsResampledAfterSettingsChange(GameTestHelper helper) {
		Map<BlockPos, String> roots = new HashMap<>();
		for (BlockPos p : plane(0, 0, 2, 2, 64)) {
			roots.put(p, "torchflower");
		}
		Set<BlockPos> soil = plane(-2, -2, 6, 6, 64);
		GroveGraph graph = build(roots, soil);
		helper.assertTrue(!graph.samples().isEmpty(), "original settings qualify this planting");
		GroveSettings previous = GroveSettings.DEFAULT;
		GroveSettings stricter = new GroveSettings(previous.plantWeights(), previous.stageThresholds(),
				previous.downgradeMargin(), 100, previous.heightLimit());
		GroveHabitat reloaded = new GroveHabitat(stricter, roots, soil);
		BlockPos p;
		while ((p = reloaded.pollSample()) != null) {
			graph.put(p, reloaded.sample(p));
		}
		settle(helper, graph);
		helper.assertTrue(graph.samples().isEmpty(), "cached ground requalified without any block edits");
		helper.succeed();
	}

	@GameTest
	public void stageRetentionAndOriginalBiomesSurviveCodecReload(GameTestHelper helper) {
		GroveData saved = new GroveData();
		GroveGraph graph = new GroveGraph(GroveSettings.DEFAULT, points -> {});
		saved.attach(graph);
		for (BlockPos p : plane(0, 0, 12, 12, 64)) {
			graph.put(p, new GroveGraph.Sample("torchflower", true));
		}
		settle(helper, graph);
		for (int x = 0; x < 5; x++) {
			graph.put(new BlockPos(x, 64, 0), new GroveGraph.Sample(null, false));
		}
		GroveGraph.Snapshot before = graph.at(new BlockPos(0, 64, 1));
		helper.assertTrue(before.score() < 12 && before.score() >= 10.8, "inside the stage-1 hysteresis band");
		helper.assertValueEqual(before.stage(), 1, "retained stage");
		var encoded = GroveData.CODEC.encodeStart(JsonOps.INSTANCE, saved).getOrThrow().getAsJsonObject();
		var source = new com.google.gson.JsonObject();
		source.add("quart", BlockPos.CODEC.encodeStart(JsonOps.INSTANCE, new BlockPos(1, 16, 1)).getOrThrow());
		source.addProperty("biome", "minecraft:desert");
		var originals = new com.google.gson.JsonArray();
		originals.add(source);
		encoded.add("original_biomes", originals);
		GroveData loaded = GroveData.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
		GroveGraph restored = new GroveGraph(GroveSettings.DEFAULT, points -> {});
		loaded.attach(restored);
		settle(helper, restored);
		helper.assertValueEqual(restored.at(new BlockPos(0, 64, 1)).stage(), 1, "stage after reload");
		helper.assertTrue(Math.abs(restored.at(new BlockPos(0, 64, 1)).score() - before.score()) < 1.0e-9, "restored counts and coverage");
		var reencoded = GroveData.CODEC.encodeStart(JsonOps.INSTANCE, loaded).getOrThrow().getAsJsonObject();
		helper.assertValueEqual(reencoded.getAsJsonArray("original_biomes").size(), 1, "original biome retained");
		helper.succeed();
	}

	@GameTest
	public void editingAnExistingGroveDuringASplitKeepsTheLatestState(GameTestHelper helper) {
		GroveGraph graph = new GroveGraph(GroveSettings.DEFAULT, points -> {});
		for (BlockPos p : plane(0, 0, 12, 12, 64)) {
			graph.put(p, new GroveGraph.Sample("torchflower", true));
		}
		settle(helper, graph);
		for (int x = 0; x < 12; x++) {
			graph.put(new BlockPos(x, 64, 6), null);
		}
		graph.tick(25);
		graph.put(new BlockPos(0, 64, 0), new GroveGraph.Sample("pitcher", true));
		settle(helper, graph);
		GroveGraph fresh = new GroveGraph(GroveSettings.DEFAULT, points -> {});
		graph.samples().forEach(fresh::put);
		settle(helper, fresh);
		helper.assertValueEqual(graph.storedGroves().size(), 2, "split is retained after cancellation");
		helper.assertTrue(Math.abs(graph.at(new BlockPos(0, 64, 0)).score() - fresh.at(new BlockPos(0, 64, 0)).score()) < 1.0e-9,
				"latest species edit included after restarting the job");
		helper.succeed();
	}

	@GameTest
	public void hysteresisUsesEntryThresholdAndAllowsMultipleDowngrades(GameTestHelper helper) {
		GroveSettings s = GroveSettings.DEFAULT;
		helper.assertValueEqual(s.stage(12, 0), 1, "entry");
		helper.assertValueEqual(s.stage(10.8, 1), 1, "inclusive retention boundary");
		helper.assertValueEqual(s.stage(10.79, 1), 0, "below retention boundary");
		helper.assertValueEqual(s.stage(11.9, 0), 0, "full threshold needed to reenter");
		helper.assertValueEqual(s.stage(0, 4), 0, "large drop");
		helper.succeed();
	}

	@GameTest
	public void cropGrowthAndDoublePlantsKeepOneSpeciesPerRoot(GameTestHelper helper) {
		helper.assertValueEqual(GrovePlants.species(Blocks.TORCHFLOWER_CROP.defaultBlockState()), "torchflower", "seedling species");
		helper.assertValueEqual(GrovePlants.species(Blocks.TORCHFLOWER.defaultBlockState()), "torchflower", "grown species");
		helper.assertValueEqual(GrovePlants.species(Blocks.PITCHER_CROP.defaultBlockState()), "pitcher", "pitcher crop species");
		helper.assertValueEqual(GrovePlants.species(Blocks.PITCHER_PLANT.defaultBlockState()), "pitcher", "grown pitcher species");
		helper.assertTrue(GrovePlants.species(Blocks.PITCHER_PLANT.defaultBlockState()
				.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER)) == null, "upper half never counts twice");
		helper.succeed();
	}

	@GameTest(structure = FIELD, maxTicks = 600, skyAccess = true)
	public void aGroveConvertsAndRestoresMixedOriginalBiomes(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		var registry = level.registryAccess().lookupOrThrow(Registries.BIOME);
		BlockPos a = helper.absolutePos(new BlockPos(8, 2, 10));
		BlockPos b = helper.absolutePos(new BlockPos(16, 2, 10));
		Holder<Biome> plains = registry.getOrThrow(Biomes.PLAINS);
		Holder<Biome> desert = registry.getOrThrow(Biomes.DESERT);
		setBiome(level, a, plains);
		setBiome(level, b, desert);
		List<BlockPos> planted = field(helper, 12, 2, true);
		var manager = AncientGroves.get(level);
		helper.startSequence().thenWaitUntil(() -> {
			helper.assertTrue(manager.at(a.above()).stage() > 0, "stage 1 reached");
			helper.assertTrue(biome(level, a).is(GroveBiomes.ANCIENT_GROVE), "first source converted");
			helper.assertTrue(biome(level, b).is(GroveBiomes.ANCIENT_GROVE), "second source converted");
		}).thenExecute(() -> clear(level, planted)).thenWaitUntil(() -> {
			helper.assertTrue(biome(level, a).is(Biomes.PLAINS), "first original restored");
			helper.assertTrue(biome(level, b).is(Biomes.DESERT), "second original restored");
			helper.assertValueEqual(manager.at(a.above()).stage(), 0, "returned to stage 0");
		}).thenSucceed();
	}

	@GameTest(structure = FIELD, maxTicks = 600, skyAccess = true)
	public void aRestoredLowerLayerDoesNotConvertTheUpperLayer(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		List<BlockPos> lower = field(helper, 12, 2, true);
		List<BlockPos> upper = field(helper, 4, 10, false);
		BlockPos low = helper.absolutePos(new BlockPos(8, 2, 8));
		BlockPos high = helper.absolutePos(new BlockPos(7, 10, 7));
		var originalUpper = biome(level, high).unwrapKey().orElseThrow();
		helper.startSequence().thenWaitUntil(() -> {
			helper.assertTrue(biome(level, low).is(GroveBiomes.ANCIENT_GROVE), "lower grove converted");
			helper.assertValueEqual(AncientGroves.get(level).at(high.above()).stage(), 0, "upper grove remains small");
			helper.assertTrue(biome(level, high).is(originalUpper), "upper original biome remains");
		}).thenExecute(() -> {
			clear(level, lower);
			clear(level, upper);
		}).thenSucceed();
	}

	@GameTest(structure = FIELD, maxTicks = 600, skyAccess = true)
	public void chunkDiscoveryFindsPlantsThatBypassPlacementHooks(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		List<BlockPos> roots = new ArrayList<>();
		for (int x = 3; x < 23; x++) {
			for (int z = 3; z < 23; z++) {
				helper.setBlock(new BlockPos(x, 2, z), Blocks.DIRT);
			}
		}
		for (int x = 5; x < 21; x++) {
			for (int z = 5; z < 21; z++) {
				BlockPos p = helper.absolutePos(new BlockPos(x, 3, z));
				var chunk = level.getChunk(p);
				chunk.getSection(chunk.getSectionIndex(p.getY())).setBlockState(p.getX() & 15, p.getY() & 15, p.getZ() & 15,
						Blocks.TORCHFLOWER.defaultBlockState());
				roots.add(p);
			}
		}
		Set<net.minecraft.world.level.ChunkPos> chunks = new HashSet<>();
		roots.forEach(p -> chunks.add(net.minecraft.world.level.ChunkPos.containing(p)));
		chunks.forEach(p -> AncientGroves.get(level).chunkLoaded(level.getChunk(p.x(), p.z())));
		BlockPos center = helper.absolutePos(new BlockPos(10, 2, 10));
		helper.startSequence().thenWaitUntil(() -> helper.assertTrue(biome(level, center).is(GroveBiomes.ANCIENT_GROVE), "existing plants discovered"))
				.thenExecute(() -> clear(level, roots)).thenSucceed();
	}

	@GameTest(structure = FIELD, maxTicks = 600, skyAccess = true)
	public void closeStackedLayersResolveBiomeSamplesByNearestGround(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		List<BlockPos> lower = field(helper, 12, 3, true);
		List<BlockPos> upper = field(helper, 4, 7, false);
		BlockPos low = helper.absolutePos(new BlockPos(7, 3, 7));
		BlockPos high = helper.absolutePos(new BlockPos(7, 7, 7));
		var originalUpper = biome(level, high).unwrapKey().orElseThrow();
		helper.startSequence().thenWaitUntil(() -> {
			helper.assertTrue(biome(level, low).is(GroveBiomes.ANCIENT_GROVE), "lower ground converted");
			helper.assertValueEqual(AncientGroves.get(level).at(high.above()).stage(), 0, "separate upper stage");
			helper.assertTrue(biome(level, high).is(originalUpper), "nearest upper ground owns the shared sample");
		}).thenExecute(() -> {
			clear(level, lower);
			clear(level, upper);
		}).thenSucceed();
	}

	@GameTest(structure = FIELD, maxTicks = 100, skyAccess = true)
	public void aStageChangeRestartsAnUnfinishedBiomeWalk(GameTestHelper helper) {
		List<GroveBiomes> writer = new ArrayList<>();
		GroveGraph graph = new GroveGraph(GroveSettings.DEFAULT, points -> {
			if (!writer.isEmpty()) {
				writer.getFirst().enqueue(points);
			}
		});
		Set<BlockPos> ground = new HashSet<>();
		for (BlockPos p : plane(5, 5, 12, 12, 2)) {
			ground.add(helper.absolutePos(p));
		}
		ground.forEach(p -> graph.put(p, new GroveGraph.Sample("torchflower", true)));
		settle(helper, graph);
		GroveBiomes biomes = new GroveBiomes(helper.getLevel(), new GroveData(), graph);
		writer.add(biomes);
		for (int i = 0; i < 100 && !biomes.settled(); i++) {
			biomes.tick(64, 64);
		}
		ground.forEach(p -> graph.put(p, new GroveGraph.Sample(null, true)));
		biomes.tick(64, 64);
		helper.assertTrue(!biomes.settled(), "downgrade walk is still in progress");
		ground.forEach(p -> graph.put(p, new GroveGraph.Sample("torchflower", true)));
		for (int i = 0; i < 100 && !biomes.settled(); i++) {
			biomes.tick(64, 64);
		}
		helper.assertTrue(biomes.settled(), "replacement conversion finished");
		for (BlockPos p : ground) {
			helper.assertTrue(biome(helper.getLevel(), p).is(GroveBiomes.ANCIENT_GROVE), "previously consumed cells revisited");
		}
		ground.forEach(p -> graph.put(p, new GroveGraph.Sample(null, true)));
		for (int i = 0; i < 100 && !biomes.settled(); i++) {
			biomes.tick(64, 64);
		}
		helper.succeed();
	}

	private static GroveGraph build(Map<BlockPos, String> roots, Set<BlockPos> soil) {
		GroveHabitat habitat = new GroveHabitat(GroveSettings.DEFAULT, roots, soil);
		GroveGraph graph = new GroveGraph(GroveSettings.DEFAULT, points -> {});
		for (BlockPos p : soil) {
			graph.put(p, habitat.sample(p));
		}
		for (int i = 0; i < 10000 && !graph.settled(); i++) {
			graph.tick(32);
		}
		if (!graph.settled()) {
			throw new AssertionError("Surface graph did not settle");
		}
		return graph;
	}

	private static void settle(GameTestHelper helper, GroveGraph graph) {
		for (int i = 0; i < 10000 && !graph.settled(); i++) {
			helper.assertTrue(graph.tick(7) <= 7, "per-tick graph work stays within budget");
		}
		helper.assertTrue(graph.settled(), "graph settled");
	}

	private static Set<BlockPos> plane(int x, int z, int width, int depth, int y) {
		Set<BlockPos> result = new HashSet<>();
		for (int dx = 0; dx < width; dx++) {
			for (int dz = 0; dz < depth; dz++) {
				result.add(new BlockPos(x + dx, y, z + dz));
			}
		}
		return result;
	}

	private static List<BlockPos> field(GameTestHelper helper, int size, int y, boolean mixed) {
		List<BlockPos> result = new ArrayList<>();
		for (int x = 3; x < size + 7; x++) {
			for (int z = 3; z < size + 7; z++) {
				helper.setBlock(new BlockPos(x, y, z), Blocks.DIRT);
			}
		}
		for (int x = 5; x < size + 5; x++) {
			for (int z = 5; z < size + 5; z++) {
				BlockPos p = helper.absolutePos(new BlockPos(x, y + 1, z));
				boolean pitcher = mixed && (x + z) % 2 == 0;
				levelSet(helper.getLevel(), p, pitcher ? Blocks.PITCHER_PLANT.defaultBlockState() : Blocks.TORCHFLOWER.defaultBlockState());
				if (pitcher) {
					levelSet(helper.getLevel(), p.above(), Blocks.PITCHER_PLANT.defaultBlockState()
							.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
				}
				result.add(p);
			}
		}
		return result;
	}

	private static void levelSet(ServerLevel level, BlockPos p, BlockState state) {
		level.setBlock(p, state, 3);
	}

	private static void clear(ServerLevel level, List<BlockPos> roots) {
		for (BlockPos p : roots) {
			level.setBlock(p.above(), Blocks.AIR.defaultBlockState(), 3);
			level.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
		}
	}

	private static Holder<Biome> biome(ServerLevel level, BlockPos p) {
		return level.getChunk(p).getNoiseBiome(QuartPos.fromBlock(p.getX()), QuartPos.fromBlock(p.getY()), QuartPos.fromBlock(p.getZ()));
	}

	private static void setBiome(ServerLevel level, BlockPos p, Holder<Biome> biome) {
		var chunk = level.getChunk(p);
		int qx = QuartPos.fromBlock(p.getX());
		int qy = QuartPos.fromBlock(p.getY());
		int qz = QuartPos.fromBlock(p.getZ());
		int index = chunk.getSectionIndex(p.getY());
		var section = chunk.getSection(index);
		var old = section.getBiomes();
		section.fillBiomesFromNoise((x, y, z) -> x == qx && y == qy && z == qz ? biome : old.get(x & 3, y & 3, z & 3),
				chunk.getPos().x() * 4, chunk.getSectionYFromSectionIndex(index) * 4, chunk.getPos().z() * 4);
	}
}
