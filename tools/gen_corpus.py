#!/usr/bin/env python3
# Conner Ward via Opus 5.5 2026
"""Generates the default encounter corpus (our own design) into
src/main/resources/data/tradewind_caravan_encounters/encounters/.
first_contract_*.json are hand-written and left alone. Re-running is idempotent."""
import json, pathlib, glob, os

OUT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/data/tradewind_caravan_encounters/encounters"
WET = ["river","frozen_river","ocean","deep_ocean","cold_ocean","deep_cold_ocean","lukewarm_ocean",
       "deep_lukewarm_ocean","warm_ocean","deep_warm_ocean","frozen_ocean","deep_frozen_ocean"]
DRY = ["minecraft:" + b for b in WET]
COLD = ["minecraft:" + b for b in ["snowy_plains","ice_spikes","snowy_taiga","snowy_beach","grove","snowy_slopes","frozen_peaks","jagged_peaks"]]

def g(mob, lo, hi=None, nbt=None):
    return {"idOrTag": "minecraft:" + mob, "countMin": lo, "countMax": hi or lo, "nbt": [nbt] if nbt else []}

def item(i, extra=""):
    return '{id:"minecraft:%s",Count:1b%s}' % (i, extra)

def ench(name, lvl=1):
    return ',tag:{Enchantments:[{id:"minecraft:%s",lvl:%ds}]}' % (name, lvl)

def hands(main, off=None):
    return "{HandItems:[%s,%s]}" % (main, off or "{}")

def armor(boots=None, legs=None, chest=None, head=None):
    return "{ArmorItems:[%s,%s,%s,%s]}" % tuple(item(x) if x else "{}" for x in (boots, legs, chest, head))

def fx(name, amp, dur=1200):
    return '{Id:"minecraft:%s",Amplifier:%db,Duration:%d}' % (name, amp, dur)

def effects(*e):
    return "{ActiveEffects:[%s]}" % ",".join(e)

S = {}
def spec(name, kind, weight, groups, wl=None, bl=DRY):
    S[name] = {"eventType": kind, "weight": weight, "groups": groups,
               "biomeWhitelist": wl or [], "biomeBlacklist": bl if not wl else []}

# plain raiders and undead
spec("roadside_raiders", "AMBUSH", 4, [g("pillager", 2, 3)])
spec("highwaymen", "AMBUSH", 3, [g("vindicator", 1, 2), g("pillager", 1, 2)])
spec("night_shamblers", "AMBUSH", 4, [g("zombie", 3, 5)])
spec("bone_archers", "AMBUSH", 4, [g("skeleton", 2, 4, armor(head="leather_helmet"))])
spec("web_lurkers", "AMBUSH", 2, [g("cave_spider", 2, 4)])
spec("husk_gang", "AMBUSH", 2, [g("husk", 2, 4)], wl=["minecraft:desert"])
spec("frost_archers", "AMBUSH", 2, [g("stray", 2, 4)], wl=COLD)
spec("tide_wraiths", "AMBUSH", 2, [g("drowned", 2, 3, hands(item("trident")))], wl=["minecraft:river","minecraft:swamp","minecraft:mangrove_swamp"])
spec("grave_robbers", "AMBUSH", 4, [g("zombie", 2, 3, armor(head="carved_pumpkin")), g("skeleton", 1, 2, armor(head="carved_pumpkin")), g("zombie_villager", 1)])
spec("mixed_brigands", "AMBUSH", 3, [g("zombie", 1, 3), g("skeleton", 1, 3)])
# kitted zombies
spec("sword_zombies", "AMBUSH", 2, [g("zombie", 2, 3, hands(item("stone_sword", ench("knockback"))))])
spec("iron_zombies", "AMBUSH", 2, [g("zombie", 2, 3, hands(item("iron_sword")) [:-1] + "," + armor("iron_boots", None, "iron_chestplate")[1:])])
spec("farmhand_zombies", "AMBUSH", 1, [g("zombie", 2, 4, hands(item("iron_hoe")))])
spec("quarry_zombies", "AMBUSH", 1, [g("zombie", 2, 3, hands(item("stone_pickaxe")))])
spec("mail_zombies", "AMBUSH", 2, [g("zombie", 2, 3, armor("chainmail_boots","chainmail_leggings","chainmail_chestplate","chainmail_helmet"))])
spec("mail_skeletons", "AMBUSH", 2, [g("skeleton", 2, 3, armor("chainmail_boots","chainmail_leggings","chainmail_chestplate","chainmail_helmet"))])
spec("blade_skeletons", "AMBUSH", 1, [g("skeleton", 2, 3, hands(item("stone_sword")))])
spec("fire_archers", "AMBUSH", 1, [g("skeleton", 2, 3, hands(item("bow", ench("flame"))))])
spec("power_archers", "AMBUSH", 2, [g("skeleton", 2, 3, hands(item("bow", ench("power", 2))))])
spec("shove_archers", "AMBUSH", 2, [g("skeleton", 2, 3, hands(item("bow", ench("punch"))))])
# effects
spec("quick_zombies", "AMBUSH", 2, [g("zombie", 3, 4, effects(fx("speed", 1)))])
spec("quick_spiders", "AMBUSH", 2, [g("spider", 3, 4, effects(fx("speed", 1)))])
spec("hardened_zombies", "AMBUSH", 2, [g("zombie", 2, 3, effects(fx("resistance", 0)))])
spec("ghost_spiders", "AMBUSH", 1, [g("spider", 2, 3, effects(fx("invisibility", 0, 900)))])
spec("brute_spiders", "AMBUSH", 1, [g("spider", 2, 3, effects(fx("strength", 0)))])
spec("brewed_zombies", "AMBUSH", 2, [g("zombie", 3, 4, effects(fx("speed", 0), fx("regeneration", 0)))])
spec("rabid_wolves", "AMBUSH", 2, [g("wolf", 3, 4, '{Attributes:[{Name:"generic.attack_damage",Base:3.0d}]}')])
# casters and mixed
spec("pillager_warband", "AMBUSH", 1, [g("pillager", 1, 1, hands(item("crossbow"))), g("pillager", 2, 3)])
spec("hex_and_hounds", "AMBUSH", 1, [g("witch", 1), g("zombie", 2, 3)])
spec("fang_summoner", "AMBUSH", 1, [g("evoker", 1), g("vindicator", 1, 2)])
spec("trickster_raid", "AMBUSH", 1, [g("illusioner", 1), g("pillager", 2, 3)])
spec("lost_villager_pack", "AMBUSH", 5, [g("zombie_villager", 1), g("zombie", 3, 4)])
# peaceful
spec("trade_caravan", "MERCHANT", 4, [g("wandering_trader", 1), g("trader_llama", 2)])
spec("stranded_trader", "MERCHANT", 2, [g("wandering_trader", 1, 1, '{CustomName:"{\\"text\\":\\"Stranded Trader\\",\\"color\\":\\"gold\\"}",CustomNameVisible:1b}')])
spec("itinerant_healer", "MERCHANT", 2, [g("villager", 1, 1, '{VillagerData:{profession:"minecraft:cleric"}}')])
spec("road_watch", "PATROL", 4, [g("iron_golem", 1), g("villager", 2, 3)])
spec("golem_standoff", "PATROL", 5, [g("iron_golem", 1, 1, "{Health:25f}"), g("vindicator", 2)])
spec("wolf_pack", "WILDLIFE", 3, [g("wolf", 3, 5)])
S["quiet_road"] = {"eventType": "NONE", "weight": 10, "groups": [], "biomeWhitelist": [], "biomeBlacklist": []}

keep = {"first_contract_land", "first_contract_sea"}
for f in glob.glob(str(OUT / "*.json")):
    if pathlib.Path(f).stem not in keep:
        os.remove(f)
for n, d in S.items():
    (OUT / (n + ".json")).write_text(json.dumps(d, indent=2) + "\n")
print(len(S), "specs")
