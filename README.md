# Deep Space

A NeoForge 1.21.1 mod: seamless space for Minecraft.

- **Planets are spheres.** The Overworld, the Moon and Mars are wrapped onto globes. Longitude loops, and walking over a pole brings you down the other side. Terrain noise is sampled on the sphere, so the seam and the poles match by construction.
- **Seamless space.** Climb above the edge of the atmosphere and you are in space, at the same point of the globe. Your velocity and the planet's spin come with you, and there is no loading screen. Ships (Sable sub-levels), players and mobs all move across.
- **A real-scale solar system.** Space is cut into sectors of 1 000 000 × 1 000 000 blocks, so physics stays precise. Planets sit at their real distances (1 block ≈ 38 m), and the Sun is a real body with its own gravity.
- **Asteroids** are Sable sub-levels, built from the seed when a player first comes near.
- **Local day and night.** Planets turn and the Sun stands still. Time of day, mob spawning and burning, beds, phantoms and villager schedules all follow the local sun.
- **The sky** shows the real Sun, Moon and Mars, with phases and eclipses. Your planet is drawn as a globe from orbit and as a curved horizon from high up.
- **A loading screen** shows the solar system being made.
- **Far terrain for Distant Horizons**, sampled straight from the planets' terrain functions, the way [Instant Horizons](https://github.com/thepwnshop/instant-horizons) does it for vanilla worlds. See below.

## Far terrain (Distant Horizons)

On each planet, Deep Space replaces Distant Horizons' world generator with its own (`dev.dead4w.deepspace.dh`). It generates no chunks.

- **Ground height:**
  - On the Moon and Mars it is read from their height field, one call per column.
  - On Earth it starts from the climate's depth and is then pinned down to the block on the router's `finalDensity`.
  - It is sampled on a grid of at most 33×33 points per DH section and upsampled.
- **Biome:** taken from the planet's biome source at the surface.
- **Columns:** each one gets the biome's surface blocks, bare rock on steep slopes and water up to sea level, with ice where it freezes. Wooded biomes also get statistical tree canopies.
- **DH detail levels:** sections are asked for directly at levels 0 to 12, so far sections cost no more than near ones.
- **Refinement:** when you travel somewhere, DH replaces this data with the real chunks.

DH bends its terrain by the Earth's curvature divided by a ratio. Deep Space sets the ratio to each planet's own size (Overworld ≈ 38, Mars ≈ 76, Moon ≈ 153), so the far terrain curves the way the planet does.

`/deepspace lod <radius>` compares the LOD ground with chunks already generated around you and times the sampling.

## Commands (operators)

- `/deepspace planet seam`: heights on both sides of the seam and the pole.
- `/deepspace planet air`: air by height, and gravity in space.
- `/deepspace planet map <step>`: an ASCII height map around you.
- `/deepspace planet sun`: local time of day by place.
- `/deepspace planet asteroids [make]`: asteroids near you; `make` builds the nearest one now.
- `/deepspace lod <radius>`: LOD accuracy and speed.

## For other mods

`dev.dead4w.deepspace.api.DeepSpaceHooks`:
- **Extra gravity sources**, such as artificial gravity generators.
- **Asteroid ores.** Iron and ice are built in; others are added with a weight.

## Requirements

- NeoForge 21.1.x (Minecraft 1.21.1)
- [Sable](https://modrinth.com/mod/sable) 2.0.4+
- [Distant Horizons](https://modrinth.com/mod/distanthorizons) 3.4+

## Building

```
./gradlew build
```

Each push to `main` builds a release on GitHub (`deep_space.jar` and `deep_space-<version>.jar`).

## License

MIT
