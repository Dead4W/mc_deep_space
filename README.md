# Deep Space

A NeoForge 1.21.1 mod: seamless space for Minecraft.

| | |
|---|---|
| ![The Earth from orbit at dusk, its air glowing blue at the rim, the Sun beside it](docs/screenshots/deep_space_1.jpg) | ![Night over the sea: 3D clouds lit faintly, the Moon and stars between them](docs/screenshots/deep_space_2.jpg) |
| *The Earth from orbit, the Sun beside it* | *Night clouds over the sea, the Moon between them* |
| ![High over the curved Earth at night, cloud towers on the horizon](docs/screenshots/deep_space_3.jpg) | ![The night sky from space: the Moon's crescent and the stars](docs/screenshots/deep_space_4.jpg) |
| *Cloud towers over the curved horizon, from high up* | *The Moon's crescent among the stars* |

- **Planets are spheres.** The Overworld, the Moon and Mars are wrapped onto globes. Longitude loops, and walking over a pole brings you down the other side. Near an edge the server keeps chunks on both sides loaded. The client projects the same chunk updates and tracked entities across the edge, reflecting the Z axis at the poles. Standard block edits and collisions use the loaded source chunk. Mods that access raw chunks directly can bypass this mapping.
- **Seamless space.** At y 3 000 you enter an empty orbital layer with the same coordinates and gravity. The planet mesh shows the ground below without loading surface chunks along the flight path. Descend below y 2 984 to return to the surface world. Climb to y 30 000 × the planet's gravity in g (the Earth 30 000, Mars ≈ 11 400, the Moon ≈ 5 000; the air runs out a few thousand blocks up) and you are in space, above the same point of the globe. You come out a little higher (1.2 × that height), and coming down you land at 0.8 × it, so a crossing is never undone at once. Ships keep their speed in blocks per second and their angular speed. Both velocity vectors turn with the hull. Free entities use the map scale and the planet’s rotation. There is no loading screen. Ships (Sable sub-levels), players and mobs all move across.
- **A real solar system, at real scale.** 1 block ≈ 38 m, and every distance is the real one, as is the size of the Sun (695 700 km). The planets' maps are real size too (the Earth's x runs within ±524 288, so Sable stays precise), but in space each planet is 3 times bigger: its map is its globe scaled down 3 times, so a block of the map is 3 blocks of space, and from a height over the map the planet looks as from 3 times that height over its globe. Speeds are scaled the same way when you cross. Gravity is the real one: 1 g, the Moon 0.165 g, Mars 0.38 g.
- **Real orbits, on the game's clock.** A day is 24 000 ticks and day 0 is J2000. The Earth and Mars go round the Sun on their Kepler orbits (a year is 365.25 game days). The Moon goes round the Earth once in 27.3 days, from the main terms of its theory, so it has phases and eclipses. With the bodies 3 times their size, eclipses come on every real date and on more dates besides, and last longer. The axes are tilted (the Earth's 23.4°), which gives seasons. The Moon always shows the Earth the same face.
- **Space in spheres of influence**, as in KSP. Near a body, space is that body's: the body stands still in it, and the others go round. Elsewhere, space is the Sun's. Each space is cut into sectors of 1 000 000 × 1 000 000 blocks, so physics stays precise. Crossing into another sphere keeps your position and your velocity as it was in the space you left, so you can always land.
- **Asteroids** lie in the Sun's space. They are Sable sub-levels, built from the seed when a player first comes near.
- **Local day and night.** Planets turn under the Sun. Time of day, mob spawning and burning, beds, phantoms and villager schedules all follow the local sun. Mean local time at x = 0 on the Earth is vanilla time.
- **The sky** shows the real Sun, Moon and Mars. Solar eclipses darken the sky and the light and show the corona. In a lunar eclipse the Moon turns copper in the Earth's shadow. Your planet is drawn as a globe from orbit and as a curved horizon from high up. The clouds are 3 000 blocks up and drift with the wind; they come from one cloud map of the whole planet (a cloudy equator, clear subtropics, storm tracks), so they look the same from the ground, from above and from space. They are 3D cumulus heaps with flat bases, lit by the sun (grey bases, bright tops, silver edges towards the sun), the small and far ones fainter; flying through, they open round anything in them and leave a wake that closes in a minute. From outside, the Earth has a blue air that glows at its rim, and Mars a thin pinkish haze. The stars are a real-looking sky: thousands, coloured by temperature, to magnitude 6 through air, and fainter ones and the Milky Way from space.
- **A loading screen** shows the solar system being made.
- **Spaceflight.** In survival, double-tap Jump to switch the jetpack on or off in space. Hold Jump to ascend or Sneak to descend. Q/E roll the view and Z toggles inertial dampeners. Creative flight keeps its usual double-tap control. With SE Core installed, the suit supplies the jetpack and consumes hydrogen and battery power.
- **Fast spectators.** In spectator mode each notch of the scroll wheel changes the flying speed by 25%, up to 200 (1000 times vanilla's top of 0.2). The server lets spectators and flying creative players move as fast as they like.
- **Far terrain for Distant Horizons**, sampled straight from the planets' terrain functions, the way [Instant Horizons](https://github.com/thepwnshop/instant-horizons) does it for vanilla worlds. See below.

## Single-player startup

When creating a world, the loading screen includes generation and the first region save for a square around spawn. Its radius defaults to the render distance plus one ring of neighbours, capped at 16 chunks. Set the JVM option `-Ddeep_space.spawnRadius=6` to reduce the radius or `-Ddeep_space.spawnRadius=0` to skip this extra work. Existing worlds and dedicated servers skip it. The spawn chunk game rule stays unchanged.

Distant Horizons uses its configured thread count from startup, keeps its own server health checks and writes its terrain cache during play. Fine planet tiles use one to four background workers.

## Far terrain (Distant Horizons)

Space sectors skip distant generation and network LOD requests. Chunky excludes them from its world selection and skips direct pre-generation requests. Ordinary player chunk loading and planet generation continue as usual.

On each planet, Deep Space replaces Distant Horizons' world generator with its own (`dev.dead4w.deepspace.dh`). It generates no chunks.

- **Ground height:**
  - On the Moon and Mars it is read from their height field, one call per column.
  - On Earth it starts from the climate's depth and is then pinned down to the block on the router's `finalDensity`.
  - It is sampled on a grid of at most 33×33 points per DH section and upsampled.
- **Biome:** taken from the planet's biome source at the surface.
- **Columns:** each one gets the biome's surface blocks, bare rock on steep slopes and water up to sea level, with ice where it freezes. Wooded biomes also get statistical tree canopies.
- **DH detail levels:** sections are asked for directly at levels 0 to 12, so far sections cost no more than near ones.
- **Refinement:** when you travel somewhere, DH replaces this data with the real chunks.
- **Across the seam:** DH sees longitude unwrapped, so crossing x = ±C/2 moves its LOD tree on without reloading it. Chunks near you are filed at their image on your side. Crossing a pole still reloads the LODs.

DH bends its terrain by the Earth's curvature divided by a ratio. Deep Space sets the ratio to each planet's own size (Overworld ≈ 38, Mars ≈ 72, Moon ≈ 140), so the far terrain curves the way the planet does.

`/deepspace lod <radius>` compares the LOD ground with chunks already generated around you and times the sampling.

## Commands (operators)

- `/deepspace planet seam`: heights on both sides of the seam and the pole.
- `/deepspace planet air`: air by height, and gravity in space.
- `/deepspace planet map <step>`: an ASCII height map around you.
- `/deepspace planet sun`: local time of day by place.
- `/deepspace planet bodies`: where the bodies are now: distances, the Moon's phase, the season, sizes.
- `/deepspace planet eclipse`: the eclipses of the next two years. Solar ones come with the place on the Earth where the shadow touches down.
- `/deepspace planet eclipse solar|lunar [lead]`: sets the clock to a game hour (or `lead` ticks) before the next total one. A player running it for a solar one is put where it is seen, looking at the sun.
- `/deepspace planet eclipse solar zenith`: the same, at the greatest moment of the total solar eclipse of the next ten years with the sun highest.
- `/deepspace planet asteroids [make]`: asteroids near you; `make` builds the nearest one now.
- `/deepspace lod <radius>`: LOD accuracy and speed.
- `/deepspace ships`: ships around you in space, in your sector and the next ones, and how you get each: from Sable, or drawn from across a sector edge.
- `/deepspace ships make <size>`: a test ship (a cube) where you stand.
- `/deepspace ships test`: self-test of the ship range (`space_ship_range` in `deep_space-common.toml`, 100 000 by default). No player is needed. `./gradlew runServer -PselfTest=ships` runs the test on a dedicated server and then stops.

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
