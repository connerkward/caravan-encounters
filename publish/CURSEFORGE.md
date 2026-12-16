---
made_by: "Conner Ward via Opus 5.5 2026"
---

# Modrinth listing: Caravan Encounters

## Project
- Title: Caravan Encounters
- Slug: `caravan-encounters`
- Summary: Ambushes, wandering traders, patrols and rescues on the roads between villages. A server-side add-on for Caravan Roads; specs are plain datapack JSON.
- Categories: mobs, adventure
- Environment: client unsupported, server required
- License: MIT
- Source and issues: https://github.com/connerkward/caravan-encounters

## Description (markdown body)

The road between two villages should not always be empty.

**Caravan Encounters** places small scripted events along the roads that **Caravan Roads** maps. Walk or ride a long road and you may meet a pillager band waiting at the verge, a wandering trader with his llamas, an iron golem on patrol, a wolf pack, or a zombie villager someone has to rescue. Some stretches stay quiet on purpose.

## Features
- **Thirty-nine ready-made encounters** across ambushes, traders, patrols, wildlife and rescues, with biome rules (husks in deserts, strays in the cold, drowned in wet country).
- **Fair by design.** Events arm on the middle of a long road, never near a village, with cooldowns per road, village and player, and a cap on how many run at once.
- **Your own encounters.** Each one is a small JSON file in a datapack (`data/<namespace>/encounters/`): mobs, counts, gear, effects, biomes and weight. Reload with `/reload`.
- **Tunable.** One config file sets spacing, trigger distance, cooldowns and how often each kind of event rolls.
- **Commands** for operators: `/tradewind_caravan_encounters status`, `list`, `fire`, `arm` and more.

## Requirements
- Minecraft 1.21.1, NeoForge
- [Caravan Roads](https://modrinth.com/mod/caravan-roads) (which needs Country Roads)
- Server side only: players do not need to install it.

## Good to know
- Vanilla mobs only. It never changes how vanilla mobs behave outside its own events.
- Extra encounters can also be dropped into `config/caravanencounters_extra.json`.
