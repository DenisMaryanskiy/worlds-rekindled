"""Surface-footprint successor to grove_simulation.py; Python standard library only.

python3 tools/grove_surface_simulation.py --report docs/ancient-nature-surface-simulation.md

The legacy model is retained for comparison. This model receives explicit ground
surfaces; it does not implement terrain discovery, biome writes, or Minecraft AI.
"""

from __future__ import annotations

import argparse
from collections import Counter, defaultdict, deque
from dataclasses import dataclass
import json
import math
from pathlib import Path
import random
import unittest

if __package__:
    from . import grove_simulation as legacy
else:
    import grove_simulation as legacy


Point = tuple[int, int, int]  # x, ground y, z
FORMULAS = tuple(f for f in legacy.FORMULAS if not f.raw_penalties)
SELECTED_FORMULA = "sqrt_density_soft_shape"
SELECTED_MARGIN = 0.1


@dataclass
class SurfaceWorld:
    ground: set[Point]
    roots: dict[Point, str]

    def translated(self, dx, dz):
        def move(p):
            return p[0] + dx, p[1], p[2] + dz
        return SurfaceWorld({move(p) for p in self.ground}, {move(p): t for p, t in self.roots.items()})


def plane(width, depth, y=64, origin=(0, 0)):
    return {(x + origin[0], y, z + origin[1]) for x in range(width) for z in range(depth)}


def from_legacy(world):
    """Expand synthetic patches to surfaces, padding terrain independently of cache cells.

    Missing ground and a two-block halo are filled by nearest seeded height within
    each scenario layer. This is a scenario adapter, not an engine heightmap rule.
    """
    layers = defaultdict(dict)
    roots = {}
    for (cx, cz, layer), patch in world.items():
        for z in range(legacy.SIZE):
            for x in range(legacy.SIZE):
                y = patch.heights[z * legacy.SIZE + x]
                layers[layer][cx * legacy.SIZE + x, cz * legacy.SIZE + z] = y
        for (x, z), plant in patch.plants.items():
            y = patch.heights[z * legacy.SIZE + x]
            roots[cx * legacy.SIZE + x, y, cz * legacy.SIZE + z] = plant.species
    ground = set()
    for layer in layers.values():
        min_x, max_x = min(x for x, _ in layer) - 2, max(x for x, _ in layer) + 2
        min_z, max_z = min(z for _, z in layer) - 2, max(z for _, z in layer) + 2
        pending = deque(sorted(layer))
        while pending:
            x, z = pending.popleft()
            for dx, dz in legacy.SIDES:
                p = x + dx, z + dz
                if min_x <= p[0] <= max_x and min_z <= p[1] <= max_z and p not in layer:
                    layer[p] = layer[x, z]
                    pending.append(p)
        ground.update((x, y, z) for (x, z), y in layer.items())
    return SurfaceWorld(ground, roots)


@dataclass(frozen=True)
class Sample:
    eligible: bool
    species: str | None
    covered: bool


@dataclass
class SurfaceComponent:
    points: set[Point]
    counts: Counter
    covered: int
    boundary: int

    @property
    def density(self):
        return self.covered / len(self.points)

    @property
    def compactness(self):
        return min(1.0, 4 * math.sqrt(len(self.points)) / self.boundary)


class SurfaceModel:
    """Cache blocks of samples; scoring never consults cache-tile boundaries.

    Plant edits invalidate only a bounded neighborhood. For this harness topology
    changes rebuild all active surface components; production can restrict that work
    and schedule it across ticks. Terrain itself is static during cached edit tests.
    """

    def __init__(self, world, cache_size=3, cache_origin=(0, 0), height_limit=3):
        self.world = SurfaceWorld(set(world.ground), dict(world.roots))
        self.cache_size = cache_size
        self.cache_origin = cache_origin
        self.height_limit = height_limit
        self.columns = defaultdict(list)
        for x, y, z in sorted(self.world.ground):
            self.columns[x, z].append(y)
        self.windows = {p: self._window(p) for p in self.world.ground}
        self.neighbors = {p: self._neighbors(p) for p in self.world.ground}
        self.coverage = Counter()
        for p, species in self.world.roots.items():
            if p not in self.world.ground:
                raise ValueError(f"Root has no ground: {p}")
            self.coverage.update(self._cover(p, species))
        self.tiles = defaultdict(dict)
        self._write_samples({p: self._sample(p) for p in self.world.ground})
        self._rebuild()
        self.dirty = set()

    def _tile_key(self, p):
        ox, oz = self.cache_origin
        return (p[0] - ox) // self.cache_size, (p[2] - oz) // self.cache_size

    def _cached(self, p):
        return self.tiles[self._tile_key(p)][p]

    def _write_samples(self, updates):
        for p, sample in updates.items():
            self.tiles[self._tile_key(p)][p] = sample

    def _nearest(self, x, z, y):
        choices = [other for other in self.columns.get((x, z), ()) if abs(other - y) <= self.height_limit]
        return (x, min(choices, key=lambda other: (abs(other - y), other)), z) if choices else None

    def _window(self, p):
        x, y, z = p
        positions = tuple(
            other for dx in (-1, 0, 1) for dz in (-1, 0, 1)
            if (other := self._nearest(x + dx, z + dz, y)) is not None
        )
        if max(q[1] for q in positions) - min(q[1] for q in positions) > self.height_limit:
            return ()
        return positions

    def _neighbors(self, p):
        x, y, z = p
        return tuple(tuple(
            (x + dx, other, z + dz)
            for other in self.columns.get((x + dx, z + dz), ())
            if abs(other - y) <= self.height_limit
        ) for dx, dz in legacy.SIDES)

    def _cover(self, p, species):
        x, y, z = p
        radius = 1 if species == "tree" else 0
        return {
            other for dx in range(-radius, radius + 1) for dz in range(-radius, radius + 1)
            if (other := self._nearest(x + dx, z + dz, y)) is not None
        }

    def _sample(self, p):
        window = self.windows[p]
        value = sum(legacy.WEIGHTS[self.world.roots[q]] for q in window if q in self.world.roots)
        covered = sum(self.coverage[q] > 0 for q in window)
        return Sample(
            bool(window) and value - legacy.LOCAL_GROUND_COST * (9 - covered) > 1e-9,
            self.world.roots.get(p), self.coverage[p] > 0,
        )

    def _rebuild(self):
        active = {p for tile in self.tiles.values() for p, s in tile.items() if s.eligible}
        remaining = set(active)
        self.components = []
        for start in sorted(active):
            if start not in remaining:
                continue
            pending, members = [start], {start}
            remaining.remove(start)
            while pending:
                p = pending.pop()
                for side in self.neighbors[p]:
                    for other in side:
                        if other in remaining:
                            remaining.remove(other)
                            members.add(other)
                            pending.append(other)
            counts = Counter(self.world.roots[p] for p in members if p in self.world.roots)
            boundary = sum(
                not any(other in active for other in side)
                for p in members for side in self.neighbors[p]
            )
            self.components.append(SurfaceComponent(
                members, counts, sum(self.coverage[p] > 0 for p in members), boundary,
            ))
        self.membership = {p: component for component in self.components for p in component.points}
        return len(active)

    def _invalidate_around(self, changed):
        for x, y, z in changed:
            for dx in (-1, 0, 1):
                for dz in (-1, 0, 1):
                    self.dirty.update(
                        (x + dx, other, z + dz)
                        for other in self.columns.get((x + dx, z + dz), ())
                        if abs(other - y) <= self.height_limit
                    )

    def set_root(self, p, species):
        if p not in self.world.ground:
            raise ValueError(f"Root has no ground: {p}")
        old = self.world.roots.get(p)
        if old == species:
            return
        changed = {p}
        if old is not None:
            cover = self._cover(p, old)
            self.coverage.subtract(cover)
            changed.update(cover)
            for q in cover:
                if self.coverage[q] == 0:
                    del self.coverage[q]
        if species is None:
            self.world.roots.pop(p, None)
        else:
            self.world.roots[p] = species
            cover = self._cover(p, species)
            self.coverage.update(cover)
            changed.update(cover)
        self._invalidate_around(changed)

    def flush(self):
        updates = {p: self._sample(p) for p in self.dirty}
        topology_changed = any(s.eligible != self._cached(p).eligible for p, s in updates.items())
        if topology_changed:
            self._write_samples(updates)
            visited = self._rebuild()
        else:
            visited = 0
            for p, new in updates.items():
                old = self._cached(p)
                if new.eligible:
                    component = self.membership[p]
                    if old.species is not None:
                        component.counts[old.species] -= 1
                        if not component.counts[old.species]:
                            del component.counts[old.species]
                    if new.species is not None:
                        component.counts[new.species] += 1
                    component.covered += int(new.covered) - int(old.covered)
                self._write_samples({p: new})
        tiles = {self._tile_key(p) for p in self.dirty}
        work = {"positions_rechecked": len(updates), "cache_tiles_touched": len(tiles), "graph_positions_visited": visited}
        self.dirty.clear()
        return work

    def scores(self):
        return {f.name: max((f.score(c) for c in self.components), default=0.0) for f in FORMULAS}

    def signature(self):
        return sorted((len(c.points), tuple(sorted(c.counts.items())), c.covered, c.boundary) for c in self.components)

    def fingerprint(self):
        return sorted((tuple(sorted(c.points)), tuple(sorted(c.counts.items())), c.covered, c.boundary) for c in self.components)

    def describe(self):
        return {
            "components": len(self.components),
            "surface_positions": sum(len(c.points) for c in self.components),
            "counted_roots": sum(c.counts.total() for c in self.components),
            "total_roots": len(self.world.roots), "scores": self.scores(),
            "stages": {name: legacy.next_stage(score) for name, score in self.scores().items()},
        }


def flower_garden():
    return SurfaceWorld(plane(24, 24, origin=(-8, -8)), {(x, 64, z): "torchflower" for x in range(8) for z in range(8)})


def bridge_world():
    world = SurfaceWorld(plane(36, 12, origin=(-3, -3)), {})
    for x in list(range(6)) + list(range(24, 30)):
        for z in range(6):
            world.roots[x, 64, z] = "torchflower"
    for x in range(6, 24):
        world.roots[x, 64, 2] = "torchflower"
        world.roots[x, 64, 3] = "torchflower"
    return world


class SurfaceTests(unittest.TestCase):
    def test_translation_keeps_all_roots_scores_and_stages(self):
        world = flower_garden()
        baseline = SurfaceModel(world).describe()
        for dx in range(3):
            for dz in range(3):
                shifted = SurfaceWorld(world.ground, {(x + dx, y, z + dz): t for (x, y, z), t in world.roots.items()})
                self.assertEqual(SurfaceModel(shifted).describe(), baseline)
        self.assertEqual(baseline["counted_roots"], 64)

    def test_tree_coverage_crosses_cache_boundaries(self):
        world = SurfaceWorld(plane(16, 16, origin=(-5, -5)), {(0, 64, 0): "tree"})
        expected = SurfaceModel(world).describe()
        for dx in range(3):
            for dz in range(3):
                self.assertEqual(SurfaceModel(world.translated(dx, dz)).describe(), expected)
        self.assertEqual(expected["counted_roots"], 1)
        self.assertEqual(sum(c.covered for c in SurfaceModel(world).components), 9)

    def test_cache_size_and_origin_are_not_gameplay(self):
        world = flower_garden()
        expected = SurfaceModel(world).describe()
        for size in (3, 4, 5):
            for origin in ((0, 0), (1, 2), (-2, -1)):
                self.assertEqual(SurfaceModel(world, size, origin).describe(), expected)

    def test_layers_cliffs_and_slopes(self):
        worlds = legacy.scenarios()
        for name, count in [("stacked_8_blocks_apart", 2), ("cliff_8_blocks", 2),
                            ("continuous_sloped_surfaces", 1), ("gradual_hill_2_blocks_per_cell", 1)]:
            self.assertEqual(len(SurfaceModel(from_legacy(worlds[name])).components), count, name)

    def test_high_layers_do_not_share_counts(self):
        ground = plane(12, 12, 64) | plane(12, 12, 72)
        roots = {(x, 64, z): "torchflower" for x in range(3, 9) for z in range(3, 9)}
        roots.update({(x, 72, z): "pitcher" for x in range(3, 9) for z in range(3, 9)})
        model = SurfaceModel(SurfaceWorld(ground, roots))
        self.assertEqual(sorted(tuple(c.counts.items()) for c in model.components), [(('pitcher', 36),), (('torchflower', 36),)])

    def test_root_counts_do_not_repeat_in_overlapping_windows(self):
        world = from_legacy(legacy.rectangle(2, 2))
        model = SurfaceModel(world)
        self.assertEqual(len(model.components), 1)
        self.assertEqual(model.components[0].counts.total(), 36)
        self.assertGreater(len(model.components[0].points), 36)

    def test_negative_coordinates(self):
        world = flower_garden()
        self.assertEqual(SurfaceModel(world).describe(), SurfaceModel(world.translated(-17, -19)).describe())

    def test_cached_tree_and_species_edits_match_rescan(self):
        rng = random.Random(20261204)
        world = SurfaceWorld(plane(14, 14), {})
        model = SurfaceModel(world)
        for _ in range(100):
            p = rng.randrange(3, 11), 64, rng.randrange(3, 11)
            species = rng.choice([None, "tree", "torchflower", "pitcher", "fern"])
            model.set_root(p, species)
            model.flush()
            self.assertEqual(model.fingerprint(), SurfaceModel(model.world).fingerprint())
        self.assertEqual(model.flush()["positions_rechecked"], 0)

    def test_split_merge_and_idempotent_updates(self):
        model = SurfaceModel(bridge_world())
        self.assertEqual(len(model.components), 1)
        for x in range(13, 17):
            for z in (2, 3):
                model.set_root((x, 64, z), None)
                model.set_root((x, 64, z), None)
        model.flush()
        self.assertEqual(len(model.components), 2)
        for x in range(13, 17):
            for z in (2, 3):
                model.set_root((x, 64, z), "torchflower")
        model.flush()
        self.assertEqual(len(model.components), 1)
        self.assertEqual(model.fingerprint(), SurfaceModel(model.world).fingerprint())

    def test_ten_and_twelve_percent_retention(self):
        self.assertEqual(legacy.next_stage(10.6, 1, margin=0.10), 0)
        self.assertEqual(legacy.next_stage(10.6, 1, margin=0.12), 1)
        self.assertEqual(legacy.next_stage(10.56, 1, margin=0.12), 1)
        self.assertEqual(legacy.next_stage(10.55, 1, margin=0.12), 0)
        self.assertEqual(legacy.next_stage(11.9, 0, margin=0.12), 0)

    def test_seeded_irregular_gardens_translate(self):
        rng = random.Random(77)
        for _ in range(8):
            roots = {(x, 64, z): rng.choice(tuple(legacy.WEIGHTS)) for x in range(8) for z in range(8) if rng.random() < 0.45}
            world = SurfaceWorld(plane(16, 16, origin=(-4, -4)), roots)
            expected = SurfaceModel(world).describe()
            for dx in range(3):
                for dz in range(3):
                    self.assertEqual(SurfaceModel(world.translated(dx, dz)).describe(), expected)


def translation_experiment():
    worlds = {
        "flowers_8x8": flower_garden(),
        "orchard": from_legacy(legacy.rectangle(4, 4, "orchard")),
        "courtyard": from_legacy(legacy.scenarios()["courtyard"]),
        "hill": from_legacy(legacy.scenarios()["continuous_sloped_surfaces"]),
        "stacked": from_legacy(legacy.scenarios()["stacked_8_blocks_apart"]),
    }
    result = {}
    for name, world in worlds.items():
        runs = [SurfaceModel(world.translated(dx, dz)).describe() for dx in range(3) for dz in range(3)]
        baseline = runs[0]
        result[name] = {
            "runs": 9, "counted_roots": baseline["counted_roots"],
            "components": baseline["components"], "identical_counts_scores_stages": all(r == baseline for r in runs),
            "max_score_spread": max(max(r["scores"][f.name] for r in runs) - min(r["scores"][f.name] for r in runs) for f in FORMULAS),
        }
    return result


def extension_experiment():
    world = from_legacy(legacy.rectangle(4, 4))
    model = SurfaceModel(world)
    before = model.scores()
    model.set_root((12, 64, 0), "torchflower")
    model.set_root((13, 64, 0), "torchflower")
    work = model.flush()
    after = model.scores()
    return {
        f.name: {"before": before[f.name], "after": after[f.name],
                 "change_percent": 100 * (after[f.name] / before[f.name] - 1),
                 "retains_at_entry_10": after[f.name] + 1e-9 >= 0.90 * before[f.name],
                 "retains_at_entry_12": after[f.name] + 1e-9 >= 0.88 * before[f.name]}
        for f in FORMULAS
    }, work


def growth_experiment():
    rows = []
    for side in (1, 2, 4, 8, 16):
        model = SurfaceModel(from_legacy(legacy.rectangle(side, side, "half_mixed")))
        rows.append({"side_in_old_cells": side, **model.describe()})
    return rows


def margin_stress():
    """Look for counterexamples, not just one hand-picked extension."""
    result = {f.name: {"cases": 0, "drops_over_10": 0, "drops_over_12": 0, "worst_change_percent": 0.0} for f in FORMULAS}
    for side in (2, 3, 4, 6, 8):
        for kind in ("flowers", "mixed", "half_mixed", "orchard"):
            world = from_legacy(legacy.rectangle(side, side, kind))
            base = SurfaceModel(world).scores()
            for offset in (0, side * 3 // 2, side * 3 - 1):
                model = SurfaceModel(world)
                model.set_root((side * 3, 64, offset), "torchflower")
                model.set_root((side * 3 + 1, 64, offset), "torchflower")
                model.flush()
                after = model.scores()
                for f in FORMULAS:
                    row = result[f.name]
                    change = 100 * (after[f.name] / base[f.name] - 1)
                    row["cases"] += 1
                    row["drops_over_10"] += change < -10 - 1e-9
                    row["drops_over_12"] += change < -12 - 1e-9
                    if change < row["worst_change_percent"]:
                        row["worst_change_percent"] = change
                        row["worst_case"] = {"side": side, "kind": kind, "offset": offset}
    return result


def work_experiment():
    world = SurfaceWorld(plane(96, 96), {(x, 64, z): "torchflower" for x in range(96) for z in range(96)})
    model = SurfaceModel(world)
    model.set_root((48, 64, 48), "pitcher")
    stable = model.flush()
    model.set_root((48, 64, 48), "pitcher")
    duplicate = model.flush()
    split = SurfaceModel(bridge_world())
    for x in range(13, 17):
        for z in (2, 3):
            split.set_root((x, 64, z), None)
    return {"stable_edit_9216_ground_positions": stable, "duplicate_notification": duplicate, "remove_bridge": split.flush()}


def markdown(results):
    strong = results["extension"]["sqrt_density_shape"]
    soft = results["extension"]["sqrt_density_soft_shape"]
    stress = results["margin_stress"]["sqrt_density_shape"]
    rows = [
        "# Ancient grove: surface-footprint simulation", "",
        "Successor to [the fixed-cell simulation](ancient-nature-simulation.md). Cache boundaries",
        "no longer determine eligible habitat, coverage, perimeter or species counts. This report",
        "uses illustrative numerical settings. The selected core design is square-root plant value",
        "× coverage × square-root compactness, with a 10% downgrade margin. Other formulas and the",
        "12% margin remain comparisons, not selected alternatives.", "",
        "## Reproduce", "", "```bash",
        "python3 tools/grove_surface_simulation.py --report docs/ancient-nature-surface-simulation.md", "```", "",
        "Python standard library only. The command runs both legacy and new model checks and writes",
        "`build/grove-surface-simulation/results.json` plus this report.", "",
        "## Findings", "",
        "- All nine cache-grid offsets preserve counts, component counts, scores and stages for",
        "  flowers, orchard, courtyard, hillside and stacked-floor examples: score spread is zero.",
        "- Cache sizes 3, 4 and 5, shifted cache origins, negative coordinates, tree coverage across",
        "  tile edges, and seeded irregular plantings also pass invariance checks.",
        f"- The original positive extension changes the strong-shape candidate by {strong['change_percent']:+.2f}%",
        f"  and the soft-shape candidate by {soft['change_percent']:+.2f}% in the revised model.",
        f"- A broader strong-shape extension check finds {stress['drops_over_10']}/{stress['cases']} cases exceeding a 10% drop",
        f"  and {stress['drops_over_12']}/{stress['cases']} exceeding 12%. Alignment invariance does not guarantee monotonic expansion.",
        "- These are model results, not measured Minecraft tick times or proof of engine integration.", "",
        "## Model rules", "",
        "- Explicit ground points include X, Y and Z. Separated stacked floors retain separate surfaces.",
        "- Every ground point samples a moving 3×3 neighborhood, choosing the closest ground height",
        "  in each neighboring column within 3 blocks. Neighborhood height range must also be ≤3.",
        "- A position qualifies when nearby raw plant weight minus 0.2 per uncovered neighborhood",
        "  position is positive. Neighborhoods establish membership; their values are never summed.",
        "- Qualifying positions connect cardinally when their ground-height difference is ≤3.",
        "- Each root counts once in its component. A tree covers a 3×3 footprint across cache borders.",
        "- Density D is actual covered qualifying ground / actual qualifying footprint area.",
        "- Compactness K=min(1, 4×sqrt(footprint area)/exposed surface edges). The reference perimeter",
        "  uses cardinal block edges; different layers are not flattened into a shared coverage mask.",
        "- Plant weights and stage thresholds remain the legacy illustrative values. Square-root and",
        "  harmonic curves use grove-wide raw counts. Both 10% and 12% margins are compared.",
        "- Scenario adapters infer missing ground and a two-block halo from nearest ground height",
        "  within each synthetic layer. This adapter does not represent Minecraft surface discovery.", "",
        "## Translation invariance", "",
        "Each example is translated through all nine X/Z offsets modulo 3. No thresholds are retuned",
        "between offsets. Additional tests move roots over a fixed padded flat surface.", "",
        "| Layout | Runs | Groves | Counted roots | Identical counts/scores/stages | Maximum score spread |",
        "|---|---|---|---|---|---|",
    ]
    for name, r in results["translation"].items():
        rows.append(f"| {name} | {r['runs']} | {r['components']} | {r['counted_roots']} | {r['identical_counts_scores_stages']} | {r['max_score_spread']:.12f} |")
    rows += ["", "## Revised scenario scores", "",
             "These names retain their legacy cell dimensions for comparison. Scores now use ground",
             "positions, so absolute scores differ; thresholds need recalibration after formula choice.", "",
             "| Layout | Groves | Roots counted / total | Sqrt only | Sqrt×D | Sqrt×D×√K | Sqrt×D×K | Harmonic×D×K |",
             "|---|---|---|---|---|---|---|---|"]
    for name, r in results["scenarios"].items():
        scores = " | ".join(f"{r['scores'][f.name]:.3f}" for f in FORMULAS)
        rows.append(f"| {name} | {r['components']} | {r['counted_roots']} / {r['total_roots']} | {scores} |")
    rows += ["", "## Positive extension: 10% versus 12%", "",
             "To isolate retention sensitivity from illustrative threshold calibration, assume each",
             "formula's pre-extension score is exactly its current stage-entry threshold. Retention",
             "columns show whether the post-extension score stays above 90% or 88% of that value.", "",
             "| Formula | Before | After | Change | Retains at 10% | Retains at 12% |",
             "|---|---|---|---|---|---|"]
    for f in FORMULAS:
        r = results["extension"][f.name]
        rows.append(f"| {f.name} | {r['before']:.3f} | {r['after']:.3f} | {r['change_percent']:+.2f}% | {r['retains_at_entry_10']} | {r['retains_at_entry_12']} |")
    rows += ["", "## Broader extension check", "",
             "Sixty cases: five grove sizes × four planting mixes × three extension positions.",
             "Each adds two flowers outside an established planting. Counts are diagnostic, not",
             "a statistical estimate of real player behavior or a proof for every layout.", "",
             "| Formula | Cases | Drops >10% | Drops >12% | Worst change |", "|---|---|---|---|---|"]
    for f in FORMULAS:
        r = results["margin_stress"][f.name]
        rows.append(f"| {f.name} | {r['cases']} | {r['drops_over_10']} | {r['drops_over_12']} | {r['worst_change_percent']:+.2f}% |")
    rows += ["", "## Constant-density expansion", "",
             "The five-plant-per-legacy-cell mixed layout expands at constant density.", "",
             "| Side in legacy cells | Sqrt only | Sqrt×D | Sqrt×D×√K | Sqrt×D×K | Harmonic×D×K |",
             "|---|---|---|---|---|---|"]
    for r in results["growth"]:
        values = " | ".join(f"{r['scores'][f.name]:.3f}" for f in FORMULAS)
        rows.append(f"| {r['side_in_old_cells']} | {values} |")
    rows += ["", "## Incremental work counters", "",
             "| Edit | Ground positions rechecked | Cache tiles touched | Graph positions visited |",
             "|---|---|---|---|"]
    for name, r in results["work"].items():
        rows.append(f"| {name} | {r['positions_rechecked']} | {r['cache_tiles_touched']} | {r['graph_positions_visited']} |")
    rows += ["", "Repeated identical notifications do no work. Dirty neighborhoods are deduplicated.",
             "Species/coverage changes update cached component counts without graph traversal when",
             "membership is unchanged. This harness rebuilds all active components on topology changes;",
             "the production implementation should restrict and budget that work. Counters are not Java",
             "runtime predictions. Cached root/tree edits are compared with complete rescans.", "",
             "## Remaining validation", "",
             "Grid alignment is resolved for these models and checked cases. Plant weights, local",
             "eligibility, restoration size and stage thresholds remain tuning questions. The selected",
             "soft shape formula and 10% margin passed the sampled extension cases. Strong shape/density",
             "factors can still reduce progress on real changes to footprint, independently of caching.", "",
             "Explicit surfaces and static-terrain edit tests do not validate actual tree recognition,",
             "terrain mutation hooks, chunk loading, saved-data migrations, biome reversal, biome palette",
             "overlap, client synchronization or creature AI. Those require subsequent Minecraft integration.",
             "Nearby stacked surfaces and deliberate ramps also need final continuity rules. No gameplay",
             "code, release version or biome registry is changed by this experiment.", ""]
    return "\n".join(rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output-dir", type=Path, default=Path("build/grove-surface-simulation"))
    parser.add_argument("--report", type=Path)
    args = parser.parse_args()
    loader = unittest.defaultTestLoader
    suite = unittest.TestSuite([loader.loadTestsFromTestCase(legacy.ModelTests), loader.loadTestsFromTestCase(SurfaceTests)])
    outcome = unittest.TextTestRunner(verbosity=1).run(suite)
    if not outcome.wasSuccessful():
        raise SystemExit(1)
    worlds = legacy.scenarios()
    extension, extension_work = extension_experiment()
    result = {
        "model": {"cache_size": 3, "window_radius": 1, "height_limit": 3,
                  "weights": legacy.WEIGHTS, "local_ground_cost": legacy.LOCAL_GROUND_COST,
                  "thresholds": legacy.THRESHOLDS, "margins": [0.1, 0.12],
                  "selected_formula": SELECTED_FORMULA, "selected_margin": SELECTED_MARGIN},
        "translation": translation_experiment(),
        "scenarios": {name: SurfaceModel(from_legacy(world)).describe() for name, world in worlds.items()},
        "extension": extension, "extension_work": extension_work,
        "margin_stress": margin_stress(), "growth": growth_experiment(), "work": work_experiment(),
    }
    args.output_dir.mkdir(parents=True, exist_ok=True)
    raw = args.output_dir / "results.json"
    raw.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
    report = args.report or args.output_dir / "report.md"
    report.parent.mkdir(parents=True, exist_ok=True)
    report.write_text(markdown(result))
    print(f"Model checks: {outcome.testsRun} passed")
    print(f"Scenarios: {len(worlds)}; translation cases: 45; extension cases: 60 per formula")
    print(f"Report: {report}")
    print(f"Raw results: {raw}")


if __name__ == "__main__":
    main()
