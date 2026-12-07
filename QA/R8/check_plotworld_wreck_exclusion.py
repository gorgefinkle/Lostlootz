#!/usr/bin/env python3
"""PlotWorld is a hard no-wreck zone for every LOSTLootz vehicle path."""
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
SPAWNER=(ROOT/"LOSTLootz_3.0.6_R6/src/main/java/net/chestloot/plugin/vehicles/VehicleWreckSpawner.java").read_text(encoding="utf-8")
MODULE=(ROOT/"LOSTLootz_3.0.6_R6/src/main/java/net/chestloot/plugin/vehicles/VehicleModule.java").read_text(encoding="utf-8")
LIFECYCLE=(ROOT/"LOSTLootz_3.0.6_R6/src/main/java/net/chestloot/plugin/vehicles/MTVehicleLifecycle.java").read_text(encoding="utf-8")
POM=(ROOT/"LOSTLootz_3.0.6_R6/pom.xml").read_text(encoding="utf-8")
PLUGIN=(ROOT/"LOSTLootz_3.0.6_R6/src/main/resources/plugin.yml").read_text(encoding="utf-8")
def require(ok,msg):
    if not ok: raise SystemExit("FAIL R8 PlotWorld wreck exclusion: "+msg)
require('"PlotWorld".equalsIgnoreCase(world.getName())' in SPAWNER,"worldAllowed must reject PlotWorld even if metropolisOnly is disabled")
require("if (isPlotWorld(chunk.getWorld())) return false;" in SPAWNER,"actual chunk placement boundary must reject PlotWorld")
require('"PlotWorld".equalsIgnoreCase(base.getWorld().getName())' in MODULE,"shared createWreck factory must reject PlotWorld")
require("Vehicle wrecks are disabled in PlotWorld." in MODULE,"manual wreck placement must be refused")
require("Vehicle wreck scans are disabled in PlotWorld." in MODULE,"manual scan command must be refused")
require("if (!plotWorld) vehicles.createWreck(position,kind,false,originalName);" in LIFECYCLE,"MTVehicles destruction must delete the native vehicle but suppress PlotWorld salvage")
require("LOSTLootz-Paper26.2-R8" in POM and "3.0.8" in POM,"R8 Maven artifact version mismatch")
require("R8-PlotWorldWreckBlock" in PLUGIN,"R8 plugin metadata missing")
print("PASS R8 PlotWorld wreck exclusion: natural scans, forced scans, manual wrecks, shared factory and MTVehicles conversion are blocked.")
