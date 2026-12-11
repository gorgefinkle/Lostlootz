# LOSTLootz R6.3 — varied wreck repairs and ordinary furnace fuel

This test candidate is based directly on the R6.2 ResourcePackManager/startup-isolation branch. It keeps the scanner, helipad containment, MTVehicles lifecycle isolation, and ResourcePackManager-only pack delivery.

## Changes in R6.3

- Every abandoned car or helicopter gets its own repair profile, selected from vehicle-type-specific combinations and quantities of the existing engine, wheel, battery, and chassis parts. The exact bill is stored on that wreck and does not reroll after a restart or visual refresh. Older wrecks receive a saved bill the first time they are interacted with.
- Successful repairs call MTVehicles 2.5.9's public vehicle-record and `VehicleUtils.spawnVehicle` APIs directly at the wreck location. The temporary vehicle item exists only in memory to supply its license plate; it is never inserted into any player's inventory. Repair parts and the wreck are only consumed after the exact world vehicle entity appears.
- `/lostvehicle refuel` accepts any held item for which Paper reports a furnace burn duration. Fuel added is proportional to the item's normal furnace burn time. Lava buckets return empty buckets. MTVehicles continues to own the vehicle's fuel gauge and fuel consumption.
- Wreck nametags now use a separate invisible marker 1.5 blocks above the wreck, instead of attaching the name to the vehicle skin stand where the model can obscure it. Existing loaded wrecks and wrecks loaded later migrate to visual revision 7.
- No zombie/crawler salvage hook, crawler car-part drops, money, pricing, fuel token, or special fuel item path is included. No changes to Metropolis generation, wreck-site selection, or resource-pack aggregation are intended.

## R6.3 test procedure

1. Build and install `LOSTLootz-Paper26.2-R6.3.jar` over the R6.2 baseline. Keep the existing Metropolis data, MTVehicles data, and ResourcePackManager pack configuration.
2. Inspect several abandoned cars and helicopters. The displayed repair bill should vary by wreck. Restart and inspect the same wrecks again; their saved requirements must not change.
3. Carry the required parts and interact with a wreck. Confirm MTVehicles spawns an actual vehicle at the wreck site, with no vehicle item added to anyone's inventory. On an invalid model or failed spawn, the wreck and repair parts must remain.
4. Aim at a working MTVehicles car within 7 blocks, hold coal, charcoal, wood, a lava bucket, or another normal furnace fuel, then run `/lostvehicle refuel`. Verify the MTVehicles fuel gauge rises according to the furnace burn duration, the correct fuel is consumed, and a lava bucket returns an empty bucket.
5. Check the wreck label from several angles. It should float above the body. `/lostvehicle visuals refresh` rebuilds loaded wreck visuals; unloaded wrecks migrate when their chunks load.

The default scale is `vehicles.fuel.burnTicksPerFuelPoint: 160`. The label height is `vehicles.wreckDisplay.nameTagYOffset: 1.5`. Existing saved configuration files are not overwritten; missing values use these code defaults.

**Verification status:** CI build and offline audits are required before this candidate is handed over. They do not replace a live Paper 26.2 + MTVehicles 2.5.9 runtime test.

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

## 3.0.6-R6.2 — ResourcePackManager owns pack aggregation

- Removed LOSTLootz's independent delayed MTVehicles resource-pack sender. LOSTLootz no longer downloads or verifies a separate MTVehicles ZIP, or calls Paper's per-player resource-pack API for it.
- ResourcePackManager is the sole owner of pack aggregation and delivery. Add the MTVehicles pack to ResourcePackManager's normal pack inputs so it can be combined with the other server packs.
- The old `resourcePacks.mtvehicles` settings and `/lostlootz packstatus` command are removed. Existing saved config keys are ignored and do not need manual cleanup.
- The MTVehicles gameplay/API integration, vehicle models, wrecks, repairs and voucher issuance remain in LOSTLootz. Clients still need the ResourcePackManager combined pack to include the required MTVehicles assets.

## 3.0.6-R6.1 — vehicle startup isolation and helipad fault containment

- Core vehicle initialization (crafting, manual wrecks, repair, and chest loot) is no longer coupled to the optional natural-wreck scanner or MTVehicles destruction bridge.
- A scanner/bootstrap failure is logged with its complete stack trace and does not make `/lostvehicle` report the entire vehicle module as disabled.
- R6 helipad material names are resolved safely at runtime. If a helipad-specific check or helicopter wreck creation fails, helipad spawning disables itself for that server session and the existing car scanner continues.
- The MTVehicles lifecycle bridge treats reflective/linkage incompatibility as an unavailable optional integration; it cannot abort core vehicle startup.
- `/lostvehicle status` now reports core scanner and destruction-bridge initialization separately. Console logs include full failure causes.
- MTVehicles model assets are supplied through ResourcePackManager's combined pack; LOSTLootz no longer sends a separate MTVehicles resource pack.

Verification focus:
- Start without MTVehicles: vehicle module, car scanning and manual wreck commands should initialize.
- Start with a compatible MTVehicles build: bridge may initialize and report its status.
- Start with an incompatible MTVehicles API: bridge warning includes a stack trace; core LOSTLootz vehicles remain enabled.
- Force an exception in the helipad detector: helipad feature reports FAILED/OFF while car scan continues.
- Confirm `/lostvehicle status` distinguishes scanner, helipad detection and MTVehicles bridge states.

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
