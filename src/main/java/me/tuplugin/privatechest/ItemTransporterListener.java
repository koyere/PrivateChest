package me.tuplugin.privatechest;

import org.bukkit.block.Block;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import java.lang.reflect.Method;

/**
 * Stops copper golems from taking items out of, or putting them into, protected containers.
 *
 * <p>Golems move items themselves and never fire {@code InventoryMoveItemEvent}, so the hopper
 * protection does not see them. Paper and its forks, Folia included, ask through a dedicated event
 * whether a golem may use a container. It is newer than the API this plugin compiles against, so it is
 * looked up at runtime. Spigot has no equivalent, and there a golem cannot be intercepted.</p>
 *
 * @since 3.1.1
 */
public class ItemTransporterListener implements Listener {

    private static final String EVENT_CLASS =
            "io.papermc.paper.event.entity.ItemTransportingEntityValidateTargetEvent";

    private final PrivateChest plugin;
    private final AccessGuard accessGuard;

    private Method getBlock;
    private Method setAllowed;

    public ItemTransporterListener(PrivateChest plugin) {
        this.plugin = plugin;
        this.accessGuard = plugin.getAccessGuard();
    }

    /**
     * Registers the listener if this server has the event, and does nothing otherwise.
     */
    public void registerIfSupported() {
        Class<? extends Event> eventClass;
        try {
            eventClass = Class.forName(EVENT_CLASS).asSubclass(Event.class);
            getBlock = eventClass.getMethod("getBlock");
            setAllowed = eventClass.getMethod("setAllowed", boolean.class);
        } catch (ReflectiveOperationException | ClassCastException e) {
            // Spigot, or a version without copper golems.
            return;
        }

        // The event is not cancellable, so there is no cancelled state to ignore.
        plugin.getServer().getPluginManager().registerEvent(eventClass, this, EventPriority.HIGH,
                (listener, event) -> {
                    if (eventClass.isInstance(event)) {
                        onValidateTarget(event);
                    }
                }, plugin);
    }

    private void onValidateTarget(Event event) {
        try {
            Block block = (Block) getBlock.invoke(event);
            if (accessGuard.mayHaveProtections(block) && accessGuard.isProtected(block)
                    && !plugin.getConfig().getBoolean("hopper-protection.allow-hopper-access", false)) {
                setAllowed.invoke(event, false);
            }
        } catch (ReflectiveOperationException e) {
            plugin.getLogger().warning("[Protection] Could not check a copper golem's target: " + e);
        }
    }
}
