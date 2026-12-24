package me.tuplugin.privatechest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import me.tuplugin.privatechest.util.TabUtils;

/**
 * Assigns a custom name to a protected container.
 *
 * <p>The name is shown wherever the plugin refers to the container, through the {@code {container}}
 * placeholder. In 2.x the name was stored and never displayed anywhere, so renaming had no observable
 * effect.</p>
 *
 * @since 2.1
 */
public class RenameCommand implements CommandExecutor, TabCompleter {

    /** Words that clear the name instead of setting one. */
    private static final List<String> CLEAR_KEYWORDS = Arrays.asList("remove", "clear", "delete");

    private final ChestLocker chestLocker;
    private final ContainerNameManager nameManager;
    private final MessageManager messages;

    public RenameCommand(PrivateChest plugin) {
        this.chestLocker = plugin.getChestLocker();
        this.nameManager = plugin.getContainerNameManager();
        this.messages = plugin.getMessageManager();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            messages.sendRaw(sender, "console_only_player");
            return true;
        }

        Player player = (Player) sender;

        if (!player.hasPermission("privatechest.rename")) {
            messages.sendRaw(player, "no_permission");
            return true;
        }

        if (args.length == 0) {
            messages.send(player, "usage_rename_container");
            return true;
        }

        Block targetBlock = ContainerUtils.getTargetContainer(player);
        if (targetBlock == null) {
            messages.sendRaw(player, "not_a_chest");
            return true;
        }

        List<Location> parts = protectedParts(targetBlock);

        // A single clearing keyword removes the name; anything else is treated as the new name.
        if (args.length == 1 && CLEAR_KEYWORDS.contains(args[0].toLowerCase(Locale.ROOT))) {
            handleRemoveName(player, parts);
        } else {
            handleSetName(player, parts, String.join(" ", args));
        }

        return true;
    }

    /**
     * The positions that carry the container's protection, the targeted one first.
     *
     * <p>Each half of a double chest has its own record. Naming only the half being looked at left the
     * container showing its name or not depending on which side was clicked.</p>
     *
     * @return never empty; the targeted position alone if nothing is protected
     */
    private List<Location> protectedParts(Block target) {
        List<Location> parts = new ArrayList<>(2);
        if (chestLocker.isChestLocked(target)) {
            parts.add(target.getLocation());
        }
        Block partner = ContainerUtils.getDoubleChestPartner(target);
        if (partner != null && chestLocker.isChestLocked(partner)) {
            parts.add(partner.getLocation());
        }
        if (parts.isEmpty()) {
            parts.add(target.getLocation());
        }
        return parts;
    }

    private void handleSetName(Player player, List<Location> parts, String name) {
        Location location = parts.get(0);
        ContainerNameManager.NameResult result = nameManager.setContainerName(location, player, name);
        if (result.isSuccess()) {
            for (Location other : parts.subList(1, parts.size())) {
                nameManager.setContainerName(other, player, name);
            }
        }

        messages.send(player, result.getMessageKey(),
                "name", name,
                "container", containerName(location),
                "details", result.getDetails() == null ? "" : result.getDetails(),
                "limit", result.getDetails() == null ? "" : result.getDetails());
    }

    private void handleRemoveName(Player player, List<Location> parts) {
        // Containers named before 3.1.1 can have the name on either half.
        Location location = parts.get(0);
        for (Location part : parts) {
            if (nameManager.hasCustomName(part)) {
                location = part;
                break;
            }
        }

        // Read the name before it is cleared, so the confirmation can still refer to it.
        String describedBefore = containerName(location);

        ContainerNameManager.NameResult result = nameManager.removeContainerName(location, player);
        if (result.isSuccess()) {
            for (Location part : parts) {
                if (nameManager.hasCustomName(part)) {
                    nameManager.removeContainerName(part, player);
                }
            }
        }

        messages.send(player, result.getMessageKey(),
                "container", result.isSuccess() ? describedBefore : containerName(location));
    }

    /**
     * The container's display name, or the generic word if it cannot be determined.
     */
    private String containerName(Location location) {
        String displayName = nameManager.getDisplayName(location);
        return displayName != null ? displayName : messages.raw("container_generic_name");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!(sender instanceof Player) || !sender.hasPermission("privatechest.rename")) {
            return TabUtils.none();
        }

        if (args.length == 1) {
            // Only the clearing keywords are suggested. A name is free text, so suggesting anything
            // else would just get in the way.
            return TabUtils.filter(CLEAR_KEYWORDS, args[0]);
        }

        return TabUtils.none();
    }
}
