package net.chestloot.plugin.vehicles;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/**
 * Adds ordinary furnace-fuel refuelling to MTVehicles without depending on MTV's
 * implementation classes at compile time. MTVehicles continues to own fuel
 * storage, its fuel gauge, and fuel consumption while driving.
 */
final class MTVehiclesFuelBridge {
    private static final String MTV_UTILS = "nl.mtvehicles.core.infrastructure.vehicle.VehicleUtils";
    private static final String MTV_CONFIG_MODULE = "nl.mtvehicles.core.infrastructure.modules.ConfigModule";
    private static final String MTV_DEFAULT_CONFIG_OPTION = "nl.mtvehicles.core.infrastructure.dataconfig.DefaultConfig$Option";

    private final JavaPlugin plugin;
    private final ClassLoader loader;
    private final Method isVehicle;
    private final Method getLicensePlate;
    private final Method getVehicle;
    private final Method setFuel;
    private final Method getCurrentFuel;
    private final Method getStoredFuel;
    private final Method isVehicleFuelEnabled;
    private final Method getDefaultConfigValue;
    private final Object defaultConfig;
    private final Object globalFuelEnabledOption;
    private final Field vehicleDataConfigField;

    MTVehiclesFuelBridge(JavaPlugin plugin) {
        this.plugin = plugin;
        var mtv = plugin.getServer().getPluginManager().getPlugin("MTVehicles");
        if (mtv == null || !mtv.isEnabled()) {
            loader = null;
            isVehicle = null;
            getLicensePlate = null;
            getVehicle = null;
            setFuel = null;
            getCurrentFuel = null;
            getStoredFuel = null;
            isVehicleFuelEnabled = null;
            getDefaultConfigValue = null;
            defaultConfig = null;
            globalFuelEnabledOption = null;
            vehicleDataConfigField = null;
            return;
        }

        ClassLoader classLoader = mtv.getClass().getClassLoader();
        Method vehicleCheck = null;
        Method plateGetter = null;
        Method vehicleGetter = null;
        Method fuelSetter = null;
        Method currentFuelGetter = null;
        Method storedFuelGetter = null;
        Method vehicleFuelEnabledGetter = null;
        Method defaultValueGetter = null;
        Object defaults = null;
        Object fuelOption = null;
        Field dataConfigField = null;
        try {
            Class<?> utils = Class.forName(MTV_UTILS, false, classLoader);
            vehicleCheck = utils.getMethod("isVehicle", Entity.class);
            plateGetter = utils.getMethod("getLicensePlate", Entity.class);
            vehicleGetter = utils.getMethod("getVehicle", String.class);
            fuelSetter = utils.getMethod("setFuel", String.class, Double.class);

            Class<?> vehicleData = Class.forName("nl.mtvehicles.core.infrastructure.vehicle.Vehicle", false, classLoader);
            currentFuelGetter = vehicleData.getMethod("getCurrentFuel");
            storedFuelGetter = vehicleData.getMethod("getFuel");
            vehicleFuelEnabledGetter = vehicleData.getMethod("isFuelEnabled");

            Class<?> configModule = Class.forName(MTV_CONFIG_MODULE, false, classLoader);
            dataConfigField = configModule.getField("vehicleDataConfig");
            defaults = configModule.getField("defaultConfig").get(null);
            Class<?> optionClass = Class.forName(MTV_DEFAULT_CONFIG_OPTION, false, classLoader);
            @SuppressWarnings({"rawtypes", "unchecked"})
            Object option = Enum.valueOf((Class<? extends Enum>) optionClass.asSubclass(Enum.class), "FUEL_ENABLED");
            fuelOption = option;
            defaultValueGetter = defaults.getClass().getMethod("get", optionClass);
        } catch (ReflectiveOperationException | LinkageError ex) {
            plugin.getLogger().warning("MTVehicles burnable-fuel integration unavailable: " + ex);
        }
        loader = classLoader;
        isVehicle = vehicleCheck;
        getLicensePlate = plateGetter;
        getVehicle = vehicleGetter;
        setFuel = fuelSetter;
        getCurrentFuel = currentFuelGetter;
        getStoredFuel = storedFuelGetter;
        isVehicleFuelEnabled = vehicleFuelEnabledGetter;
        getDefaultConfigValue = defaultValueGetter;
        defaultConfig = defaults;
        globalFuelEnabledOption = fuelOption;
        vehicleDataConfigField = dataConfigField;
    }

    boolean available() {
        return loader != null && isVehicle != null && getLicensePlate != null
                && getVehicle != null && setFuel != null && getCurrentFuel != null
                && getStoredFuel != null && isVehicleFuelEnabled != null
                && getDefaultConfigValue != null && defaultConfig != null
                && globalFuelEnabledOption != null && vehicleDataConfigField != null;
    }

    /**
     * Refuels the MTVehicle being looked at with the held item's actual vanilla
     * furnace burn duration. One MTV fuel point represents 160 furnace burn ticks.
     */
    boolean refuel(Player player) {
        if (!available()) {
            player.sendMessage("MTVehicles fuel integration is unavailable. Check that MTVehicles loaded successfully.");
            return true;
        }

        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.getType().isAir()) {
            player.sendMessage("Hold any furnace fuel in your main hand, look at a vehicle, and run /lostvehicle refuel.");
            return true;
        }

        int burnDuration;
        try {
            var itemType = held.getType().asItemType();
            burnDuration = itemType == null ? 0 : itemType.getBurnDuration();
        } catch (RuntimeException ex) {
            burnDuration = 0;
        }
        if (burnDuration <= 0) {
            player.sendMessage(held.getType() + " is not a furnace fuel. Use coal, charcoal, wood, lava buckets, or another item a furnace accepts.");
            return true;
        }

        Location eye = player.getEyeLocation();
        var direction = eye.getDirection();
        RayTraceResult target = player.getWorld().rayTraceEntities(
                eye, direction, 7.0, 0.75,
                entity -> entity instanceof ArmorStand && isMainVehicleEntity(entity));
        if (target == null || target.getHitEntity() == null) {
            player.sendMessage("Look directly at an MTVehicles car within 7 blocks while holding furnace fuel.");
            return true;
        }

        RayTraceResult obstruction = player.getWorld().rayTraceBlocks(eye, direction, 7.0);
        if (obstruction != null && obstruction.getHitPosition().distanceSquared(eye.toVector())
                + 0.01 < target.getHitPosition().distanceSquared(eye.toVector())) {
            player.sendMessage("There is a block between you and that vehicle.");
            return true;
        }

        try {
            Entity vehicleEntity = target.getHitEntity();
            String license = (String) getLicensePlate.invoke(null, vehicleEntity);
            if (license == null || license.isBlank()) {
                player.sendMessage("MTVehicles could not identify that vehicle.");
                return true;
            }
            Object vehicle = getVehicle.invoke(null, license);
            if (vehicle == null) {
                player.sendMessage("That MTVehicle is no longer registered.");
                return true;
            }

            boolean globalFuelEnabled = Boolean.TRUE.equals(
                    getDefaultConfigValue.invoke(defaultConfig, globalFuelEnabledOption));
            boolean vehicleFuelEnabled = Boolean.TRUE.equals(isVehicleFuelEnabled.invoke(vehicle));
            if (!globalFuelEnabled || !vehicleFuelEnabled) {
                player.sendMessage("That vehicle does not have MTVehicles fuel enabled.");
                return true;
            }

            Object currentValue = getCurrentFuel.invoke(vehicle);
            if (!(currentValue instanceof Number)) currentValue = getStoredFuel.invoke(vehicle);
            if (!(currentValue instanceof Number currentNumber)) {
                player.sendMessage("MTVehicles could not read this vehicle's current fuel level.");
                return true;
            }

            double current = Math.max(0.0, Math.min(100.0, currentNumber.doubleValue()));
            if (current >= 99.999) {
                player.sendMessage("That vehicle's tank is already full.");
                return true;
            }

            int ticksPerFuelPoint = Math.max(1, Math.min(10000,
                    plugin.getConfig().getInt("vehicles.fuel.burnTicksPerFuelPoint", 160)));
            double burnTicksNeeded = (100.0 - current) * ticksPerFuelPoint;
            int consumedItems = Math.min(held.getAmount(),
                    Math.max(1, (int) Math.ceil(burnTicksNeeded / burnDuration)));
            double addedFuel = Math.min(100.0 - current,
                    ((double) burnDuration * consumedItems) / ticksPerFuelPoint);
            double newFuel = Math.min(100.0, current + addedFuel);

            Object successful = setFuel.invoke(null, license, Double.valueOf(newFuel));
            if (!Boolean.TRUE.equals(successful)) {
                player.sendMessage("MTVehicles rejected the fuel update; no items were consumed.");
                return true;
            }
            saveVehicleData();

            held.setAmount(held.getAmount() - consumedItems);
            if (held.getAmount() <= 0) player.getInventory().setItemInMainHand(null);

            Material remainder = held.getType().getCraftingRemainingItem();
            if (remainder != null && !remainder.isAir()) {
                ItemStack returned = new ItemStack(remainder, consumedItems);
                Map<Integer, ItemStack> overflow = player.getInventory().addItem(returned);
                overflow.values().forEach(stack ->
                        player.getWorld().dropItemNaturally(player.getLocation(), stack));
            }

            player.sendMessage("Refueled " + vehicleName(vehicle) + ": "
                    + String.format(java.util.Locale.ROOT, "%.1f", current) + " → "
                    + String.format(java.util.Locale.ROOT, "%.1f", newFuel)
                    + " / 100 using " + consumedItems + " × " + held.getType() + ".");
        } catch (ReflectiveOperationException | RuntimeException ex) {
            plugin.getLogger().warning("MTVehicles burnable refuelling failed: " + ex);
            player.sendMessage("Fueling failed safely; your fuel items were not consumed. Check the server log.");
        }
        return true;
    }

    private boolean isMainVehicleEntity(Entity entity) {
        if (!isVehicleEntity(entity)) return false;
        String customName = entity.getCustomName();
        return customName != null && customName.startsWith("MTVEHICLES_MAIN_");
    }

    private boolean isVehicleEntity(Entity entity) {
        try {
            return Boolean.TRUE.equals(isVehicle.invoke(null, entity));
        } catch (ReflectiveOperationException | RuntimeException ex) {
            return false;
        }
    }

    private String vehicleName(Object vehicle) {
        try {
            Object name = vehicle.getClass().getMethod("getName").invoke(vehicle);
            return name == null ? "vehicle" : String.valueOf(name);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return "vehicle";
        }
    }

    private void saveVehicleData() {
        try {
            Object dataConfig = vehicleDataConfigField.get(null);
            dataConfig.getClass().getMethod("saveToDisk").invoke(dataConfig);
        } catch (ReflectiveOperationException | RuntimeException ex) {
            // MTVehicles also autosaves its data and persists active fuel on vehicle shutdown.
            plugin.getLogger().warning("MTVehicles accepted the fuel update, but immediate disk persistence failed; MTVehicles will use its normal save cycle: " + ex);
        }
    }
}
