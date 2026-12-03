# Worlds Rekindled

A vanilla+ Fabric mod that gives recent Minecraft updates (starting with the Pale Garden)
meaningful rewards: new items, ingredients and mechanics that fit the base game.

**0.6.0 — Ancient Grove core** begins the peaceful ancient-nature expansion. Cultivate the sniffer's
torchflowers and pitcher plants to restore a real Ancient Grove biome. Connected plantings share
progress; separated layers grow independently. This release adds the progression foundation;
new discoveries, creatures and farming rewards follow in later versions.

The complete Pale Garden beta is also included: discover the Pale Ruin, wake the Elderwood,
and bring home masks, Sentries, building materials and trophies.

- Minecraft: 26.3 (Java Edition)
- Loader: Fabric Loader 0.19.5 + Fabric API
- Java: 25

- Languages: English, Russian, German, French, Spanish, Italian

What each version added is in [CHANGELOG.md](CHANGELOG.md).
Grove rules, server configuration and playtesting instructions are in the
[Ancient Grove core guide](docs/ancient-grove-core.md).

The internal mod ID and content namespace remain `vanillareforged` for compatibility with
existing worlds. The downloadable JAR is named `worlds-rekindled-<version>.jar`.

## Development

```bash
./gradlew build        # compile and package -> build/libs/
./gradlew runClient    # launch a dev Minecraft client with the mod
./gradlew runServer    # launch a dev dedicated server (asks you to accept the EULA in run/eula.txt)
./gradlew runGameTest  # run the GameTests in src/gametest (also part of build)
./gradlew genSources   # decompile Minecraft so you can read its code in the IDE
./gradlew vscode       # regenerate VS Code launch configurations
```

The Elderwood's model and textures are generated from one spec, so their boxes and UVs
always agree. After changing the spec, regenerate both (plain Python 3, no dependencies):

```bash
python3 tools/elderwood_model.py
```

The inventory icons for the mask, eye, lenses, smithing template, spawn eggs and explorer map
are hand-authored 16×16 pixel grids in `tools/item_textures.py`. After editing their grids or palettes:

```bash
python3 tools/item_textures.py
```

The map marker and Elderwood painting are authored in `tools/detail_textures.py`. After editing
their artwork, regenerate them:

```bash
python3 tools/detail_textures.py
```

The Pale Ruin's structure templates and worldgen files are generated too, from
`tools/pale_ruin.py`. After changing it, regenerate them and let the GameTests check that the Ruin
still assembles:

```bash
python3 tools/pale_ruin.py
./gradlew runGameTest
```

## Releases

The [CurseForge listing kit](docs/publishing/curseforge/README.md) contains the player-facing
description, project fields and avatar. Regenerate the pixel-art avatar and embedded mod icon
with `python3 tools/mod_icon.py`.

Pushing a version tag that matches `version` in `gradle.properties` (e.g. `v0.6.0`) builds the mod,
runs its GameTests and publishes the jar as a GitHub Release, with that version's section of the
changelog as its notes. Versions before 1.0 are published as beta prereleases. Tag the merged
release commit on `main`:

```bash
git tag -a v0.6.0 -m "Worlds Rekindled 0.6.0 - Ancient Grove core"
git push origin v0.6.0
```

## License

MIT, see [LICENSE](LICENSE).
