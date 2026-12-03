"""Standalone ancient-grove design model; no Minecraft dependencies.

Run python3 tools/grove_simulation.py --report docs/ancient-nature-simulation.md
Raw results go to build/grove-simulation/results.json by default. All plant weights,
stage thresholds and coverage footprints are illustrative, not gameplay configuration.
"""

from __future__ import annotations

import argparse
from collections import Counter, defaultdict
from copy import deepcopy
from dataclasses import dataclass, field
import json
import math
from pathlib import Path
import random
import unittest


SIZE = 3
WEIGHTS = {"torchflower": 1.0, "pitcher": 1.0, "fern": 1.5, "tree": 6.0}
LOCAL_GROUND_COST = 0.2
HEIGHT_LIMIT = 3
THRESHOLDS = (0.0, 12.0, 24.0, 48.0, 96.0)
SIDES = ((1, 0), (-1, 0), (0, 1), (0, -1))
Key = tuple[int, int, str]


@dataclass(frozen=True)
class Plant:
    species: str
    cover: frozenset[tuple[int, int]]


@dataclass
class Patch:
    heights: tuple[int, ...]
    plants: dict[tuple[int, int], Plant] = field(default_factory=dict)

    def summary(self, limit=HEIGHT_LIMIT):
        counts = Counter(plant.species for plant in self.plants.values())
        cover = set().union(*(plant.cover for plant in self.plants.values())) if counts else set()
        cover = {(x, z) for x, z in cover if 0 <= x < SIZE and 0 <= z < SIZE}
        eligible = (
            max(self.heights) - min(self.heights) <= limit
            and sum(WEIGHTS[t] * n for t, n in counts.items())
            - LOCAL_GROUND_COST * (SIZE * SIZE - len(cover)) > 1e-9
        )
        return Summary(counts, len(cover), eligible)


@dataclass
class Summary:
    counts: Counter
    covered: int
    eligible: bool


@dataclass
class Component:
    keys: set[Key]
    counts: Counter
    covered: int
    boundary: int

    @property
    def density(self):
        return self.covered / (SIZE * SIZE * len(self.keys))

    @property
    def compactness(self):
        return min(1.0, 4 * math.sqrt(len(self.keys)) / self.boundary)


def border_connected(a, b, direction, limit=HEIGHT_LIMIT):
    dx, dz = direction
    for k in range(SIZE):
        if dx:
            ax, bx = (SIZE - 1, 0) if dx > 0 else (0, SIZE - 1)
            ay, by = a.heights[k * SIZE + ax], b.heights[k * SIZE + bx]
        else:
            az, bz = (SIZE - 1, 0) if dz > 0 else (0, SIZE - 1)
            ay, by = a.heights[az * SIZE + k], b.heights[bz * SIZE + k]
        if abs(ay - by) <= limit:
            return True
    return False


def build_components(world, summaries=None, limit=HEIGHT_LIMIT):
    summaries = summaries or {key: patch.summary(limit) for key, patch in world.items()}
    active = {key for key, summary in summaries.items() if summary.eligible}
    columns = defaultdict(list)
    for key in sorted(active):
        columns[key[:2]].append(key)
    neighbors = {key: set() for key in active}
    boundary = {}
    for key in sorted(active):
        x, z, _ = key
        exposed = 0
        for direction in SIDES:
            dx, dz = direction
            targets = [
                other for other in columns[x + dx, z + dz]
                if border_connected(world[key], world[other], direction, limit)
            ]
            neighbors[key].update(targets)
            exposed += not targets
        boundary[key] = exposed
    remaining = set(active)
    components = []
    for first in sorted(active):
        if first not in remaining:
            continue
        remaining.remove(first)
        members, pending = {first}, [first]
        while pending:
            key = pending.pop()
            for other in sorted(neighbors[key]):
                if other in remaining:
                    remaining.remove(other)
                    members.add(other)
                    pending.append(other)
        counts = Counter()
        for key in members:
            counts.update(summaries[key].counts)
        components.append(Component(
            members, counts, sum(summaries[key].covered for key in members),
            sum(boundary[key] for key in members),
        ))
    return components, {"patches": len(world), "active_visited": len(active)}


@dataclass(frozen=True)
class Formula:
    name: str
    curve: str = "sqrt"
    density_power: float = 0.0
    shape_power: float = 0.0
    raw_penalties: bool = False

    def score(self, component):
        def value(n):
            if self.curve == "linear":
                return n
            if self.curve == "harmonic":
                return math.fsum(1 / k for k in range(1, n + 1))
            return math.sqrt(n)

        plants = math.fsum(WEIGHTS[t] * value(n) for t, n in component.counts.items())
        if self.raw_penalties:
            empty = SIZE * SIZE * len(component.keys) - component.covered
            return max(0.0, plants - 0.1 * empty - 0.5 * component.boundary)
        return plants * component.density ** self.density_power * component.compactness ** self.shape_power


FORMULAS = (
    Formula("legacy_linear", curve="linear", raw_penalties=True),
    Formula("naive_grove_sqrt", raw_penalties=True),
    Formula("sqrt_only"),
    Formula("sqrt_density", density_power=1),
    Formula("sqrt_density_soft_shape", density_power=1, shape_power=0.5),
    Formula("sqrt_density_shape", density_power=1, shape_power=1),
    Formula("harmonic_density_shape", curve="harmonic", density_power=1, shape_power=1),
)


def next_stage(score, current=0, margin=0.1):
    while current and score + 1e-9 < (1 - margin) * THRESHOLDS[current]:
        current -= 1
    while current + 1 < len(THRESHOLDS) and score + 1e-9 >= THRESHOLDS[current + 1]:
        current += 1
    return current


def plant_at(species, x, z):
    cover = (
        frozenset((x + dx, z + dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1))
        if species == "tree" else frozenset({(x, z)})
    )
    return Plant(species, cover)


def patch(kind="flowers", height=64):
    result = Patch((height,) * (SIZE * SIZE))
    positions = [(x, z) for z in range(SIZE) for x in range(SIZE)]
    if kind == "empty":
        return result
    if kind in ("one", "sparse", "half_mixed"):
        positions = positions[:{"one": 1, "sparse": 2, "half_mixed": 5}[kind]]
    if kind == "orchard":
        result.plants[(1, 1)] = plant_at("tree", 1, 1)
        positions = [(0, 0), (2, 0), (0, 1), (2, 1), (0, 2), (2, 2)]
    for i, (x, z) in enumerate(positions):
        if kind == "two_species":
            species = ("torchflower", "pitcher")[i % 2]
        elif kind in ("mixed", "half_mixed", "orchard"):
            species = ("torchflower", "pitcher", "fern")[i % 3]
        else:
            species = "torchflower"
        result.plants[x, z] = plant_at(species, x, z)
    return result


def rectangle(width, depth, kind="flowers", origin=(0, 0), layer="ground", height=64):
    return {
        (x + origin[0], z + origin[1], layer): patch(kind, height)
        for z in range(depth) for x in range(width)
    }


def scenarios():
    result = {
        "one_flower": rectangle(1, 1, "one"),
        "small_3x3_block_garden": rectangle(1, 1),
        "compact_4x4_cells": rectangle(4, 4),
        "equal_weight_two_species_4x4_cells": rectangle(4, 4, "two_species"),
        "mixed_4x4_cells": rectangle(4, 4, "mixed"),
        "orchard_4x4_cells": rectangle(4, 4, "orchard"),
        "compact_8x8_cells": rectangle(8, 8),
        "strip_1x64_cells": rectangle(64, 1),
        "mixed_strip_1x64_cells": rectangle(64, 1, "mixed"),
        "sparse_8x8_cells": rectangle(8, 8, "sparse"),
    }
    courtyard = rectangle(8, 8, "mixed")
    for x in range(2, 6):
        for z in range(2, 6):
            courtyard.pop((x, z, "ground"))
    result["courtyard"] = courtyard
    separated = rectangle(4, 4, "mixed") | rectangle(4, 4, "mixed", origin=(12, 0))
    result["two_separate_groves"] = separated
    bridge = deepcopy(separated)
    bridge.update({(x, 0, "ground"): patch("sparse") for x in range(4, 12)})
    result["groves_with_positive_bridge"] = bridge
    ramp = rectangle(8, 2, "mixed")
    cliff = deepcopy(ramp)
    for (x, z, layer) in ramp:
        ramp[x, z, layer].heights = (64 + x * 2,) * 9
        cliff[x, z, layer].heights = (64 if x < 4 else 72,) * 9
    result["gradual_hill_2_blocks_per_cell"] = ramp
    continuous_slope = rectangle(8, 2, "mixed")
    for (x, z, layer), p in continuous_slope.items():
        p.heights = tuple(64 + x * 2 + lx for lz in range(SIZE) for lx in range(SIZE))
    result["continuous_sloped_surfaces"] = continuous_slope
    result["cliff_8_blocks"] = cliff
    result["stacked_8_blocks_apart"] = rectangle(4, 4, "mixed", layer="lower") | rectangle(4, 4, "mixed", layer="upper", height=72)
    for shift_x in range(SIZE):
        for shift_z in range(SIZE):
            world = {}
            for z in range(8):
                for x in range(8):
                    wx, wz = x + shift_x, z + shift_z
                    key = (wx // SIZE, wz // SIZE, "ground")
                    cell = world.setdefault(key, patch("empty"))
                    lx, lz = wx % SIZE, wz % SIZE
                    cell.plants[lx, lz] = plant_at("torchflower", lx, lz)
            result[f"same_8x8_block_garden_shift_{shift_x}_{shift_z}"] = world
    result["negative_coordinates"] = rectangle(4, 4, "mixed", origin=(-5, -5))
    return result


def describe(world):
    components, work = build_components(world)
    return {
        "components": len(components),
        "active_cells": sum(len(c.keys) for c in components),
        "plants": sum(c.counts.total() for c in components),
        "total_plants_including_ineligible_patches": sum(len(p.plants) for p in world.values()),
        "scores": {formula.name: max((formula.score(c) for c in components), default=0.0) for formula in FORMULAS},
        "work": work,
    }


class CachedModel:
    """Rescan dirty patches; rebuild graph only when membership changes.

    This harness rebuilds all active components on topology changes, intentionally
    exposing the pessimistic cost. Production should restrict that work to affected
    components and budget it across ticks. Terrain editing is outside this cache model.
    """

    def __init__(self, world):
        self.world = deepcopy(world)
        self.summaries = {key: p.summary() for key, p in self.world.items()}
        self.components, _ = build_components(self.world, self.summaries)
        self._index()
        self.dirty = set()

    def _index(self):
        self.membership = {key: c for c in self.components for key in c.keys}

    def set_plant(self, key, position, species):
        p = self.world[key]
        if species is None:
            p.plants.pop(position, None)
        else:
            p.plants[position] = plant_at(species, *position)
        self.dirty.add(key)

    def flush(self):
        updates = {key: self.world[key].summary() for key in self.dirty}
        changed_topology = any(new.eligible != self.summaries[key].eligible for key, new in updates.items())
        touched = len(updates)
        visited = 0
        if changed_topology:
            self.summaries.update(updates)
            self.components, work = build_components(self.world, self.summaries)
            visited = work["active_visited"]
            self._index()
        else:
            for key, new in updates.items():
                old = self.summaries[key]
                if new.eligible:
                    component = self.membership[key]
                    component.counts.subtract(old.counts)
                    component.counts.update(new.counts)
                    component.counts = +component.counts
                    component.covered += new.covered - old.covered
                self.summaries[key] = new
        self.dirty.clear()
        return {"patches_rescanned": touched, "graph_cells_visited": visited}

    def fingerprint(self):
        return sorted((tuple(sorted(c.keys)), tuple(sorted(c.counts.items())), c.covered, c.boundary) for c in self.components)


class ModelTests(unittest.TestCase):
    def test_graph_cycle_counts_once(self):
        components, _ = build_components(rectangle(2, 2))
        self.assertEqual(len(components), 1)
        self.assertEqual(components[0].counts.total(), 36)
        self.assertEqual(components[0].boundary, 8)

    def test_stacked_layers_and_cliff_separate(self):
        cases = scenarios()
        self.assertEqual(describe(cases["stacked_8_blocks_apart"])["components"], 2)
        self.assertEqual(describe(cases["cliff_8_blocks"])["components"], 2)
        self.assertEqual(describe(cases["gradual_hill_2_blocks_per_cell"])["components"], 1)

    def test_height_limit(self):
        world = rectangle(2, 1)
        world[1, 0, "ground"].heights = (67,) * 9
        self.assertEqual(len(build_components(world, limit=2)[0]), 2)
        self.assertEqual(len(build_components(world, limit=3)[0]), 1)

    def test_surface_variation_and_diagonal_adjacency(self):
        world = {(0, 0, "ground"): patch(), (1, 1, "ground"): patch()}
        self.assertEqual(len(build_components(world)[0]), 2)
        world[0, 0, "ground"].heights = (64,) * 8 + (68,)
        self.assertEqual(len(build_components(world)[0]), 1)
        self.assertEqual(describe(scenarios()["continuous_sloped_surfaces"])["components"], 1)

    def test_tree_is_one_plant_with_separate_coverage(self):
        p = patch("empty")
        p.plants[1, 1] = plant_at("tree", 1, 1)
        summary = p.summary()
        self.assertEqual(summary.counts.total(), 1)
        self.assertEqual(summary.covered, 9)

    def test_eligibility_and_negative_coordinates(self):
        self.assertEqual(describe(rectangle(1, 1, "one"))["components"], 0)
        positive = describe(rectangle(4, 4, "mixed"))
        negative = describe(rectangle(4, 4, "mixed", origin=(-5, -5)))
        self.assertEqual(positive["scores"], negative["scores"])

    def test_hysteresis(self):
        stage = next_stage(12)
        self.assertEqual(stage, 1)
        self.assertEqual(next_stage(10.8, stage), 1)
        self.assertEqual(next_stage(10.79, stage), 0)
        self.assertEqual(next_stage(11.9, 0), 0)
        self.assertEqual(next_stage(0, 4), 0)

    def test_nonlinear_merge_uses_counts(self):
        a = build_components(rectangle(2, 2))[0][0]
        merged = build_components(rectangle(4, 2))[0][0]
        f = Formula("sqrt")
        self.assertAlmostEqual(f.score(merged), math.sqrt(72))
        self.assertLess(f.score(merged), 2 * f.score(a))

    def test_duplicate_dirty_events_and_bridge_split(self):
        model = CachedModel(scenarios()["groves_with_positive_bridge"])
        self.assertEqual(len(model.components), 1)
        key = (7, 0, "ground")
        for _ in range(5):
            model.set_plant(key, (0, 0), None)
            model.set_plant(key, (1, 0), None)
        self.assertEqual(model.flush()["patches_rescanned"], 1)
        self.assertEqual(len(model.components), 2)
        model.set_plant(key, (0, 0), "torchflower")
        model.set_plant(key, (1, 0), "torchflower")
        model.flush()
        self.assertEqual(len(model.components), 1)

    def test_cached_edits_match_complete_recalculation(self):
        rng = random.Random(20261204)
        model = CachedModel(rectangle(5, 5, "mixed"))
        keys = sorted(model.world)
        for _ in range(250):
            key = rng.choice(keys)
            position = (rng.randrange(SIZE), rng.randrange(SIZE))
            model.set_plant(key, position, rng.choice([None, "torchflower", "pitcher", "fern"]))
            model.flush()
            expected = CachedModel(model.world)
            self.assertEqual(model.fingerprint(), expected.fingerprint())


def growth_experiment(formula, kind):
    values = []
    for side in (1, 2, 4, 8, 16, 32):
        components, _ = build_components(rectangle(side, side, kind))
        values.append({"side": side, "score": formula.score(components[0])})
    return values


def expansion_experiment(formula):
    components, _ = build_components(rectangle(4, 4))
    before = formula.score(components[0])
    extended = rectangle(4, 4) | {(4, 0, "ground"): patch("sparse")}
    components, _ = build_components(extended)
    after = formula.score(components[0])
    return {
        "before": before, "after": after,
        "change_percent": 100 * (after / before - 1) if before else 0,
        "stage_before": next_stage(before),
        "stage_after": next_stage(after, next_stage(before)),
    }


def sweep():
    worlds = scenarios()
    compact = build_components(worlds["compact_8x8_cells"])[0][0]
    strip = build_components(worlds["strip_1x64_cells"])[0][0]
    mixed = build_components(worlds["mixed_4x4_cells"])[0][0]
    mono = build_components(worlds["compact_4x4_cells"])[0][0]
    rows = []
    for curve in ("sqrt", "harmonic"):
        for density in (0.0, 0.5, 1.0):
            for shape in (0.0, 0.5, 1.0):
                f = Formula(f"{curve}_density{density}_shape{shape}", curve, density, shape)
                expansion = expansion_experiment(f)
                rows.append({
                    "formula": f.name,
                    "strip_to_compact_ratio": f.score(strip) / f.score(compact),
                    "mixed_to_mono_ratio": f.score(mixed) / f.score(mono),
                    "expansion_change_percent": expansion["change_percent"],
                    "expansion_downgrades": expansion["stage_after"] < expansion["stage_before"],
                })
    return rows


def work_experiment():
    model = CachedModel(rectangle(100, 100, "mixed"))
    model.set_plant((50, 50, "ground"), (0, 0), "pitcher")
    local = model.flush()
    bridge = CachedModel(scenarios()["groves_with_positive_bridge"])
    for position in ((0, 0), (1, 0)):
        bridge.set_plant((7, 0, "ground"), position, None)
    split = bridge.flush()
    return {"stable_edit_in_10000_cells": local, "bridge_removal": split}


def markdown(results):
    scene = results["scenarios"]
    mono = scene["compact_4x4_cells"]["scores"]["sqrt_only"]
    mixed = scene["equal_weight_two_species_4x4_cells"]["scores"]["sqrt_only"]
    shifts = [r["scores"]["sqrt_density_shape"] for name, r in scene.items() if name.startswith("same_8x8_block_garden_shift_")]
    alignment_loss = 100 * (1 - min(shifts) / max(shifts))
    strong = results["extension"]["sqrt_density_shape"]
    soft = results["extension"]["sqrt_density_soft_shape"]
    lines = [
        "# Ancient grove: standalone simulation results", "",
        "Generated by `tools/grove_simulation.py`. This is a deterministic design model, not",
        "Minecraft gameplay code or a server performance benchmark. No formula or balance values",
        "are selected by this report.", "",
        "## Reproduce", "", "```bash",
        "python3 tools/grove_simulation.py --report docs/ancient-nature-simulation.md", "```", "",
        "The command runs model correctness checks, then writes this report and",
        "`build/grove-simulation/results.json`. Python standard library only.", "",
        "## Main findings", "",
        "- Raw area penalties overwhelm grove-wide square-root value: the constant-density expansion",
        "  example peaks and then falls to zero. Normalized candidates keep increasing for those square layouts.",
        f"- A strong normalized shape penalty still gives a {abs(strong['change_percent']):.1f}% drop after one positive-cell extension;",
        f"  the softer shape exponent gives a {abs(soft['change_percent']):.1f}% drop. The former crosses the 10% retention margin in this example.",
        f"- Equal-weight two-species planting scores {mixed / mono:.3f}× the same plant count in monoculture under square-root scoring.",
        f"- Invisible grid alignment remains significant: the candidate with the strongest shape penalty varies by {alignment_loss:.1f}%",
        "  between translations of the same 8×8-block planting. Positive-cell filtering also changes which roots qualify.",
        "- Stronger compactness factors suppress strips more, but also penalize courtyards, irregular edges and bridges.",
        "- Sqrt×density×sqrt(compactness) is worth further trials, but is not selected: its weaker strip penalty and",
        "  persistent grid sensitivity remain unresolved. One extension staying within 10% is not a general guarantee.",
        "- Connected-layer and cache checks pass within the explicit-surface model; Minecraft integration remains separate.", "",
        "## Assumptions", "",
        "- Cells are 3×3 ground positions. Each explicit surface patch has its own layer identity.",
        "- Height limit is 3 blocks; one shared-border ground pair within that limit connects patches.",
        "- Local eligibility: raw weighted plant count minus 0.2 per uncovered position must be positive.",
        "- Weights: torchflower=1, pitcher=1, hypothetical fern=1.5, hypothetical tree=6.",
        "- Each root counts once. A hypothetical tree covers a clipped 3×3 footprint in its own patch.",
        "- Stage entry thresholds are 12, 24, 48, 96, with the agreed 10% downgrade margin.",
        "- All weights, coverage rules, thresholds and species beyond vanilla starters are illustrative.",
        "- Scenario scores use the highest-scoring component, not the sum of disconnected groves.", "",
        "## Formula definitions", "",
        "Let P be grove-wide weighted plant value; D=covered/(9×active cells);",
        "K=min(1, 4×sqrt(active cells)/exposed edges). Raw penalty models subtract",
        "0.1×uncovered positions + 0.5×exposed edges. Inactive patches do not join or contribute.", "",
        "| Formula | Definition |", "|---|---|",
        "| legacy_linear | Linear P minus raw penalties, clamped to zero |",
        "| naive_grove_sqrt | Square-root P minus raw penalties, clamped to zero |",
        "| sqrt_only | Square-root P |",
        "| sqrt_density | Square-root P × D |",
        "| sqrt_density_soft_shape | Square-root P × D × sqrt(K) |",
        "| sqrt_density_shape | Square-root P × D × K |",
        "| harmonic_density_shape | Harmonic P × D × K |", "",
        "For square-root P, sum weight(type)×sqrt(total count(type)); harmonic P uses",
        "sum weight(type)×H(total count(type)). Apply the curve after merging raw counts.", "",
        "## Scenario scores", "",
        "Columns abbreviate formulas; full results and stages can be derived from the JSON.", "",
        "| Scenario | Groves | Linear/raw | Sqrt/raw | Sqrt only | Sqrt×D | Sqrt×D×√K | Sqrt×D×K | Harmonic×D×K |",
        "|---|---|---|---|---|---|---|---|---|",
    ]
    for name, row in results["scenarios"].items():
        values = " | ".join(f"{row['scores'][f.name]:.2f}" for f in FORMULAS)
        lines.append(f"| {name} | {row['components']} | {values} |")
    lines += ["", "## Constant-density expansion", "",
              "A square grove grows at constant density: five mixed plants per cell. Increasing side",
              "length should not systematically destroy its score.", "",
              "| Formula | 1×1 | 2×2 | 4×4 | 8×8 | 16×16 | 32×32 |", "|---|---|---|---|---|---|---|"]
    for f in FORMULAS:
        scores = " | ".join(f"{row['score']:.2f}" for row in results["growth"][f.name])
        lines.append(f"| {f.name} | {scores} |")
    lines += ["", "## Positive-cell extension and stage hysteresis", "",
              "Add a two-flower positive cell to the side of a full 4×4-cell flower garden.",
              "The stage column remembers the pre-extension stage and uses the 90% retention rule.", "",
              "| Formula | Before | After | Change | Stage |", "|---|---|---|---|---|"]
    for f in FORMULAS:
        r = results["extension"][f.name]
        lines.append(f"| {f.name} | {r['before']:.2f} | {r['after']:.2f} | {r['change_percent']:+.1f}% | {r['stage_before']} → {r['stage_after']} |")
    lines += ["", "## Formula parameter sweep", "",
              "Eighteen combinations compare two curves, three density exponents and three shape",
              "exponents. A lower strip/compact ratio favors compact habitat. This is diagnostic;",
              "there is no automatic winner or hidden pass criterion.", "",
              "Stage flags depend on illustrative thresholds; variants that start at stage 0 cannot",
              "downgrade. Use percentage changes to compare their sensitivity fairly.", "",
              "| Variant | Strip / equal-area compact | Mixed / monoculture | Extension change | Extension downgrades |",
              "|---|---|---|---|---|"]
    for r in results["sweep"]:
        lines.append(f"| {r['formula']} | {r['strip_to_compact_ratio']:.3f} | {r['mixed_to_mono_ratio']:.3f} | {r['expansion_change_percent']:+.1f}% | {r['expansion_downgrades']} |")
    lines += ["", "## Cache work, not runtime predictions", "",
              "| Edit | Dirty patches rescanned | Graph cells visited |", "|---|---|---|"]
    for name, r in results["work"].items():
        lines.append(f"| {name} | {r['patches_rescanned']} | {r['graph_cells_visited']} |")
    lines += ["", "Stable edits update cached component counts without graph traversal. This harness",
              "rebuilds all active components after topology changes to expose a pessimistic baseline;",
              "production should restrict that work to affected components and budget it across ticks.", "",
              "## Verified model behavior", "",
              "- Graph cycles count patches once; tree value is separate from coverage.",
              "- Stacked floors eight blocks apart remain two groves; gradual slopes connect.",
              "- A cliff separates patches; 2- and 3-block height limits differ at their boundary.",
              "- Removing/restoring a planted bridge splits/merges components.",
              "- Duplicate notifications do not double-count; negative coordinates preserve scores.",
              "- Cached plant edits match full recalculation over 250 seeded random edits.",
              "- Hysteresis retains a stage at exactly 90%, requires full re-entry, and handles large drops.", "",
              "## Limits and next validation", "",
              "The model receives explicit ground patches. It does not discover surfaces from Minecraft",
              "blocks, recognize real trees, model terrain edits in the cache, process chunk loading,",
              "persist data, write biome palettes, render conversion, or run creature AI. Border",
              "continuity and coverage footprints are candidate rules, not finalized world behavior.", "",
              "A 3×3 scoring grid and Minecraft 26.3's four-block biome lattice still need an overlap",
              "policy and eventual in-game validation. Small model correctness checks do not prove",
              "all cache invalidation paths or server performance. No Gradle build is needed for this",
              "standard-library design tool; Minecraft integration will require its own checks.", ""]
    return "\n".join(lines)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, default=Path("build/grove-simulation"))
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    outcome = unittest.TextTestRunner(verbosity=1).run(unittest.defaultTestLoader.loadTestsFromTestCase(ModelTests))
    if not outcome.wasSuccessful():
        raise SystemExit(1)
    results = {
        "model": {"cell_size": SIZE, "height_limit": HEIGHT_LIMIT, "weights": WEIGHTS,
                  "local_ground_cost": LOCAL_GROUND_COST, "thresholds": THRESHOLDS, "random_seed": 20261204},
        "scenarios": {name: describe(world) for name, world in scenarios().items()},
        "growth": {f.name: growth_experiment(f, "half_mixed") for f in FORMULAS},
        "extension": {f.name: expansion_experiment(f) for f in FORMULAS},
        "sweep": sweep(), "work": work_experiment(),
    }
    args.output_dir.mkdir(parents=True, exist_ok=True)
    raw_path = args.output_dir / "results.json"
    raw_path.write_text(json.dumps(results, indent=2, sort_keys=True) + "\n")
    report_path = args.report or args.output_dir / "report.md"
    report_path.parent.mkdir(parents=True, exist_ok=True)
    report_path.write_text(markdown(results))
    print(f"Model checks: {outcome.testsRun} passed")
    print(f"Scenarios: {len(results['scenarios'])}; formula variants: {len(results['sweep'])}")
    print(f"Report: {report_path}")
    print(f"Raw results: {raw_path}")


if __name__ == "__main__":
    main()
