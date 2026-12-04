import net.chestloot.plugin.ChestListener;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;

/** Registration-level regression audit. Live opening behavior requires Paper runtime. */
public final class ChestFirstOpenAudit {
    public static void main(String[] args) throws Exception {
        EventHandler before = ChestListener.class.getMethod("onInteract", PlayerInteractEvent.class).getAnnotation(EventHandler.class);
        EventHandler fallback = ChestListener.class.getMethod("onOpen", InventoryOpenEvent.class).getAnnotation(EventHandler.class);
        if (before == null || before.priority() != EventPriority.HIGHEST || !before.ignoreCancelled())
            throw new AssertionError("First-open right-click preprocessor missing or wrong priority");
        if (fallback == null || !fallback.ignoreCancelled())
            throw new AssertionError("Programmatic inventory-open fallback missing");
        System.out.println("ChestFirstOpenAudit passed: pre-open registration and InventoryOpen fallback");
    }
}
