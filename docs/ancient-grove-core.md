# Ancient Grove core: 0.6.0

0.6.0 implements peaceful biome restoration using existing torchflowers and pitcher plants.
It supplies stages, saved habitat state and actual biome conversion for the later ancient-nature
releases. The [planning guide](ancient-nature.md) describes the expansion and proposed rewards.

## Trying it in a world

1. In the Overworld, cultivate torchflowers and pitcher plants on dirt, farmland or moss.
2. Expand a connected garden. Combining both species raises its value more efficiently than
   planting only one species. A compact 12 × 12 mixed planting, surrounded by suitable ground,
   reaches stage 1 with the default settings; a 16 × 16 torchflower planting also works.
3. Give the incremental tracker time to finish. At stage 1 the garden becomes an Ancient Grove,
   with different grass, foliage, water and sky colors. F3 reports `vanillareforged:ancient_grove`.
4. With operator permissions, stand in the garden and run `/grove` to inspect stage, score and
   qualifying ground area. This is a development aid, not a required survival interaction.
5. Remove enough plants to drop below the retention threshold. The saved original biomes return.
   Save/reopen the world and revisit unloaded areas to check continuity.

Stages 1–4 currently share one biome and the existing forest baseline for climate and spawning.
Conversion changes biome samples and synchronizes them to clients; it does not regenerate terrain
or grow trees. Sniffer digging, loot, breeding and plant growth retain their existing behavior.
New discoveries, mobs, trees, premium food and farming rewards arrive in later minor versions.

## Surface and plant recognition

- A root is the ground block directly beneath a torchflower, torchflower crop, pitcher plant
  or pitcher crop. Crop ages and adult forms share a species and weight. Pitcher upper halves
  never add another root. Potted plants do not count.
- Suitable ground belongs to `#vanillareforged:ancient_grove_soil`: by default `#minecraft:dirt`,
  farmland, moss, pale moss, mud and muddy mangrove roots. The block above must be dry and
  must not have a full collision cube. Datapacks can extend the tag.
- Around each candidate ground block, a moving 3 × 3 window selects the nearest suitable ground
  height in each column, at most `heightLimit` blocks away. Equal-distance ties choose the lower
  height. The entire window's selected heights must fit within that same limit.
- The window qualifies when `sum(raw plant weights) - emptyGroundPenalty * (9 - covered) > 0`.
  Covered means a rooted ancient plant in this release. Missing surface columns also contribute
  to the nine-position penalty, so cutting soil away does not erase the empty-ground penalty.
- Qualifying positions link along cardinal directions when their ground heights differ by at
  most `heightLimit`. Local windows can overlap, but roots and ground positions count once.
  Gradual hills can rise farther overall. Layers separated by more than the limit stay
  independent unless a qualifying surface path connects them.

Cached ground is restricted to columns within two blocks of a known root and heights within
twice the height limit. This includes the support needed by the moving windows. Samples are
keyed by actual ground positions; cache alignment and negative coordinates do not change scores.

## Score and stages

For each connected grove:

```text
P = sum(plantWeights[species] * sqrt(rootCount[species]))
D = covered qualifying ground / qualifying ground area
K = min(1, 4 * sqrt(qualifying ground area) / exposed cardinal edges)
score = P * D * sqrt(K)
```

An edge is exposed when no qualifying neighbor exists on that side within the height limit.
The local eligibility test uses raw weights; square roots apply once to grove-wide species
counts. Compact layouts and variety are encouraged without an exact species checklist.

| Stage | Enter at score | Retain at score |
|---|---:|---:|
| 0 | Starting state | Original biome |
| 1 | 12 | 10.8 |
| 2 | 24 | 21.6 |
| 3 | 48 | 43.2 |
| 4 | 96 | 86.4 |

Promotion requires the full entry threshold. A stage is retained at 90% of its entry threshold;
larger losses can drop several stages at once. The current stage is saved because a score inside
the retention band alone cannot determine it. Merges and splits inherit the highest previous
stage represented in each resulting component, then apply its actual score and retention rule.

The values are initial tuning defaults. Later plants can carry different weights, so reaching
stage 4 with the two starting species is not the intended final progression. The 10% margin
softens redesign losses; it does not guarantee every possible extension raises the score.

## Biome ownership

Stage 0 preserves the original biome; stages 1–4 use `vanillareforged:ancient_grove`.
The conversion band covers qualifying ground through three blocks above it. Minecraft stores
biomes in 4 × 4 × 4 samples, so this band and its horizontal edge round to native sample boundaries.
Surface scores still use independent block positions.

Where layers claim the same native sample, the ground nearest the sample's vertical center
decides its stage. Equal-distance ties favor a restored claimant. Stage-0 ground participates in
ownership too, protecting a nearby upper garden from a restored lower one. Closely packed layers
can have independent scores even where the biome palette cannot represent every boundary.

The original biome identifier is saved before the first replacement, per native sample. Returning
to stage 0 restores that identifier, including areas spanning multiple original biomes. If another
system changed a sample away from the Ancient Grove, restoration leaves its replacement alone.
Missing original registry entries retain their saved identifiers for a later retry on chunk load.

## Server configuration

The server creates `config/worlds-rekindled/grove.json` on startup:

```json
{
  "plantWeights": {
    "torchflower": 1.0,
    "pitcher": 1.0
  },
  "stageThresholds": [12.0, 24.0, 48.0, 96.0],
  "downgradeMargin": 0.1,
  "emptyGroundPenalty": 0.2,
  "heightLimit": 3
}
```

Restart the server after changing it. Weights must be finite and positive for both recognized
species; thresholds must contain four positive increasing values. The margin accepts `[0, 0.5)`,
the penalty accepts finite nonnegative values, and the height limit accepts integers 1–8.
Invalid configuration logs a warning and uses the complete defaults. Adding a weight key alone
does not add plant recognition. Existing saved habitats are reconciled under the new settings.

## Updates and persistence

The server tracks only the Overworld. Chunk-load events scan sections containing recognized
plants or saved roots; a rotating background pass reconciles one loaded chunk every 20 ticks
when the previous scan queue is empty. Palette checks skip unrelated sections. A narrow
`LevelChunk.setBlockState` hook covers planting, breaking, natural growth, explosions and commands;
background scans also catch edits that bypass that hook. No tracker operation force-loads chunks.

Each level tick has separate work limits:

| Work | Maximum per tick |
|---|---:|
| Section discovery | 2,048 block positions |
| Saved-root neighborhood refresh | 2 roots |
| Saved-ground reconciliation | 64 positions |
| Terrain resampling | 256 positions |
| Local membership resampling | 256 positions |
| Affected component rebuild | 512 steps |
| Changed-component biome walk | 256 positions |
| Biome reconciliation | 32 native samples |

Species/coverage edits that preserve membership adjust component counters directly. Membership
changes rebuild affected components, including splits, across ticks. An edit touching an active
rebuild cancels that job and queues its affected components again; other groves remain independent.
New component ownership is published together when the rebuild finishes. Biome writes wait for
discovery, terrain and graph queues to settle and are grouped by chunk/section before client sync.
Large edits therefore appear after a delay. A quiet world lets the queues drain; sustained edits
can postpone conversion. The limits bound work units, not a guaranteed wall-clock tick duration.

`vanillareforged:ancient_groves` saved data (schema 1) contains roots, known ground, qualifying
samples, component membership/stages and original biome identifiers. Chunk unloads preserve these
summaries and do not reduce scores. Loaded chunks are reconciled against actual blocks; offline
parts retain their last-known state. Chunk loads also retry pending biome conversion/restoration.
Server restarts rebuild graph connectivity while preserving saved stages for hysteresis.

## Verification

```bash
python3 tools/grove_surface_simulation.py
./gradlew build
```

The simulator checks the selected formula independently of Minecraft. Grove GameTests compare
its score with Java, test shifted layouts, stacked gardens, slopes, split/merge and interrupted
rebuilds, stable edits, stage retention through codec reloads, real biome conversion and reversal,
discovery without placement hooks, and stage changes during a partially processed biome walk.
