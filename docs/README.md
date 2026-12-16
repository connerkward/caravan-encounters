# Caravan Encounters

Stamp: **Sonnet · Claude Code · local**

Road encounters mod, on **NeoForge 1.21.1 / Java 21** (0.2.0, MM-67; 0.1.0 was Forge
1.20.1). Build: `(cd ../caravan-roads && ./gw apiJar) && ./gw build` → `build/libs/tradewind_caravan_encounters-1.21.1-neoforge-<ver>.jar`.
Arms scripted
roadside encounters (ambush, merchant, patrol, wildlife, rescue, and the vanilla "nothing" roll)
along road edges, keyed off arc-length windows off road paths.
**Server-side only.**

## Phase status

- **Phase 1 — engine core.** `engine/`, `archetype/`, `spec/` — encounter lifecycle, trigger
  windows, spawn/cooldown/concurrency rules, the 41-entry spec corpus. Runs against either graph
  source below. Done.
- **Phase 2 — graph seam.** `graph/` (`GraphSource`, `EdgeInfo`, `NodeInfo`, `PathReadyListener`) —
  the interface the engine reads edges/nodes/geometry through, plus a `MockGraphProvider` for
  testing without the fork. Done.
- **Phase 3 — fork adapter.** `fork/` (`ForkGraphSource`, `ForkIntegration`) — implements the Phase
  2 seam against the Country Roads Caravan Fork's real road-graph API
  (`country-roads-fork/.../caravan/api/`), and registers this mod's `RoadAddon` with it so fresh
  captures and backfills arm encounters. Adapter code compiles against the fork API and is
  inert-when-absent (see below); full runtime acceptance against a live fork graph is blocked on
  the fork's own Phase 2 implementation landing (tracked in `country-roads-fork/docs/DECISIONS.md`).

See `decisions.md` for the Phase-2 config/coexistence considerations (Recruits bandit
substitution, Chronicle Caravans/Zeorez suppression, and the schema-fidelity corrections vs. the
wiki analysis).

## 1.21.1 port notes (0.2.0)

- Same engine, same config keys (`config/caravanencounters.json`); new keys `armedExpiryTicks`,
  `firstContractLandSpec`, `firstContractSeaSpec`.
- The corpus SNBT is written in the 1.20.1 style. `archetype/LegacyEntityNbt` runs each spec's SNBT once
  through Mojang's entity DataFixer (1.20.1 data version 3465 → running version), so `HandItems` with
  `tag:{Enchantments:...}`, `ActiveEffects`, `Attributes` and villager `Offers` load as 1.21 components. Live check:
  `flame_skeletons` spawned a bow with `"minecraft:enchantments": {"minecraft:flame": 1}`.
- Like vanilla `/summon`, `finalizeSpawn` now runs only for groups with no SNBT, so default gear no longer
  overwrites a spec's `HandItems`.
- Inert-when-absent: the code that hands our `RoadAddon` to caravan-roads moved to `caravanroads/CaravanRoadsBridge`.
  Left in `CaravanRoadsIntegration`, the verifier loaded `RoadAddon` and the server crashed at startup without
  caravan-roads. Presence is now checked on modid `caravanroads` (it provides the API), not `countryroads`.
- Edge ids in commands are quoted strings: real ids look like `"cr:-197568495626|cr:55834574829"`.

## Spec format additions (scene specs)

All optional; default specs never use them. `armedOnly: true` keeps a spec out of the ambient roll (it fires
only when armed for a player or by `/ce fire`). `place`: a list of `{"block": "<blockstate>", "offset": [x,y,z]}`
placed around the scene origin (the first free block above ground, or above the water surface at sea, so `y=-1`
replaces the top water block; only air, water and other replaceable blocks are overwritten; never in unloaded
chunks). `crate`: one container `{"block", "offset", "name", "lootTable"}`. `commands`: server commands run at the
scene (`{x} {y} {z} {dim} {player}` placeholders; a command whose mod is absent is skipped and logged).
`familyRaiders`: `[{"family", "vehicleNamespace", "requiresMod", "commands"}]` — when the armed player's ship family
matches and the mod is loaded, the raider commands run instead of the spec's own scene (MVP L5). A scene spec's
mobs spawn around the scene, which sits `spawnOffset` blocks off the road. Placed blocks stay after the encounter.

## First-contract encounters (MVP L5, L6, L14, L16)

- `encounters/first_contract_land.json` (L14 = A): a broken wagon on the verge, one wheel missing, a
  "Salvage Crate" barrel (`loot_table/chests/salvage_crate.json`, no money in it) and 3 pillagers.
- `encounters/first_contract_sea.json` (L5, L6 = A): if the player sails Small Ships and `searaids_ss` is loaded,
  `searaids_ss force <player> 1`; else a squall on the one 512-block cell
  (`atmospherics weather squall 600 0`, radius 0) plus a drifting hulk, a salvage crate and 3 drowned.
- Armed for one player at 40% of a contract edge (or at a position); fires when that player comes within
  `triggerRadius`, ignoring ambient cooldowns; lapses after `armedExpiryTicks`. Persisted across restarts.
- Entry point: `io.github.connerkward.caravanencounters.api.CaravanEncountersApi`
  (`armFirstContract(player, "ROAD"|"WATER", edgeId, family)`, `armFirstContractAt(player, kind, pos, family)`,
  `disarm(player)`, `isActive()`), or the command
  `/ce firstcontract <player> land|sea (edge "<edgeId>" | at <x y z>) [family]`.
  Debug: `/ce arms`, `/ce disarm <player>`, `/ce firearmed <player>`, `/ce armfor <player> (edge "<id>" <fraction> | at <pos>) <spec>`, `/ce windows`.

## How it maps to the fork API

The engine never imports anything under `country-roads-fork/.../caravan/api/` directly — only
`graph.GraphSource`. `fork.ForkGraphSource` is the one class that bridges the two:

| `GraphSource` (this mod's seam) | Fork API it reads |
|---|---|
| `edges()` / `edge(id)` | `CaravanCore.graph(level).edges()` → `GraphEdge` |
| `nodes()` | `CaravanCore.graph(level).nodes()` → `GraphNode` |
| `pointAt(edgeId, dist)` | `CaravanCore.paths(level).pointAt(...)` |
| `subpath(edgeId, from, to)` | `CaravanCore.paths(level).subpath(...)` |
| `biomeAt(level, edgeId, dist)` | `CaravanCore.paths(level).biomeSpan(edgeId)`, walked to the arc-length offset |
| `setPathReadyListener(listener)` | fired via this mod's `RoadAddon.onPathReady`, registered through `RoadAddons.registerAddon(...)` |

`fork.ForkIntegration.tryCreate(server, listener)` is the one entry point the mod-main calls at
server start. It is **inert when the fork is absent**: it returns `null` (after one log line)
instead of throwing, and does so by construction — no field or method signature on
`ForkIntegration` itself names a fork-API type, so the class loads and verifies cleanly even with
`country-roads-fork` off the classpath. Full mechanism is documented in the class's own javadoc.

## Enabling the mock provider

For Phase 1–2 testing without the fork mod present, set in `config/caravanencounters.json`:

```json
{ "mockProvider": true }
```

This drives the engine off `graph.MockGraphProvider` (synthetic edges) instead of
`fork.ForkGraphSource`, so the encounter lifecycle, triggers, and spawn rules can be exercised
end-to-end on a server that doesn't have `country-roads-fork` installed.

## Server-side only

This mod has no client-side behavior — no client config screen, no renderer, no client packets.
It only reads the Country Roads road graph on the server and spawns vanilla-side entities/effects.
Safe to run with a vanilla client, or omit entirely from client-only installs.
