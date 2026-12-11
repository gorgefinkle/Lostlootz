package net.chestloot.plugin.vehicles;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Offline startup regression audit. Ensures the scanner class can initialize
 * without eagerly linking against individual Paper Material enum constants,
 * and that optional subsystems are not final constructor dependencies.
 */
public final class VehicleStartupIsolationAudit {
    private static int assertions;

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();

        // Triggers static initialization of the scanner, including safe runtime
        // material-name resolution, without starting its Bukkit scheduler.
        Class.forName("net.chestloot.plugin.vehicles.VehicleWreckSpawner", true, loader);
        check(true, "VehicleWreckSpawner initializes successfully");

        Field scanner = VehicleModule.class.getDeclaredField("wreckSpawner");
        Field lifecycle = VehicleModule.class.getDeclaredField("vehicleLifecycle");
        check(!Modifier.isFinal(scanner.getModifiers()),
            "wreck scanner must remain an independently optional subsystem");
        check(!Modifier.isFinal(lifecycle.getModifiers()),
            "MTVehicles lifecycle bridge must remain independently optional");

        Field fuelBridge = VehicleModule.class.getDeclaredField("fuelBridge");
        check(!Modifier.isFinal(fuelBridge.getModifiers()),
            "ordinary furnace-fuel bridge must remain independently optional");

        System.out.println("VehicleStartupIsolationAudit PASS: " + assertions
            + " assertions (scanner class initialization, optional scanner, optional MTVehicles lifecycle, optional furnace-fuel bridge)");
    }
}
