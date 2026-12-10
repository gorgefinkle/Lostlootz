# LOSTLootz R8 — variable wreck repairs and furnace fuel

This R8 test candidate adds three vehicle changes without changing Metropolis generation or existing wreck locations:

- Each newly spawned abandoned car or helicopter receives its own persisted repair bill. Bills select different combinations and quantities of the existing engine, wheel, battery and chassis salvage parts. The exact bill stays attached to that wreck across restarts and visual refreshes; old wrecks receive a bill the first time they are interacted with.
- MTVehicles no longer receives LOSTLootz fuel vouchers. Players refuel a working vehicle by holding any item that Minecraft accepts as furnace fuel, looking at the vehicle's main body within 7 blocks, and running `/lostvehicle refuel`. The added fuel is calculated from the item's actual Paper furnace burn duration; the tank remains MTVehicles' normal 0–100 fuel gauge and continues to drain through MTVehicles while driving. Lava-bucket container returns are preserved. The default scale is 160 furnace burn ticks per MTV fuel point (a coal item adds 10 points).
- Wreck labels now use a separate invisible anchor 1.5 blocks above the wreck marker, instead of attaching the label to the vehicle skin stand where the car model could cover it. Existing loaded wrecks and wrecks loaded later are migrated to visual revision 7. `/lostvehicle visuals refresh` rebuilds loaded wrecks.

Special MTVehicles jerrycans are not required for this refuelling path. Existing MTVehicles fuel consumption remains enabled; the new integration only changes how players add fuel. Legacy LOSTLootz coal-based fuel items can still be used as ordinary coal through `/lostvehicle refuel`, but are no longer redeemed through `mtv givefuel`. The old fuel recipe, chest-drop roll, and crawler-salvage roll have been removed.

## R8 test procedure

1. Install the R8 JAR with the existing MTVehicles 2.5.9 installation and keep the existing `plugins/MTVehicles/vehicleData.yml` data.
2. Spawn or locate several abandoned cars. Right-click each wreck while carrying repair parts; the chat message displays that wreck's saved repair bill. Compare different wrecks and restart once to verify each bill remains unchanged.
3. Restore a vehicle voucher from a wreck, place the vehicle, and try `/lostvehicle refuel` while looking directly at its main body. Test coal, charcoal, a wooden fuel, and a lava bucket. Confirm the correct amount is consumed, a bucket is returned for lava, the MTVehicles fuel gauge rises, and the fuel level still drains normally while driving.
4. Inspect the wreck nametag from common approach angles. It should float clearly above the car body. For already loaded wrecks, run `/lostvehicle visuals refresh`; for unloaded ones, visit their chunks to trigger the visual migration.

The furnace-fuel scale and label height can be adjusted in `plugins/LOSTLootz/config.yml` under `vehicles.fuel.burnTicksPerFuelPoint` and `vehicles.wreckDisplay.nameTagYOffset`.

---

# R2 vehicle discovery update

This version adds automatic abandoned-car salvage sites in safe Metropolis city parcels. See `VEHICLES_R2_TEST_NOTES.txt` for installation, commands, limitations, and verification.

# LOSTLootz 3.0.3 — Paper 26.2 / Java 25

Unified successor for ChestLootz/ChestLoot and LOSTNameTags, with Metropolis city indicators and per-city democratic renaming. QualityArmory is an OPTIONAL, separate plugin. Its API is accessed only when installed and enabled.

## Installation

1. For pre-production testing, remove any previous test-generated `plugins/LOSTLootz/` folder. You confirmed there is no production data to migrate. Keep the Metropolis-generated `metropolis-cities.tsv` available.
2. Remove the standalone ChestLootz, ChestLoot, ChestLootUnified and LOSTNameTags **JARs** to prevent duplicate processing.
3. Copy `LOSTLootz-Paper26.2.jar` to `plugins/`.
4. Extract `LOSTLootz-Configs.zip` to the server ROOT, so `plugins/LOSTLootz/` contains `config.yml`, `types.yml`, and `itemz/*.yml`. No previous plugin data is imported automatically; pre-production testing starts with clean `plugins/LOSTLootz/`.
5. OPTIONAL: Install official QualityArmory **2.1.4** from https://hangar.papermc.io/Lorenzo0111/QualityArmory/versions/2.1.4 in `plugins/` alongside LOSTLootz. The gun/ammo loot integration requires QualityArmory and its registered items. Do not run other conflicting plugins under the same command aliases.
6. Run your Paper 26.2 server on Java 25 and check `plugins/LOSTLootz/` and console. **Do not assume live server behavior has already been verified**; compilation and offline compatibility tests are recorded below.

## Commands and behavior

- `/cityname vote <any multiword city name>` while standing inside any named city's inner or outer boundary. **One current vote per player UUID per city**; choosing another name replaces the earlier vote.
- `/cityname list` in a city lists counts and the current official city name. A challenger MUST exceed the current name's vote count; ties preserve the incumbent. Votes and names save to `plugins/LOSTLootz/city-votes.yml` and survive restarts.
- City identity is `(world UUID, Metropolis site A, Metropolis site B)`, not display name. The city's original registry name remains a normal voting option. Boundary masks are never modified by this plugin.
- Persistent location BossBar shows city name plus `Inner City` or `Outer City Limits` for the entire stay; removed in wilderness, changed on movement between chunks and immediately on renames. Reads `<world>/metropolis-cities.tsv` `METROPOLIS_CITIES_V2` output from the Metropolis plugin.
- `/lost debug <los|scoreboard|off|status>` keeps LOS nametag debugging; per-viewer native team packets avoid modifying the server scoreboard.
- `/lostlootz reload` (aliases: `/chestloot reload`, `/cl reload`) reloads loot tables.
- Named, empty Metropolis chests such as a colored `§aindustrial_2` roll **once**, scatter contents across slots, award XP and configured actions, and get a readable chest title on their **first opening** (before the inventory window is created). Old `chestloot:rolled`/`chestlootz:rolled` markers are respected. Existing contents are NEVER wiped if `loot.preserveExistingItems` is enabled.

## Loot balance

- Level 1: hard rarity/material and enchantment cap, early `_1` pools only.
- Level 2: up through `_2` pools; Level 3: up through `_3` including uncommon; Level 4: through `_5` and rare; Level 5: through `_7` and legendary, with a mid/high-tier quality floor but no guaranteed jackpot.
- Ordinary leather armor restricted to Levels 1–3; named historical abilities such as **Parachute Pants** remain eligible at high levels.
- Bounded 1–8 item-stack chest sizes by level, at most one weapon, one armor piece and one tool per chest, no duplicate equipment material per chest. Zero-chance entries remain disabled.
- Old written books, stored enchants, leather colors, firework effects, durability and named lore are retained as best-effort conversions to the modern Paper API.
- Optional QualityArmory pools only for Level 3+ (ammunition) / Level 4+ (guns), narrowly targeted to military, industrial, grave and store tables. Gun references use registered QualityArmory items, not hand-built fake models; users can customize QA's own weapon stats and crafting.

## 3.0.2 first-open title fix

- Normal right-clicks prepare the chest before Minecraft creates its inventory view, eliminating the first-open raw title.
- For chests opened through commands/other plugins, the `InventoryOpenEvent` fallback updates the opening inventory view title as well as the saved block name.
- The original one-time loot markers, double-chest handling, loot balance, and city-voting modules remain unchanged.

## Compatibility and tests

- Java 25 `javac --release 25` successfully compiles production source against Paper API `26.2.build.129-stable` and SnakeYAML 2.6 with no NMS compile dependency.
- `verification/ModernizationAudit.java`: 36 original chest types, 60 including QualityArmory loot pools, all 590 original non-QA item material entries resolve. 33 written book definitions, 36 stored enchantment books, 12 fireworks, and 3 leather colors found and parsed.
- `verification/CityVotingAudit.java`: verifies name changes, tie retention, vote replacement, per-city isolation, persistence across reload, and name validation.
- The QA 2.1.4 official artifact was located but could not be downloaded into this environment; the bridge is **compile-checked**, not live-tested against an installed QA 2.1.4 JAR. Live Paper 26.2 server startup and chest-roll behavior likewise need real-world validation. Treat this as a **test candidate**, not a production-certified release.

## Build

Standard Maven source (`pom.xml`) plus Gradle/paperweight project are included. `mvn -DskipTests package` with Java 25 and access to PaperMC repository produces `target/LOSTLootz-Paper26.2.jar`. Dependencies are provided by the Paper runtime and are not shaded. Do not bundle QualityArmory with LOSTLootz; obtain it from the maintainer.

Original LOS-derived material remains under AGPL-3.0 (`LICENSE`) and original attribution is retained in `NOTICE.md`.

## 3.0.3 city tier progress

Reads the Metropolis V4 district mask; the persistent boss bar fills inward within each of 12 tiers, resetting at the next tier boundary. Progress is precomputed from mask boundary distances and does not query terrain each player move. This requires the Metropolis V4 registry exporter (included in the OceanTallgrass Prevention Metropolis release).


## 3.0.4 loot tuning

- Actual per-chest QualityArmory drop chances are now specified directly in `types.yml` (unlike the weighted common-item sampler).
- Level 1 QualityArmory ammunition is uncommon and limited to one 1–3-round stack; the Java roller enforces the cap.
- Levels 2–5 ammunition ranges are 2–5, 3–8, 5–12 and 7–18 rounds, respectively.
- Starter handguns first appear at Level 2. Stronger guns remain Level 4+, with at most one firearm per chest.
- Context-specific named discoveries exist for maritime, agricultural, transport, construction and salvage.
- QA's item API is reflected at runtime; install QualityArmory separately. Pre-modified guns are NOT included until QA-specific attachment mechanics are validated on an actual server.
- All city-vote and location systems remain unchanged from 3.0.3.

## 3.0.5 — stable centre-distance HUD (Paper 26.2 / Java 26)

The persistent city and tier label still uses the Metropolis V4/V5 city registry's
authoritative per-chunk area classification. The progress fill **no longer reads
district mask geometry**. It instead uses the fixed city site centre from the
registry and a circular radius inferred from the fixed exported bounds. Chunky
adding more districts therefore cannot distort the progress calculation.

The default `cityNames.progressMode: continuous` fills once, 0 at the theoretical
outer city edge and 1 at the city centre, with smooth radial movement. The
optional `three-rings` mode resets at each of three equal circular distance
bands; unlike zone labels, these boundaries are NOT tied to irregular district
positions. `cityNames.progressFootprintFraction: 0.25` controls the circle
radius relative to the full exported city bounds. This approximation is meant
for HUD feedback, not as a new world-generation boundary.

Existing configuration values are preserved across plugin upgrades; to enable
the bar set `cityNames.showTierProgress: true`. For a smooth continuous fill,
set `cityNames.progressMode: continuous`.

All loot, QualityArmory, LOS, and city-voting classes in the installation JAR
are carried forward unchanged from the known 3.0.4 Paper API-fixed build.
The official Paper 26.2 API and Java 26 were used to compile the HUD change.
The pure Java geometry regression executes 1,612 assertions. A live multiplayer
HUD visual test has not yet been performed.

Note: The city/zone label is still supplied by Metropolis's exported mask.
If the exporter excludes water and no zone is present, the boss bar may still
disappear at waterways; this radial progress change does not modify the
Metropolis exporter.

## 3.0.6 — R6 helipad salvage, randomized wrecks and repair-part lore

- Natural cars remain restricted to the exact full-STONE 3x4 bay with both complete four-block parking lines. Shared lines are valid; single-line walls, ordinary paving and smoothstone roofs are not.
- Added a separate helipad detector for Metropolis BUILD/FILLER parcels, including designated LANDMARK rooftops. It recognizes centered 3x3, 5x5 or 7x7 block-built H markings in white/yellow/quartz/iron, requires a flat full-block 7x7 surface and rotor clearance, and never relaxes car parking rules.
- A detected helipad receives a broken MTVehicles HELICOPTER model, randomly selected from the installed `vehicles.yml` helicopter variants (Apache variants in the official catalog), including the separate static rotor stand and blade model used by MTVehicles. The exact model is saved so repairing the wreck returns that same variant.
- Car wrecks now vary by real MTVehicles model/colour variant, initial durability and salvage drops. Helicopters have their own randomized durability range and salvage drops.
- Zero-health working MTVehicles helicopters now use the same wreck lifecycle as cars. If destroyed while airborne, the plugin searches downward for a safe solid landing surface only within the already-loaded chunk; it never forces a chunk load or changes blocks.
- Repair-part lore now states the gameplay action, not just real-world function: engine repairs vehicle engines, wheels repair car wheel assemblies, battery repairs vehicle electrical systems, and chassis can repair helicopter airframes or assemble kits.
- Car repairs: 1 Rebuilt Engine + 2 Wheel Sets + 1 Car Battery. Helicopter repairs: 1 Rebuilt Engine + 1 Salvaged Chassis + 1 Car Battery. The wreck is consumed only after the exact MTVehicles voucher is successfully delivered.
- No radiators or new repair items were added. Existing chassis/engine/wheels/battery items are reused; no new item textures or resource-pack assets are required.
- Scanner marker namespace advances to R6 for the new helipad pass. No cleanup command, migration, block placement, or world reset feature was added.

Configuration defaults: `vehicles.autoWrecks.helicopters.enabled: true`, `chancePerHelipad: 1.0`, `clearanceBlocks: 6`; car wreck durability 3–7 hits; helicopter durability 4–8 hits. Leave `vehicles.models.helicopter` blank for automatic discovery from MTVehicles `vehicles.yml`, or set it to an exact model name.

Offline checks: `HelipadPatternAudit.java` exercises H sizes, malformed H markings, ordinary car stripes, and yellow markings. `ParkingPatternAudit.java` remains unchanged. These checks do not replace a live Paper/Metropolis/MTVehicles test; see `R6_TEST_NOTES.txt`.
