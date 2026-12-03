# Ancient nature: planning guide

Status: **0.6.0 core implemented; in-game tuning and later-stage content pending**.
Recorded: 2026-12-02. Core implementation: 2026-12-04; see the
[implementation and playtesting guide](ancient-grove-core.md) for current behavior.
Latest algorithm decisions: 2026-12-04; see the follow-up at the end of this guide.

Standalone models have now been run: see the latest
[surface-footprint results](ancient-nature-surface-simulation.md) and the earlier
[fixed-cell results](ancient-nature-simulation.md).
Reproduce the latest with
`python3 tools/grove_surface_simulation.py --report docs/ancient-nature-surface-simulation.md`.
They compare formulas and check graph/cache behavior without implementing Minecraft gameplay.
The softer shape formula and 10% downgrade margin are selected. Numerical coefficients and stage
thresholds remain illustrative pending in-game tuning.

This guide captures the current discussion for Worlds Rekindled. It distinguishes agreed
direction from proposed content and unresolved mechanics. It is not an implementation checklist
or a promise that every candidate feature will ship.

The broader comparison of possible future expansions is in
[Recent Minecraft updates: development opportunities](recent-updates-analysis.md).
The completed [Pale Garden design](pale-garden.md) is a reference for an earlier expansion.

## 1. Purpose

Give ancient plants a meaningful role by letting players restore ancient nature in their own
worlds. The sniffer's existing discovery behavior is a suitable foundation; the problem is the
limited practical role of what it discovers, rather than a need to replace the sniffer.

Current loop, summarized:

> Find a sniffer egg → raise a sniffer → recover ancient plants → grow decorations.

Selected direction:

> Find an egg → raise a sniffer → cultivate ancient plants → expand an ancient grove → discover
> further species → develop a richer, useful habitat.

The player sees progress in the landscape: a small planting becomes an actual biome of ancient
nature. Restoration, exploration, cultivation and caring for creatures provide the experience.

## 2. Agreed direction

- **Peaceful progression.** Reward bringing nature back. New combat challenges, bosses and
  dungeons are outside this expansion's intended direction.
- **Grove growth drives discoveries.** As the grove becomes larger, the sniffer can find more
  kinds of ancient plants. Those discoveries let the player expand and enrich the grove further.
- **Actual biome conversion.** The player transforms a chosen part of their world into ancient
  nature with its own registered biome ID. Stage 0 retains the original biome; reaching stage 1
  starts conversion. Returning to stage 0 restores the original biome; downgrades between stages
  1–4 retain the ancient biome ID. Exact boundaries and vertical extent remain open.
- **Surface-based progression with grid caching.** Fixed cells are storage and invalidation
  containers, not habitat boundaries. Moving local neighborhoods determine eligible ground;
  connected qualifying surfaces form groves. Count roots once, measure the actual footprint and
  apply diminishing returns to grove-wide counts per type. Weights and thresholds are tuned
  through simulations. Translating an identical habitat must preserve its scores and stages.
- **Independent stacked habitats.** Sufficiently separated surface layers are separate groves,
  even at the same X/Z coordinates. Each has its own counts, progression and biome-conversion
  region. They can share the registered ancient biome ID without sharing their growth state.
- **Downgrade margin.** Enter stage `s` at threshold `T(s)` and retain it while the score is at
  least `0.9 * T(s)`. Fall below that value to downgrade. Exact thresholds remain to be tuned.
- **Sniffer-led recovery.** As restoration progresses, the sniffer discovers further vegetation
  and dormant life such as eggs or cocoons. Future discoveries follow the current stage after a
  downgrade; previously recovered plants, eggs and animals are retained. Species and recovery
  details remain open.
- **Five stages.** Stage 0 is the existing sniffer and plants. The intended structure adds a mob
  and a meaningful feature at each later stage. Species and rewards can move between stages.
- **Complementary rewards.** Later rewards improve survival in additional ways while keeping
  earlier rewards useful. Bigger numerical bonuses should not make earlier discoveries obsolete.
- **Plantlike creatures.** Ancient mobs should share the sniffer's plantlike visual character.
  Vegetation is part of their bodies and explains the materials players can harvest from them.
- **Visible progress.** Plants, trees and eventually possible wildlife make the player's work
  apparent without relying on an abstract progression meter.
- **Meaningful plant rewards.** New vegetation should offer beauty and useful outcomes. New
  potion recipes or stew effects are not the chosen solution.
- **Design before implementation.** Discuss the systems and their connections before starting
  each release's implementation. Deliver the shared core first, then develop stage content in
  separate minor versions; later content details can be settled when their release is planned.

## 3. Central progression: the growing grove

The accepted scaffold is a feedback loop:

1. Plant the sniffer's initial discoveries.
2. Expand the ancient planting.
3. The larger grove makes additional plant species discoverable by the sniffer.
4. Cultivate those discoveries, changing the grove's appearance and possibilities.
5. Continue toward an established ancient habitat with lasting rewards.

The exact discovery conditions and the species available at each stage remain open. Five stages
are planned, but the ordering of rewards is deliberately flexible.

### Suggested progression shape

The current stage scaffold is below. All new-mob placements are provisional. The selected roster
is burrower, harvesting moth, moss-bearing tortoise and a Diplodocus-inspired building helper.
The self-renewing garden remains a major reward, but its unlock stage can move independently of
the building companion. No numerical thresholds or final art designs have been selected.

| Stage | Current direction | Status |
|---|---|---|
| 0 | Existing sniffer, torchflowers and pitcher plants | Starting point |
| 1 | Expanded undergrowth and a burrower offering small renewable gifts | Provisional placement |
| 2 | Flowering/fruiting vegetation and a moth that harvests ripe produce | Role selected; placement and bed requirements open |
| 3 | More developed vegetation and a tortoise whose moss makes enriched bone meal | Role selected; placement and balance open |
| 4 | Diplodocus-inspired companion helping players reach building positions | Role selected; placement and controls open |

Ground cover, trees, a canopy and wildlife should make development visible. New plants, premium
fruit and self-renewing beds still need placement in the sequence. Each stage must be reachable
using earlier discoveries. The moth fills the gardener role; a separate fifth new mob is not needed.

### Proposed design principles to confirm

- Measure meaningful planted area rather than rewarding dense stacks of identical plants.
- Allow different layouts: a forest, orchard or garden around buildings should be viable.
- Favor a varied-looking habitat without requiring an exact shopping list of species. A separate
  numerical diversity bonus is not part of the current weighted-sum proposal.
- A manageable grove should eventually support all discoveries; avoid requiring players to
  replace enormous areas of existing nature.
- Make new discoveries arrive soon enough after expansion that the player understands the cause.
- Use sniffer behavior and visual feedback to communicate newly available discoveries.
- Let recovered species propagate, so each new planting does not require another rare dig.
- Preserve existing decorative uses and player control over where large vegetation grows.
- Favor forgiving redesign: harvesting, moving plants or removing a flower should not erase
  earned progress or endanger established animals.

### Surface graph and cache model

Agreed foundation:

- Use fixed, non-overlapping cache cells of configurable size `n × n`.
- Score ancient plant quantities using independently tunable weights for each plant type.
- Qualify ground positions through moving local planting/coverage neighborhoods. Cache boundaries
  must not change which roots or ground positions count.
- Join qualifying surface positions under the local height-continuity rules and use the connected
  grove's total to determine its stage.
- Deduplicate roots and ground positions; overlapping neighborhoods determine membership only.
- Cache samples and invalidate nearby positions on relevant changes. Cache cell size and origin
  must not affect gameplay scores.

### Selected core rules

The following proposals were accepted on 2026-12-04. They are the current contract; earlier
formula examples and review questions later in the guide remain analysis history.

| Area | Agreed rule |
|---|---|
| Habitat eligibility | Use moving local planting/coverage neighborhoods to determine positive surface membership, independently of the grove-wide nonlinear score and cache boundaries |
| Grove value | Aggregate raw species counts across connected eligible patches, then apply diminishing returns |
| Stage score | Weighted grove-wide square-root plant value × actual coverage ratio × square-root compactness |
| Plant identity | Count each rooted plant once; measure its ground coverage separately |
| Maturity and harvest | Distinguish plant presence, maturity/value and harvest state; picking fruit does not remove its tree's contribution |
| Biome reversal | Restore saved original biome identities on returning to stage 0; stages 1–4 share the ancient biome ID |
| Discovery after downgrade | Future finds follow the current stage, while recovered plants, eggs and animals remain |
| Geometry | Develop surface-connection and bounded conversion-region rules as core implementation proposals, including stacked layers and overlaps |

The response curve and normalized factors are selected below. The local eligibility coefficients,
plant weights, stage thresholds and tree/maturity recognition rules remain numerical tuning or
release-specific implementation details.

### Selected progression formula

```text
P = sum(weight(type) * sqrt(root_count(type)) for each type in grove)
D = covered qualifying ground / qualifying surface area
K = min(1, 4 * sqrt(qualifying surface area) / exposed surface edges)
score = P * D * sqrt(K)
```

An empty grove has score zero. Membership comes from local positive planting/coverage windows,
not from this component-wide score. Counts and coverage are deduplicated across windows and cache
tiles. `sqrt(K)` is the selected softer shape penalty. Use a 10% downgrade margin: enter stage
`s` at `T(s)`, retain it at `score >= 0.9 * T(s)`, otherwise downgrade. Save the current stage.

The simulator names this formula `sqrt_density_soft_shape`. It passed translation-invariance
checks and all 60 sampled extension cases stayed within the 10% margin; this is evidence for the
design, not a guarantee for every possible layout. Stronger shape penalties and 12% margins remain
historical comparisons. No additional product-level decisions block preparing the 0.6.0 core;
surface recognition, bounded graph work and biome-write overlap/recovery are implementation tasks
to specify and verify under the selected behavior.

The current simulation baseline uses `3 × 3` cache cells, separate moving `3 × 3` sampling windows,
and a local height-difference limit of 2 or 3 blocks. The exact height test and limit remain to be
selected. Sampling windows intentionally overlap but do not add duplicate score. One X/Z cache
tile may contain several surface patches at different heights. Track patches separately so stacked
gardens do not pool their counts or stages merely because horizontal footprints overlap. Earlier
whole-cell qualification and `4 × 4` examples below are analysis history, not the current model.

A surface-following model is discussed below in the
[review follow-up](#follow-up-positive-cells-diminishing-returns-and-surface-geometry).

### Earlier additive scoring proposal

The user's refinement replaces the separate plant-variety term with a weighted sum over plant
types. Larger or more significant vegetation can contribute more than small flowers. Exact
counting rules and weights remain to be selected. Empty-ground and boundary penalties below are
proposed refinements, not final balance rules:

The [2026-12-03 algorithm review](#12-algorithm-review-2026-12-03) identifies non-monotonic growth
and grid-alignment problems in this candidate formula. It is not ready to implement unchanged.
The formulas here describe the earlier additive model. Grove-wide diminishing returns are now
selected; local cell eligibility and grove-wide stage value must be specified separately.

```text
q(i) = sum(w(t) * N(i, t) for each qualifying plant type t) - c * E(i)
S(grove) = max(0, sum(q(i) for each cell in grove) - d * B(grove))
```

| Term | Proposed meaning |
|---|---|
| `N(i, t)` | Number of qualifying plants of type `t` assigned to cell `i` |
| `w(t)` | Tunable nonnegative contribution of one plant of type `t` |
| `E(i)` | Eligible ground positions in the cell without qualifying ancient planting |
| `B(grove)` | Number of cell edges exposed to cells outside the grove |
| `c`, `d` | Nonnegative, empirically tuned penalty coefficients |

For example only, a tree weight of 6 and a flower weight of 1 would give two trees 12 positive
points versus nine flowers' 9 points, before penalties. These are not chosen balance values.

Unrestored ground can equivalently be included as a category in the sum with weight `-c`; the
separate term keeps the meaning explicit. Boundary shape remains a distinct geometric term.
Type weights distinguish vegetation value but do not inherently reward diversity: repeated
plantings of the most efficient type may score best. Test that outcome before deciding whether
any additional diversity or density rule is necessary.

The empty-ground penalty represents insufficient restoration, not the original biome's identity.
Conversion itself must not remove the penalty or change the score without a planting change.
Do not count every log, leaf or block of a multi-block plant as a separate plant. Assign each
plant to a canonical base/root cell, including trees spanning several cells. Ground coverage for
the empty-ground penalty is a separate measurement; whether tree canopies or root areas cover
ground remains open. Maturity can affect eligibility or weight if adopted later.

The boundary penalty favors compact plantings over long narrow strips of the same planted area.
It discourages thin shapes rather than guaranteeing every undesirable shape is impossible; its
strength depends on the maximum per-cell contribution and coefficients. Too large a penalty would
also discourage natural edges. Test compact groves, lines, sparse grids, courtyards, paths and
narrow bridges between established patches before choosing coefficients.

Following the user's review response, graph membership uses positive `q(i)`, before the separate
component boundary penalty. Zero and negative cells are outside the component; they cannot bridge
two groves. This supersedes the earlier planted-occupancy proposal. It does not by itself guarantee
that the perimeter-adjusted component score increases when a positive cell joins. Diminishing
returns apply to grove-wide counts per plant type. Their response function and the local positive
eligibility calculation remain open; there is no selected separate diversity bonus.

### Proposed incremental updates

- Recalculate affected cells when qualifying plants are placed, removed, grown, harvested or
  destroyed. Not every such event necessarily changes their score.
- Update connected-grove totals from cached cell values. New connecting cells can merge groves;
  removal of connecting cells can split them and requires reconsidering the affected connections.
- Deduplicate cell membership. Adding a plant in an existing cell must replace its cached
  contribution, not append that cell's full score again.
- Queue and batch changes, and reconcile saved data when necessary. Unloading an area must not
  be interpreted as removing all its plants or severing its grove.

"Only calculate new plants" therefore means incremental updates to affected cells, not ignoring
removals or changes to previously counted plants. Data ownership, persistence, update frequency,
stage thresholds, conversion geometry and vertical limits remain to be designed in 0.6.0. Reversal
to the original biome at stage 0 is selected.

## 4. Plants, trees and building materials

Desired content includes new trees, plants, building blocks and decorations that make the grove
worth creating for builders and gardeners as well as players seeking practical rewards.

The existing torchflower and pitcher plant should participate meaningfully in the progression.
How they contribute is unresolved. Suggestions discussed include torchflowers helping the
sniffer discover further species and pitcher plants supporting small ancient creatures.

Neither suggestion is an agreed mechanic. It is also undecided whether existing plants develop
into larger forms or help the sniffer recover separate tree seeds. Large growth should be a
deliberate player choice so decorative flowerbeds remain usable.

Visual planning should cover the canopy, understory and ground together. A coherent collection
could include fruit trees, ferns, roots and ground cover. One distinctive wood family with
several vegetation forms is a possible scope choice; the number of wood sets is not decided.

## 5. Fruit as a practical reward

The user proposed a harvestable fruit with excellent saturation: establishing this mid-game
habitat could reward the player with one of the best everyday foods.

Design intentions to develop:

- Make the orchard useful through ordinary harvesting and eating.
- Give sustained value to the restored habitat after its initial discoveries.
- Keep the reward peaceful and understandable, without potion or stew effects.

Suggestions, still unconfirmed:

- Directly edible and normally stackable fruit.
- Clearly visible ripening and harvesting that preserves the tree.
- A modest orchard that can supply its owner without constant maintenance.
- Growing space and ripening time as continuing constraints.

Nutrition, saturation, yield, ripening time, bonemeal behavior, animal uses and automation policy
remain open. Earlier food numbers were illustrative discussion points, not chosen balance values.

## 6. Candidate animal: the burrower

User proposal: a digging worm- or snake-like peaceful mob that occasionally brings mineral finds
as gratitude for the player's actions. Common gifts could include small amounts of copper, iron
or gold; diamonds and emeralds would be rare.

Its identity should differ from the sniffer: the sniffer recovers lost life, while the burrower
finds small mineral treasures. Exact appearance, name, acquisition, food and care interactions
are undecided.

**Decided:** gifts are small and renewable. They may be periodic or follow simple player actions.
Common rewards are metal nuggets; valuable finds are rare. Whether "jewelry" means gems or separate
collectible ornaments still needs clarification before specifying items.

Output, trigger, cooldown and scaling through multiple animals or breeding remain open. The goal
is an occasional useful bonus rather than an industrial mineral-production mechanic.

## 7. Plantlike creature design and candidate roles

All new creatures should belong visually to the same ancient nature as the sniffer. The precise
balance of animal anatomy and vegetation is open, but their plantlike character is a requirement.

Possible visual interpretations include rootlike limbs, leafy plumage, a moss-covered shell or
fernlike growths. These are examples rather than approved model designs. Harvested plant materials
should have an identifiable source on the creature; that source should visibly recover or regrow.
Harvesting should fit peaceful care of a living creature. Mineral gifts are finds the burrower
uncovers, not necessarily something its body grows.

### Harvesting moth

**Selected:** a plantlike moth visibly harvests ripe produce. It fills the gardener role discussed
for the self-renewing garden, rather than requiring another creature. Growth-speed and pollination
bonuses are earlier alternatives, not selected requirements.

Supported crops, activity schedule, working range, field assignment and treatment of ordinary
farmland remain open. The proposed baseline is to leave harvested produce for collection. Whether
it can work outside restored biomes is also undecided.

### Tortoise and gardening material

**Selected direction:** collect regrowing moss from a plantlike tortoise and use it to make
enriched bone meal that treats a small patch per use. This supports active gardening, while the
moth handles harvesting. Moss collection, regrowth, recipe, patch size, supported plants and
landscaping behavior remain to be specified.

Shell-based armor and situational set bonuses were considered, but are not selected requirements.
They would introduce a separate equipment system and need justification before adding scope.

### Diplodocus-inspired building companion

**Selected:** include a plantlike long-necked creature that helps with building. The player can
ride it into position and climb its neck to reach elevated work areas. Its purpose is access and
stable footing during building, not another transport animal with storage. Cargo storage is
outside this creature's design.

Settling/staying, neck positioning, climbing, safe descent, dimensions and working height remain
open. Physical interaction and multiplayer reliability need a focused feasibility check before
committing detailed models and animations. Its stage is flexible, and it does not have to carry
the entire final-stage reward by itself.

### Parked alternatives

Grove-to-grove travel was declined as too difficult and specific. Another cargo animal was also
not considered a valuable enough reward. These are outside the current plan. The earlier separate
gardener-bird idea is superseded by the harvesting moth.

## 8. Preservation, resin and amber

Amber was an initial concept for preserved insects or eggs and recovering ancient creatures.
The user wants material logic to remain consistent with the Pale Garden content.

The existing expansion uses resin and amber-colored Resin Glass; its design also lists amber
preservation displays as a possible future use. A second equivalent amber material should not
be introduced without a clear distinction.

Alternatives discussed, all still open:

- Reuse existing resin for optional specimen displays or preservation-themed decoration.
- Recover dormant eggs or cocoons from ancient soil or roots instead of enclosing every egg in
  a new amber resource.
- Treat preserved insects as collectible specimens; a separate living insect mob is optional.

Sniffer-led discovery of dormant life as the grove develops is agreed. The particular eggs or
cocoons, their preservation, hatching conditions and any required Pale Garden connection remain
open. Keeping that expansion optional was suggested, but is not yet a confirmed dependency rule.

## 9. Habitat behavior and rewards

Proposed approach: vegetation enables discoveries and may help animals settle or breed. Once
raised, creatures should be forgiving to keep and potentially useful away from the original grove.
This would support gardens, zoos and building sites without demanding constant ecosystem care.

Whether habitat quality affects production or animal behavior is unresolved. The soft shape
formula and 10% downgrade margin are selected. Downgrades
restrict future discoveries but do not remove recovered life. Returning to stage 0 restores the
original biome. No additional upkeep mechanic is selected; conversion geometry remains open.

### Major farming reward: a self-renewing garden

The user accepted a farming reward where established crops can be harvested repeatedly without
manual replanting. The preferred proposal combines permanent planting beds with a creature that
tends them. This rewards establishing an ecosystem with less repetitive farm maintenance.

The proposed mechanism is ancient humus applied to farmland. Plants retain their roots after
harvest and regrow. The harvesting moth harvests ripe crops from designated beds, leaving produce
for collection; players can also harvest the beds themselves. Humus, its acquisition and the exact
interaction remain design proposals rather than final item or block specifications.

Initial design boundaries to confirm:

- Start with ordinary field crops; trees, giant fungi and decorative plants need separate rules.
- Designated beds give players control over where the helper works.
- Use ordinary growth rates as a starting point: reduced maintenance is the main benefit.
- Account for retained roots when deciding produce and seed drops.
- Define collection, breeding, interaction with enriched bone meal and automation before implementation.

The reward can move between stages if needed. Creature designs and harvestable materials should
support the ecosystem visually rather than serve as arbitrary unlock tokens.

| Reward | Current status |
|---|---|
| Richer ancient landscape, plants and building materials | Core direction; roster open |
| Premium harvestable fruit | Desired practical reward; production, balance and stage open |
| Burrower gratitude gifts | Small and renewable; trigger, output and stage open |
| Moth harvesting ripe produce | Selected; supported crops, behavior and stage open |
| Tortoise moss for enriched bone meal | Selected direction; recipe, area effect and stage open |
| Self-renewing garden tended by moths | Selected direction; exact mechanics and unlock stage flexible |
| Diplodocus-inspired building companion | Selected; climbing, controls, dimensions and stage open; no cargo storage |
| Preserved specimens | Optional concept |
| XP for harvesting or establishing a biosphere | Optional user suggestion, not a requirement |
| Discovery/restoration advancements | Assistant suggestion, not a selected reward system |

XP should not substitute for the restoration's practical and visual rewards. No XP amounts,
repeatability rules or biosphere-completion detector have been selected.

## 10. Release roadmap

Agreed delivery approach: separate the shared biome/progression core from individual stages.
Reward order remains flexible, so the content labels below are provisional.

| Minor version | Planned scope |
|---|---|
| 0.6.0 | Registered ancient biome, grid scoring, connected-grove tracking, stage calculation, persistence and stage-1 biome conversion |
| 0.7.0 | Stage 1 vegetation, creature, reward and discovery details |
| 0.8.0 | Stage 2 vegetation, creature, reward and discovery details |
| 0.9.0 | Stage 3 vegetation, creature, reward and discovery details |
| 0.10.0 | Stage 4 vegetation, creature, reward and discovery details |

0.6.0 should use existing torchflowers and pitcher plants to exercise the core without requiring
later-stage assets. Shared progression/discovery interfaces can be prepared there; unavailable
content must not be presented as obtainable. Version numbers here are planning targets and do not
change the current mod version or changelog.

### Core specification and tuning for 0.6.0

- Grid size, adjacency and vertical eligibility.
- Plant counting rules, formula, coefficients and initial stage thresholds.
- Score changes, connected-grove merges/splits, saved data and chunk lifecycle behavior.
- Where biome conversion applies and how saved original identities are restored at stage 0.
- Persisted stage with a 10% downgrade margin; current-stage discovery eligibility, retained
  recovered life, feedback and shared-player behavior.

Core verification should include duplicate updates, graph cycles, merges, splits, plant removal,
restart/unload behavior and shape comparisons. Stage-specific art and creature behavior can be
settled ahead of each later release.

## 11. Later content decisions

1. **Vegetation contributions:** how later plants and trees participate in the core counting rules,
   including maturity and propagation.
2. **Discovery sequence:** species roster, conditions, timing, duplicate finds and how progression
   is communicated without making the player guess hidden rules.
3. **Sniffer continuity:** how it stays relevant as the grove grows and after species are recovered.
4. **Propagation:** how plants and trees reproduce, spread or grow into larger forms.
5. **Fruit:** source, harvest behavior, nutritional target, output and automation.
6. **Burrower:** acquisition, care, gift quantities, frequency and scaling of renewable rewards.
7. **Creature interactions:** moth harvesting behavior, tortoise moss collection and regrowth,
   and the building companion's climbing, staying and safe descent; plantlike anatomy for all.
8. **Animal recovery:** egg/cocoon sources, hatching, breeding and the role of habitat conditions.
9. **Material consistency:** resin reuse, specimen preservation and expansion dependencies.
10. **Persistence and shared play:** what belongs to the grove, the sniffer or an individual player;
    how moving, rebuilding and multiple participants affect progress.
11. **Garden capstone:** supported crops, permanent beds, humus acquisition, harvest and seed yields,
    helper behavior, collection and interactions with the other farming benefits.
12. **Scope and feedback:** final content boundary, flexible stage assignments, art direction,
    discovery cues, advancements and whether XP adds anything necessary.

The user selected a core-first sequence, beginning with 0.6.0. Remaining content questions can be
settled later. This guide records planning decisions and their analysis history; current 0.6.0
implementation details are in the [core guide](ancient-grove-core.md).

## 12. Algorithm review: 2026-12-03

This review evaluates the current proposal; recommendations here do not silently replace agreed
rules. The weighted plant sum and cached grid remain useful foundations. Negative territory
penalties, component-wide stage inheritance and persistence need additional design before 0.6.0.

### Reproduced scoring counterexamples

A small standalone calculation used `4 × 4` cells, flower weight `1`, empty-ground penalty `0.1`
and boundary penalty `0.5`. Every ground position in the example is eligible. These deliberately
illustrative coefficients establish possible failure modes, not final balance values.

| Planting | Plants | Occupied cells | Exposed edges | Score |
|---|---|---|---|---|
| One full cell | 16 | 1 | 4 | 14.0 |
| Same patch plus one flower in an adjacent cell | 17 | 2 | 6 | 12.5 |
| Original 16-flower patch shifted by one block | 16 | 2 | 6 | 11.4 |
| Twelve full cells in a line | 192 | 12 | 26 | 179.0 |
| Twelve full cells in a rectangle | 192 | 12 | 14 | 185.0 |

Consequences:

- Adding a plant in a previously empty cell can lower the stage score. In the example the new
  cell adds one flower, fifteen empty positions and two net boundary edges.
- Removing a sparse extension can increase the score.
- Identical planting shapes can score differently depending on invisible grid alignment.
- A modest perimeter penalty still lets a long strip accumulate arbitrarily high scores.

For a line of `k` cells with equal pre-boundary contribution `q`, the unclamped score is
`k * (q - 2*d) - 2*d`. If `q > 2*d`, making the line longer eventually exceeds any finite stage
threshold. Penalty tuning must consider the maximum attainable cell contribution.

### Gameplay questions and risks

| Issue | Consequence | Decision or mitigation to consider |
|---|---|---|
| Non-monotonic expansion | Planting can reduce progression and clearing can improve it | Decide whether score must increase when healthy vegetation is added; negative cell penalties conflict with that goal |
| Grid alignment | Players are rewarded for invisible cell boundaries | Keep the grid primarily as a cache; consider measuring coverage/shape independently of cell activation |
| Monoculture and early-plant spam | Enough copies of any positive-weight starter plant can eventually unlock every stage | Decide whether size alone is intentional or later discoveries need a separate habitat-quality condition |
| Thin bridges | Connecting two patches combines their progress; a distant seedling may inherit an advanced stage | Distinguish shared grove progress from local eligibility for conversion and sniffer discoveries |
| No actual expansion | Highly weighted mature trees packed into a small space can substitute for biome growth | Decide whether stages also require a minimum genuinely restored footprint |
| Tree and coverage semantics | Root-only counting may ignore restored canopy area; block counting can inflate scores | Separate one-per-plant value from deduplicated coverage, and define valid mature trees |
| Eligible-ground manipulation | Replacing penalized soil with stone or water might remove a penalty without adding nature | Define a stable coverage denominator and intentional treatment of paths, ponds and buildings |
| Harvest and growth cycles | A working orchard or field can repeatedly lose its stage | Decide which permanent vegetation qualifies; separate plant presence from fruit/crop ripeness |
| Threshold oscillation | Small changes can repeatedly convert biomes or trigger discoveries | Consider different entry/exit thresholds and a stability interval; do not repeat first-discovery rewards |
| Splits and historical progress | Clearing a bridge may duplicate or erase unlocks depending on how history is copied | Define current ecological stage, permanent discovery history and first-time rewards separately |
| Biome side effects | Weather, freezing and spawning behavior can change with conversion | Specify the ancient biome's environment, vertical band and treatment of special source biomes |
| Existing plantings and moves | Old gardens may be missed; moving the same plants may repeatedly grant rewards | Discover eligible plantings on load and define whether restoration rewards are repeatable |

The current-stage/permanent-discovery distinction should also specify what happens when two
players connect groves. Ownership restrictions are not assumed, but accidental changes to another
player's biome are a multiplayer design consideration.

### Optimization and consistency

- **Local scores are cheap; graph edits may not be.** Updating a cached plant count or exposed-edge
  count only touches a bounded neighborhood. Detecting a split can require visiting the affected
  component: worst-case work grows with its number of cells. Addition-only union structures do
  not solve removal. Avoid rebuilding the whole grove on every ordinary plant change.
- **Batch changes under a work budget.** Tree growth, explosions and bulk edits can affect many
  positions. Deduplicate dirty cells and process graph rebuilds over multiple ticks when needed.
  Define how sniffer queries behave while their component is being reconciled.
- **Cache invalidation must cover all changes.** Player planting/breaking alone misses natural
  growth, environmental destruction, commands and other mods. Prefer relevant hooks plus bounded
  reconciliation, with narrowly scoped additional hooks where required. Scanning everything every
  tick defeats the cache; scanning an area only once risks permanently stale scores.
- **Do not force-load connected terrain.** Retain unloaded-cell summaries. Unloaded means unknown
  current world state, not empty ground. A distant score update must not synchronously load an
  entire restored forest.
- **Separate scoring from biome writes.** Apply only actual conversion changes and batch client
  updates by chunk. Stage 2 becoming stage 3 need not rewrite the same biome ID throughout the
  component. Repeated score updates should not repeatedly resend unchanged biomes.
- **Persist recoverable data.** Save plant-type counts/coverage and data versions, rather than only
  final scores. Weight changes can then be recalculated from summaries. Counting-rule changes need
  a defined migration or reconciliation path. Keep the index sparse and remove obsolete entries.
- **Make world state and saved summaries converge.** Define restart behavior for queued changes,
  topology rebuilds and partially completed conversion. If reversal is selected, retain original
  biome identities for changed positions; one replacement biome cannot recover mixed originals.

Minecraft 26.3's local sources (`QuartPos`, `FillBiomeCommand` and `LevelChunkSection`) confirm a
four-block biome sampling lattice and a separate save/client-notification path for biome changes.
Aligning measurement cells with that lattice is convenient but does not resolve scoring bias.
Negative world coordinates and cross-chunk plants need explicit handling.

[Fabric's event documentation](https://docs.fabricmc.net/develop/events/) notes that not every
operation has an existing API hook. The implementation must check actual event coverage rather
than assume there is one callback for every relevant vegetation change.

### Recommended decisions before implementation

1. Establish whether adding healthy ancient vegetation must never lower progression.
2. Decide whether pure size can unlock everything, or whether footprint/quality are also required.
3. Separate component-wide progress from the local habitat needed for conversion and discoveries.
4. Define ground coverage, tree identity, maturity and vertical eligibility.
5. Choose stage downgrade/reversal behavior, discovery persistence and repeatable reward rules.
6. Define saved summaries, unloaded-state behavior and a bounded graph-update/reconciliation model.

One direction worth evaluating is a nonnegative weighted progress score with local habitat
eligibility handled separately. It avoids some negative-score surprises, but still needs explicit
footprint/shape rules if thin strips must be excluded. No replacement formula has been adopted.

### Follow-up: positive cells, diminishing returns and surface geometry

The user selected positive-score adjacency and a 10% stage downgrade margin, accepted the
optimization/cache recommendations, and proposed per-type diminishing returns and a surface-based
cell model. The distinctions below are analysis of those ideas, not additional agreed restrictions.

#### Positive cells and the boundary penalty

Graph membership now requires `q(i) > 0`. Negative cells no longer subtract from a component or
connect patches. However, adding a new cell sharing `k` edges changes the perimeter by `4 - 2*k`.
If the cell attaches to one existing component without also merging others:

```text
score_change = q(new_cell) - d * (4 - 2*k)
```

For `k = 1`, a positive `q = 1` with `d = 1` still lowers the unclamped score by 1. Positive-cell
membership fixes negative-cell membership but not all decreases caused by perimeter growth.

The proposed `2*d` bound must apply to the total per-cell contribution, not each plant's weight.
Many individually bounded plants can otherwise exceed it. With `q(cell) <= 2*d`, any straight
one-cell-wide line has nonpositive score under the current perimeter formula. At maximum density:

| Shape in cells | Raw score when each cell contributes `2*d` |
|---|---|
| Any straight one-cell-wide line | `-2*d` |
| `2 × 2` square | `0` |
| `3 × 2` rectangle | `2*d` |
| `3 × 3` square | `6*d` |

This establishes a compact-size floor and can make small gardens contribute no stage score.
For `4 × 4` block cells, even a full `8 × 8` block square scores zero. The same `2*d` boundary also
means single-edge extensions cannot increase score until they have more support. It is a real
tradeoff, not something fixed by rescaling thresholds alone.

Narrow links between distant groves are treated as a lower-priority edge case for now; no elaborate
anti-bridge subsystem is selected. Shared stages across a connected positive patch can be accepted
as a rule, provided merge/split bookkeeping remains correct. The user considers deliberate long
connections unusual enough not to make this a central design constraint.

#### Diminishing returns by plant type

Using `w / quantity` as the total contribution would decrease score when more plants of that type
are added. Alternatives that increase while granting smaller marginal benefits include:

```text
type_value(q) = w * sqrt(q)                      # simple candidate
type_value(q) = w * (1 + 1/2 + ... + 1/q)        # reciprocal marginal gains
type_value(0) = 0
```

The square-root version gives quantities `1, 4, 9` the contributions `w, 2*w, 3*w`. These formulas
encourage variety while preserving a positive benefit from additional plants. Neither function is
selected. A bounded saturation function is another option if per-type contribution needs a ceiling.

Per-cell evaluation rewards local mixtures, but spreading identical plants between cells restarts
their diminishing returns. **Grove-wide evaluation was selected on 2026-12-04.** It avoids that
reset but needs aggregated per-type counts and a separate local eligibility calculation. The plant
contribution alone remains unbounded for square-root and harmonic curves; whether the complete
score keeps increasing also depends on penalty scaling, as discussed in the latest follow-up.

#### Surface-following cells

Earlier representation: keep a fixed `n × n` X/Z footprint, with one selected ground height
`h(x,z)` per column. This single-layer restriction is superseded by the user's stacked-habitat
decision below. Each separate surface patch follows hills and terraces rather than occupying a
flat horizontal slice. Plant values are assigned through roots/bases; leaves are not extra ground
layers.

The selected surface should exclude canopy height. Neighboring cells can compare ground heights
along their shared edge rather than their average elevation if excessive cliff connections need
to be rejected. Surface selection can be cached and invalidated by relevant terrain edits.

The earlier outdoor-only first-scope suggestion is superseded: stacked planted surface layers
should be supported as independent habitats. Coverage, ponds, paths, overhangs, habitat conditions
and the vertical biome-conversion band remain open. The subsequent height-limit proposal is
recorded in the next follow-up.

#### Stage hysteresis

Selected rule:

```text
enter stage s: score >= T(s)
retain stage s: score >= 0.9 * T(s)
downgrade stage s: score < 0.9 * T(s)
```

For threshold 100, a stage is entered at 100 and kept at 90 or above. After downgrading, promotion
again needs 100. A large drop can cross several stages. Stage must be saved because scores within
the margin do not uniquely identify it. The margin applies to each stage's full entry threshold,
not to the gap from the preceding stage. It reduces threshold oscillation but does not prevent
all expansion-related decreases, topology churn or repeated discovery rewards by itself.

## 13. Algorithm follow-up: 2026-12-04

### Current decisions

- Use the 10% downgrade margin to tolerate small scoring fluctuations; verify its adequacy in
  simulations rather than require every placement to increase the perimeter-adjusted total.
- Compare candidate formulas against realistic layouts before choosing coefficients and caps.
- Calculate diminishing returns per plant type across the entire connected grove.
- Accept shared progression across connected positive patches, including unusual long links.
- Use `3 × 3` surface cells with a proposed local height limit of 2 or 3 blocks as a simulation
  baseline. The precise surface/height rule still needs specification.

### Response curve and caching

Square root is the recommended first candidate:

```text
plant_value(grove) = sum(w(t) * sqrt(total_count(grove, t)) for each type t)
```

The earlier reciprocal series is harmonic, not factorial. Literal factorial `q!` amplifies
duplicates; `1/q!` as a total decreases when plants are added. Cumulative reciprocal-factorial
gains would increase but quickly saturate: `sum(1/k!, k=1..q)` approaches approximately 1.7183.

Square-root evaluation needs no quantity-sized loop. Harmonic values are also cheap if cached or
incrementally maintained, so graph maintenance and reconciliation are more important optimization
targets. The response curve should be chosen for gameplay. Square root is simpler and continues
to reward expansion more strongly than harmonic or reciprocal-factorial gains. Its selection
remains a recommendation pending simulation.

Maintain raw per-type counts per cell and aggregated counts per component. A quantity change can
update only the affected type's contribution:

```text
delta = w(t) * (sqrt(new_count) - sqrt(old_count))
```

Merge counts before applying the response curve. Adding the two groves' existing nonlinear scores
would be incorrect; splits likewise need counts for each resulting component. Local cell
eligibility must not depend circularly on a grove score that itself requires known membership.

### Revisit penalty scaling

Do not substitute a grove-wide square root into the earlier formula without reviewing penalties.
At fixed planting density, counts and empty-ground positions both scale with area, but square-root
plant value grows with the square root of area. A raw empty-ground penalty eventually dominates.
Harmonic plant value grows even more slowly and can also be overwhelmed by a compact perimeter.

An illustrative calculation with `3 × 3` cells, five flowers and four empty positions per cell,
`w=5`, `c=0.1`, `d=0.5`, and square groves produced scores of approximately 35.9, 51.8, 23.6 and 0
for sides of 5, 10, 20 and 30 cells. More of the same-density habitat eventually lowered the score.

Simulations should compare coverage/shape ratios or penalties normalized to the scale of the
plant score. No normalized replacement or new coefficient set is selected. A 10% margin tolerates
small fluctuations but cannot correct a score that systematically falls as the grove expands.
The earlier `2*d` per-cell bound also needs reconsideration because nonlinear grove value is no
longer a sum of independent per-cell stage contributions.

### Surface continuity

Proposed interpretation of the height limit:

- Check the range of selected ground heights within each `3 × 3` cell.
- Check local ground-height continuity along a shared border when connecting cells.
- Do not impose a 2–3-block limit on the entire grove: a gradual hillside can rise much farther.
- Use root/soil surface heights, not tree tops, in these checks.

A local height limit separates sufficiently distant surface patches; it is not an outdoor-only
test. The user selected independent stacked habitats rather than discarding all but one surface
layer. A flat planted platform or cave floor can form its own habitat if it satisfies the eventual
planting conditions; horizontal overlap alone must never combine its counts with another floor.

#### Independent stacked habitats: selected behavior

- An X/Z tile can hold several surface patches, each with its own surface-height samples.
- Use a layer/patch identity in addition to horizontal tile coordinates; fixed world-height bands
  are not required and could unnecessarily split gradual slopes.
- Assign each plant to exactly one patch through its base/root position, including its Y coordinate.
- Connect neighboring patches only through valid local surface continuity under the selected
  height rule. A large vertical gap with no surface connection keeps habitats independent.
- Keep per-grove species counts, scores, saved stages and discovery state separate.
- Query the patch at a sniffer's ground position, not every patch in its X/Z column.
- Convert a bounded three-dimensional region for each habitat. Vertically overlapping conversion
  bands need a consistent ownership/overlap rule so one habitat cannot overwrite another's
  unconverted space. Account for the biome lattice when choosing vertical separation and extent.

Two stacked habitats use the same registered ancient biome ID where converted; "separate biomes"
means separate restored regions and independent progression, not a new registry entry per grove.
Whether a deliberately planted ramp connecting floors merges them follows the surface-connectivity
design and remains to be specified. Vertical separation alone should not be confused with a
global height limit that prevents a single grove growing along an ordinary hillside.

The scoring grid need not match biome storage. In the project's 26.3 baseline, `3 × 3` scoring cells
do not align with the four-block biome lattice; conversion must resolve overlaps consistently
without neighboring cells alternately writing conflicting biome values. This is another simulation
and core implementation case, not a reason to reject the proposed grid size.

### Core proposal acceptance

The user accepted the remaining core recommendations on 2026-12-04. The authoritative summary is
under [Selected core rules](#selected-core-rules). In particular, stage-0 biome reversal and retention
of recovered life are decided; they are no longer open gameplay questions. Simulation should now
select candidate expressions and tuning values. Surface connectivity and conversion geometry can
be developed as technical proposals under the agreed behavior. Stage-specific content remains
deferred to its minor version. Acceptance of the plan does not itself start gameplay implementation.

## 14. Surface-footprint model and second simulation

The user accepted separating storage-grid boundaries from habitat measurement. This supersedes
whole-cell positive eligibility, whole-cell empty-ground area and cell-edge perimeter for scoring.

- Store per-layer surface samples in cache tiles, while moving local windows qualify ground.
- Calculate connected habitat, deduplicated coverage, perimeter and root counts from the actual
  qualifying surface footprint. Neighborhood values are never summed as independent rewards.
- Keep updates local to changed roots/coverage and their neighboring sampling windows.
- Require translation invariance across cache offsets, including tree coverage crossing tiles.
- Keep 10% as the selected margin. The 12% comparison remains diagnostic; the final selection
  retains 10% alongside the softer shape factor.

The [surface-footprint simulation](ancient-nature-surface-simulation.md) reruns the 27 scenarios,
checks 45 representative translations, and tries 60 positive extensions per formula. It also checks
cache sizes 3/4/5, shifted cache origins, negative coordinates, stacked surfaces, gradual slopes,
root deduplication, bridge splits/merges and cached edits against full recalculation.

Observed in this model:

- All representative translations retain identical counts, scores and stages; the nine flower
  garden offsets all count 64 roots, rather than losing edge plants.
- The earlier extension drops the strong-shape score by about 2.44%, compared with 11.96% in the
  fixed-cell model. The soft-shape version drops by about 1.22%.
- Across the 60 extension cases, the strong-shape candidate still has two drops above 10% and
  one above 12%; its worst drop is about 12.35%. The soft-shape candidate's worst drop is about
  6.78%, with no cases above either margin. These samples are not a guarantee for every layout.
- A stable species edit in 9,216 ground positions checks nine nearby positions without traversing
  the graph. Topology changes still trigger a full active-graph rebuild in this harness; production
  needs affected-component updates and a work budget.

The geometry change solves alignment sensitivity for the checked cases. The softer shape factor
and 10% margin are now selected; numerical tuning does not demonstrate Minecraft engine performance.
Tree recognition, terrain mutations,
chunk lifecycle, saved-state recovery, biome overlap/reversal and client synchronization remain
integration work. The model's surface and coverage rules remain explicit test assumptions.

## 15. 0.6.0 implementation

The [core guide](ancient-grove-core.md) specifies the implemented surface recognition, terrain
invalidation, per-tick budgets, configuration, save format and native biome-palette ownership.
It supersedes earlier open implementation questions for the torchflower/pitcher core.

The Java implementation uses moving `3 × 3` windows, a local height limit of 3, grove-wide
square-root species counts, the softer shape factor and the selected 10% retention margin.
Samples are cached by ground block position and roots indexed by chunk and column; there is no
gameplay tile boundary or mandatory `3 × 3` storage tile. Matching Python/Java scores and shifted
layouts are checked by GameTests. This preserves the agreed separation between caching and
habitat measurement without adding another tile index for the initial two plant species.

New stage content remains outside this release. Existing crops and adult plants count as one
root of their species at every age; separate maturity, fruit and tree-canopy rules belong to the
releases that introduce those plants.
