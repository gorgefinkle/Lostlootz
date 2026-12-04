LOSTLootz offline verification:
- Compile the source with Java 25 using Paper API 26.2.build.129-stable, SnakeYAML 2.6 and Paper runtime transitive API dependencies.
- Compile and execute `verification/ModernizationAudit.java` with `LOSTLootz` config directory argument.
- Compile and execute `verification/CityVotingAudit.java`.
- Verify a LIVE Paper 26.2 server with Metropolis V2 city registry, colored placeholder chests, QualityArmory 2.1.4 installed separately. No live server verification is claimed here.

- Verify `ChestFirstOpenAudit.java` after compilation: confirms early right-click hook and InventoryOpenEvent fallback are registered at the intended event priorities.
- On a Paper server, test both new single and double Metropolis chests: first opening should show `Industrial Supplies` (not `industrial_2`); subsequent openings must not reroll items. Also test an inventory opened programmatically.
- `HelipadPatternAudit.java`: verifies 3x3/5x5/7x7 H markers, rejects incomplete H markings and ordinary parking stripes, and accepts supported yellow markings.
- `ParkingPatternAudit.java`: retained unchanged; verifies the strict full-STONE 3x4 parking pad, both complete stripes, both orientations, and shared-line bays.

R6.1 startup/fault-containment checks:
- Verify `VehicleModule` core registration completes when the optional scanner constructor throws; the command must remain registered and report core vehicles enabled.
- Verify scanner and MTVehicles bridge initialization are caught independently and full causes are logged.
- Verify helipad material resolution uses names (not eager enum-field references), and a helipad-only failure disables helipad spawning for the session while retaining car scanning.
- Verify startup with MTVehicles absent and with an incompatible API; neither case may disable LOSTLootz vehicle crafting, manual wrecks, repair, or vehicle chest loot.
- Live validation on Paper 26.2 / Java 25 is still required before calling this production-tested.
