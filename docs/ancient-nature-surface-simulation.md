# Ancient grove: surface-footprint simulation

Successor to [the fixed-cell simulation](ancient-nature-simulation.md). Cache boundaries
no longer determine eligible habitat, coverage, perimeter or species counts. This report
uses illustrative numerical settings. The selected core design is square-root plant value
× coverage × square-root compactness, with a 10% downgrade margin. Other formulas and the
12% margin remain comparisons, not selected alternatives.

## Reproduce

```bash
python3 tools/grove_surface_simulation.py --report docs/ancient-nature-surface-simulation.md
```

Python standard library only. The command runs both legacy and new model checks and writes
`build/grove-surface-simulation/results.json` plus this report.

## Findings

- All nine cache-grid offsets preserve counts, component counts, scores and stages for
  flowers, orchard, courtyard, hillside and stacked-floor examples: score spread is zero.
- Cache sizes 3, 4 and 5, shifted cache origins, negative coordinates, tree coverage across
  tile edges, and seeded irregular plantings also pass invariance checks.
- The original positive extension changes the strong-shape candidate by -2.44%
  and the soft-shape candidate by -1.22% in the revised model.
- A broader strong-shape extension check finds 2/60 cases exceeding a 10% drop
  and 1/60 exceeding 12%. Alignment invariance does not guarantee monotonic expansion.
- These are model results, not measured Minecraft tick times or proof of engine integration.

## Model rules

- Explicit ground points include X, Y and Z. Separated stacked floors retain separate surfaces.
- Every ground point samples a moving 3×3 neighborhood, choosing the closest ground height
  in each neighboring column within 3 blocks. Neighborhood height range must also be ≤3.
- A position qualifies when nearby raw plant weight minus 0.2 per uncovered neighborhood
  position is positive. Neighborhoods establish membership; their values are never summed.
- Qualifying positions connect cardinally when their ground-height difference is ≤3.
- Each root counts once in its component. A tree covers a 3×3 footprint across cache borders.
- Density D is actual covered qualifying ground / actual qualifying footprint area.
- Compactness K=min(1, 4×sqrt(footprint area)/exposed surface edges). The reference perimeter
  uses cardinal block edges; different layers are not flattened into a shared coverage mask.
- Plant weights and stage thresholds remain the legacy illustrative values. Square-root and
  harmonic curves use grove-wide raw counts. Both 10% and 12% margins are compared.
- Scenario adapters infer missing ground and a two-block halo from nearest ground height
  within each synthetic layer. This adapter does not represent Minecraft surface discovery.

## Translation invariance

Each example is translated through all nine X/Z offsets modulo 3. No thresholds are retuned
between offsets. Additional tests move roots over a fixed padded flat surface.

| Layout | Runs | Groves | Counted roots | Identical counts/scores/stages | Maximum score spread |
|---|---|---|---|---|---|
| flowers_8x8 | 9 | 1 | 64 | True | 0.000000000000 |
| orchard | 9 | 1 | 112 | True | 0.000000000000 |
| courtyard | 9 | 1 | 432 | True | 0.000000000000 |
| hill | 9 | 1 | 144 | True | 0.000000000000 |
| stacked | 9 | 2 | 288 | True | 0.000000000000 |

## Revised scenario scores

These names retain their legacy cell dimensions for comparison. Scores now use ground
positions, so absolute scores differ; thresholds need recalibration after formula choice.

| Layout | Groves | Roots counted / total | Sqrt only | Sqrt×D | Sqrt×D×√K | Sqrt×D×K | Harmonic×D×K |
|---|---|---|---|---|---|---|---|
| one_flower | 0 | 0 / 1 | 0.000 | 0.000 | 0.000 | 0.000 | 0.000 |
| small_3x3_block_garden | 1 | 9 / 9 | 3.000 | 1.286 | 1.231 | 1.178 | 1.111 |
| compact_4x4_cells | 1 | 144 / 144 | 12.000 | 9.000 | 8.954 | 8.908 | 4.120 |
| equal_weight_two_species_4x4_cells | 1 | 144 / 144 | 16.944 | 12.708 | 12.643 | 12.578 | 7.207 |
| mixed_4x4_cells | 1 | 144 / 144 | 24.249 | 18.187 | 18.093 | 18.000 | 11.584 |
| orchard_4x4_cells | 1 | 112 / 112 | 43.799 | 33.371 | 33.069 | 32.769 | 25.804 |
| compact_8x8_cells | 1 | 576 / 576 | 24.000 | 20.571 | 20.541 | 20.510 | 5.926 |
| strip_1x64_cells | 1 | 576 / 576 | 24.000 | 14.311 | 7.998 | 4.470 | 1.292 |
| mixed_strip_1x64_cells | 1 | 576 / 576 | 48.497 | 28.918 | 16.162 | 9.033 | 3.805 |
| sparse_8x8_cells | 1 | 128 / 128 | 11.314 | 2.623 | 2.623 | 2.623 | 1.260 |
| courtyard | 1 | 432 / 432 | 42.000 | 31.720 | 25.854 | 21.073 | 9.747 |
| two_separate_groves | 2 | 288 / 288 | 24.249 | 18.187 | 18.093 | 18.000 | 11.584 |
| groves_with_positive_bridge | 1 | 304 / 304 | 35.078 | 23.592 | 17.764 | 13.375 | 6.927 |
| gradual_hill_2_blocks_per_cell | 1 | 144 / 144 | 24.249 | 17.117 | 15.689 | 14.381 | 9.255 |
| continuous_sloped_surfaces | 1 | 144 / 144 | 24.249 | 17.117 | 15.689 | 14.381 | 9.255 |
| cliff_8_blocks | 2 | 144 / 144 | 17.146 | 12.103 | 11.870 | 11.642 | 8.973 |
| stacked_8_blocks_apart | 2 | 288 / 288 | 24.249 | 18.187 | 18.093 | 18.000 | 11.584 |
| same_8x8_block_garden_shift_0_0 | 1 | 64 / 64 | 8.000 | 5.333 | 5.279 | 5.226 | 3.099 |
| same_8x8_block_garden_shift_0_1 | 1 | 64 / 64 | 8.000 | 5.333 | 5.279 | 5.226 | 3.099 |
| same_8x8_block_garden_shift_0_2 | 1 | 64 / 64 | 8.000 | 5.333 | 5.279 | 5.226 | 3.099 |
| same_8x8_block_garden_shift_1_0 | 1 | 64 / 64 | 8.000 | 5.333 | 5.279 | 5.226 | 3.099 |
| same_8x8_block_garden_shift_1_1 | 1 | 64 / 64 | 8.000 | 5.333 | 5.279 | 5.226 | 3.099 |
| same_8x8_block_garden_shift_1_2 | 1 | 64 / 64 | 8.000 | 5.333 | 5.279 | 5.226 | 3.099 |
| same_8x8_block_garden_shift_2_0 | 1 | 64 / 64 | 8.000 | 5.333 | 5.279 | 5.226 | 3.099 |
| same_8x8_block_garden_shift_2_1 | 1 | 64 / 64 | 8.000 | 5.333 | 5.279 | 5.226 | 3.099 |
| same_8x8_block_garden_shift_2_2 | 1 | 64 / 64 | 8.000 | 5.333 | 5.279 | 5.226 | 3.099 |
| negative_coordinates | 1 | 144 / 144 | 24.249 | 18.187 | 18.093 | 18.000 | 11.584 |

## Positive extension: 10% versus 12%

To isolate retention sensitivity from illustrative threshold calibration, assume each
formula's pre-extension score is exactly its current stage-entry threshold. Retention
columns show whether the post-extension score stays above 90% or 88% of that value.

| Formula | Before | After | Change | Retains at 10% | Retains at 12% |
|---|---|---|---|---|---|
| sqrt_only | 12.000 | 12.083 | +0.69% | True | True |
| sqrt_density | 9.000 | 9.001 | +0.01% | True | True |
| sqrt_density_soft_shape | 8.954 | 8.844 | -1.22% | True | True |
| sqrt_density_shape | 8.908 | 8.690 | -2.44% | True | True |
| harmonic_density_shape | 4.120 | 4.002 | -2.87% | True | True |

## Broader extension check

Sixty cases: five grove sizes × four planting mixes × three extension positions.
Each adds two flowers outside an established planting. Counts are diagnostic, not
a statistical estimate of real player behavior or a proof for every layout.

| Formula | Cases | Drops >10% | Drops >12% | Worst change |
|---|---|---|---|---|
| sqrt_only | 60 | 0 | 0 | +0.00% |
| sqrt_density | 60 | 0 | 0 | -1.48% |
| sqrt_density_soft_shape | 60 | 0 | 0 | -6.78% |
| sqrt_density_shape | 60 | 2 | 1 | -12.35% |
| harmonic_density_shape | 60 | 2 | 1 | -13.52% |

## Constant-density expansion

The five-plant-per-legacy-cell mixed layout expands at constant density.

| Side in legacy cells | Sqrt only | Sqrt×D | Sqrt×D×√K | Sqrt×D×K | Harmonic×D×K |
|---|---|---|---|---|---|
| 1 | 4.328 | 1.665 | 1.581 | 1.501 | 1.560 |
| 2 | 8.657 | 3.764 | 3.705 | 3.647 | 3.606 |
| 4 | 17.314 | 8.344 | 8.307 | 8.270 | 6.299 |
| 8 | 34.627 | 17.815 | 17.793 | 17.772 | 9.229 |
| 16 | 69.255 | 36.967 | 36.955 | 36.944 | 12.173 |

## Incremental work counters

| Edit | Ground positions rechecked | Cache tiles touched | Graph positions visited |
|---|---|---|---|
| stable_edit_9216_ground_positions | 9 | 4 | 0 |
| duplicate_notification | 0 | 0 | 0 |
| remove_bridge | 24 | 4 | 172 |

Repeated identical notifications do no work. Dirty neighborhoods are deduplicated.
Species/coverage changes update cached component counts without graph traversal when
membership is unchanged. This harness rebuilds all active components on topology changes;
the production implementation should restrict and budget that work. Counters are not Java
runtime predictions. Cached root/tree edits are compared with complete rescans.

## Remaining validation

Grid alignment is resolved for these models and checked cases. Plant weights, local
eligibility, restoration size and stage thresholds remain tuning questions. The selected
soft shape formula and 10% margin passed the sampled extension cases. Strong shape/density
factors can still reduce progress on real changes to footprint, independently of caching.

Explicit surfaces and static-terrain edit tests do not validate actual tree recognition,
terrain mutation hooks, chunk loading, saved-data migrations, biome reversal, biome palette
overlap, client synchronization or creature AI. Those require subsequent Minecraft integration.
Nearby stacked surfaces and deliberate ramps also need final continuity rules. No gameplay
code, release version or biome registry is changed by this experiment.
