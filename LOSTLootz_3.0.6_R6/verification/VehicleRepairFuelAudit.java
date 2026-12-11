package net.chestloot.plugin.vehicles;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline source-level acceptance checks for R6.3 behavior.
 * Runtime MTVehicles spawning, fuel persistence, and entity rendering still
 * require a real Paper/MTVehicles server test.
 */
public final class VehicleRepairFuelAudit {
    private static int assertions;

    private static void check(boolean condition, String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }

    private static Set<String> profiles(String source, String field) {
        Matcher block = Pattern.compile(Pattern.quote(field) + "=\\{(.*?)\\};", Pattern.DOTALL)
                .matcher(source);
        check(block.find(), field + " declaration exists");
        Matcher row = Pattern.compile("\\{([^{}]+)}").matcher(block.group(1));
        Set<String> unique = new HashSet<>();
        while (row.find()) {
            String[] raw = row.group(1).split(",");
            check(raw.length == 4, field + " row has exactly four material counts");
            int total = 0;
            StringBuilder normalized = new StringBuilder();
            for (String value : raw) {
                int count = Integer.parseInt(value.trim());
                check(count >= 0 && count <= 16, field + " count is in the allowed range");
                total += count;
                normalized.append(count).append(',');
            }
            check(total > 0, field + " row requires at least one part");
            unique.add(normalized.toString());
        }
        return unique;
    }

    public static void main(String[] args) throws Exception {
        String module = Files.readString(Path.of(
                "src/main/java/net/chestloot/plugin/vehicles/VehicleModule.java"));
        String fuel = Files.readString(Path.of(
                "src/main/java/net/chestloot/plugin/vehicles/MTVehiclesFuelBridge.java"));
        String config = Files.readString(Path.of("src/main/resources/config.yml"));

        check(module.contains("wreckRepairCost"), "repair costs have a persistent-data key");
        check(module.contains("repairCost(hit,kind);"), "each new wreck receives its repair profile at creation");
        check(module.contains("repairCost(wreck,kind)"), "repair interaction reads the wreck's saved profile");
        check(module.contains("takeParts(player,cost)"), "repair consumes the saved per-wreck cost");
        Set<String> carProfiles = profiles(module, "CAR_REPAIR_PROFILES");
        Set<String> helicopterProfiles = profiles(module, "HELICOPTER_REPAIR_PROFILES");
        check(carProfiles.size() >= 6, "cars have multiple distinct repair profiles");
        check(helicopterProfiles.size() >= 3, "helicopters have multiple distinct repair profiles");

        int deliveryStart = module.indexOf("private boolean issueVehicle(");
        int deliveryEnd = module.indexOf("private String findMtvVehicleUuid(", deliveryStart);
        check(deliveryStart >= 0 && deliveryEnd > deliveryStart, "direct delivery method is present");
        String delivery = module.substring(deliveryStart, deliveryEnd);
        check(delivery.contains("createAndGetItemByUUID"), "MTVehicles creates the owned vehicle record through its API");
        check(delivery.contains("spawnVehicle.invoke"), "MTVehicles public spawnVehicle API creates the world vehicle");
        check(delivery.contains("getLicensePlate"), "the generated vehicle license plate is read from MTVehicles' in-memory item");
        check(delivery.contains("deleteVehicle.invoke"), "failed partial world spawn rolls back the MTVehicles record");
        check(delivery.contains("hasSpawnedMtvVehicle"), "repair verifies the exact MTVehicles world entity appeared");
        check(!delivery.contains("dispatchCommand"), "repair does not run an MTVehicles inventory-give command");
        check(!delivery.contains("addItem("), "repair never inserts the vehicle item into an inventory");
        check(!delivery.contains("setItemInMainHand"), "repair never places the vehicle item in a player's hand");
        check(!module.contains("--voucher:true"), "vehicle voucher delivery mode is absent");
        check(!module.toLowerCase().contains("voucher"), "voucher terminology and paths are absent from the vehicle module");
        check(!module.contains("mtv givefuel"), "special MTV fuel command is absent");
        check(!module.contains("crawlerSalvageDrop"), "crawler salvage integration is absent");
        check(!module.contains("Fuel Can Voucher"), "special fuel token is absent");

        check(fuel.contains("getBurnDuration()"), "fuel amount uses the item's furnace burn duration");
        check(fuel.contains("getCraftingRemainingItem()"), "fuel container remainder is returned");
        check(fuel.contains("setFuel.invoke"), "fuel update goes through the MTVehicles fuel API");
        check(module.contains("action.equals(\"refuel\")"), "refuel command is wired");
        check(config.contains("burnTicksPerFuelPoint: 160"), "furnace fuel conversion has a default");
        check(module.contains("spawnWreckNameTag"), "wreck label uses its own anchor");
        check(config.contains("nameTagYOffset: 1.5"), "wreck label has the raised default offset");
        check(module.contains("PersistentDataType.INTEGER,7"), "visual migration advances to revision 7");

        System.out.println("VehicleRepairFuelAudit PASS: " + assertions
                + " assertions (distinct persisted repairs, direct vehicle spawn, no voucher/crawler path, "
                + "furnace burn values, container remainder, raised and migrated labels)");
    }
}