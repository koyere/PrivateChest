package me.tuplugin.privatechest;

import me.tuplugin.privatechest.storage.PersistenceQueue;
import me.tuplugin.privatechest.storage.TrustSource;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Trust relations between container owners and the players they grant access to.
 *
 * <p>As of 3.0 every mutation reports itself to the persistence worker, so commands no longer trigger
 * a full data rewrite, and trust is stored correctly on both backends.</p>
 */
public class TrustManager implements TrustSource {

    /** Owner UUID string to the set of UUID strings they trust. */
    private final Map<String, Set<String>> trustRelations = new ConcurrentHashMap<>();

    private static final long OFFLINE_NAME_TTL_NANOS = TimeUnit.MINUTES.toNanos(10);

    private final Map<UUID, CachedName> offlineNames = new ConcurrentHashMap<>();

    private static TrustManager instance;
    private final PrivateChest plugin;

    private volatile PersistenceQueue persistence;

    public TrustManager(PrivateChest plugin) {
        this.plugin = plugin;
        instance = this;
    }

    public static TrustManager getInstance() {
        return instance;
    }

    public void setPersistence(PersistenceQueue persistence) {
        this.persistence = persistence;
    }

    // --- Mutations ---

    /**
     * Grants a player access to the owner's containers.
     *
     * @return false if the relation already existed
     */
    public boolean trustPlayer(Player owner, Player trusted) {
        if (owner == null || trusted == null) {
            return false;
        }
        return trustPlayer(owner.getUniqueId().toString(), trusted.getUniqueId().toString());
    }

    /**
     * Grants a player access using UUID strings.
     *
     * @return false if the relation already existed, or the owner and target are the same player
     */
    public boolean trustPlayer(String ownerUUID, String trustedUUID) {
        if (ownerUUID == null || trustedUUID == null || ownerUUID.equals(trustedUUID)) {
            return false;
        }

        // Adding and removing both run inside the map's lock for this owner. Otherwise a removal that
        // empties the list could discard it just as another thread adds to it.
        AtomicBoolean added = new AtomicBoolean();
        trustRelations.compute(ownerUUID, (owner, existing) -> {
            Set<String> trusted = existing == null ? ConcurrentHashMap.newKeySet() : existing;
            added.set(trusted.add(trustedUUID));
            return trusted;
        });

        if (added.get()) {
            markDirty(ownerUUID);
        }
        return added.get();
    }

    /**
     * Revokes a player's access.
     *
     * @return false if the relation did not exist
     */
    public boolean untrustPlayer(Player owner, Player trusted) {
        if (owner == null || trusted == null) {
            return false;
        }
        return untrustPlayer(owner.getUniqueId().toString(), trusted.getUniqueId().toString());
    }

    /**
     * Revokes a player's access using UUID strings.
     *
     * @return false if the relation did not exist
     */
    public boolean untrustPlayer(String ownerUUID, String trustedUUID) {
        if (ownerUUID == null || trustedUUID == null) {
            return false;
        }

        AtomicBoolean removed = new AtomicBoolean();
        trustRelations.computeIfPresent(ownerUUID, (owner, trusted) -> {
            removed.set(trusted.remove(trustedUUID));
            return trusted.isEmpty() ? null : trusted;
        });

        if (removed.get()) {
            markDirty(ownerUUID);
        }
        return removed.get();
    }

    /**
     * Drops an owner's entire trusted list.
     *
     * @return the number of relations removed
     */
    public int removeOwner(String ownerUUID) {
        if (ownerUUID == null) {
            return 0;
        }
        Set<String> removed = trustRelations.remove(ownerUUID);
        if (removed == null || removed.isEmpty()) {
            return 0;
        }
        markDirty(ownerUUID);
        return removed.size();
    }

    /**
     * Removes a player from the system entirely, both as an owner and as a trusted player.
     */
    public void removePlayerCompletely(String playerUUID) {
        if (playerUUID == null) {
            return;
        }

        removeOwner(playerUUID);

        for (String ownerUUID : owners()) {
            untrustPlayer(ownerUUID, playerUUID);
        }
    }

    // --- Queries ---

    public boolean isTrusted(Player owner, Player accessor) {
        if (owner == null || accessor == null) {
            return false;
        }
        return isTrusted(owner.getUniqueId().toString(), accessor.getUniqueId().toString());
    }

    public boolean isTrusted(String ownerUUID, String accessorUUID) {
        if (ownerUUID == null || accessorUUID == null) {
            return false;
        }
        if (ownerUUID.equals(accessorUUID)) {
            return true;
        }
        Set<String> trusted = trustRelations.get(ownerUUID);
        return trusted != null && trusted.contains(accessorUUID);
    }

    public Set<String> getTrustedPlayers(Player owner) {
        return owner == null ? new HashSet<>() : getTrustedPlayers(owner.getUniqueId().toString());
    }

    public Set<String> getTrustedPlayers(String ownerUUID) {
        if (ownerUUID == null) {
            return new HashSet<>();
        }
        Set<String> trusted = trustRelations.get(ownerUUID);
        return trusted == null ? new HashSet<>() : new HashSet<>(trusted);
    }

    /**
     * Owners who trust the given player.
     */
    public Set<String> getOwnersTrusting(String trustedUUID) {
        if (trustedUUID == null) {
            return new HashSet<>();
        }
        Set<String> owners = new HashSet<>();
        for (Map.Entry<String, Set<String>> entry : trustRelations.entrySet()) {
            if (entry.getValue().contains(trustedUUID)) {
                owners.add(entry.getKey());
            }
        }
        return owners;
    }

    public Set<String> getOwnersTrusting(Player trustedPlayer) {
        return trustedPlayer == null ? new HashSet<>() : getOwnersTrusting(trustedPlayer.getUniqueId().toString());
    }

    /**
     * Snapshot of every owner that has a trusted list. Safe to iterate while mutating.
     */
    public Set<String> owners() {
        return new HashSet<>(trustRelations.keySet());
    }

    /**
     * Total number of individual trust relations.
     */
    public int getTotalTrustCount() {
        int total = 0;
        for (Set<String> trusted : trustRelations.values()) {
            total += trusted.size();
        }
        return total;
    }

    /**
     * Read-only view of all relations.
     */
    public Map<String, Set<String>> view() {
        return Collections.unmodifiableMap(trustRelations);
    }

    // --- Persistence hooks ---

    /**
     * Replaces all relations with freshly loaded data, without marking anything dirty.
     */
    public void loadAll(Map<String, Set<String>> loaded) {
        trustRelations.clear();
        if (loaded == null) {
            return;
        }
        for (Map.Entry<String, Set<String>> entry : loaded.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            Set<String> trusted = ConcurrentHashMap.newKeySet();
            trusted.addAll(entry.getValue());
            trustRelations.put(entry.getKey(), trusted);
        }
    }

    @Override
    public Set<String> getTrustedSnapshot(String ownerUuid) {
        return getTrustedPlayers(ownerUuid);
    }

    @Override
    public Map<String, Set<String>> snapshotAllTrust() {
        Map<String, Set<String>> copy = new HashMap<>(trustRelations.size() * 2);
        for (Map.Entry<String, Set<String>> entry : trustRelations.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                copy.put(entry.getKey(), new HashSet<>(entry.getValue()));
            }
        }
        return copy;
    }

    private void markDirty(String ownerUUID) {
        PersistenceQueue queue = this.persistence;
        if (queue != null) {
            queue.markTrustDirty(ownerUUID);
        }
    }

    // --- Helpers ---

    /**
     * Best-effort player name for a UUID, for display in trust lists and denial messages.
     *
     * <p>The name of an offline player may have to be read from their data file. This is asked on every
     * denied click and every keystroke of tab completion, on a server thread, so the answer is kept for
     * a while. Online players are always answered live.</p>
     */
    public String getPlayerName(String uuid) {
        if (uuid == null) {
            return null;
        }

        try {
            UUID parsed = UUID.fromString(uuid);
            Player online = Bukkit.getPlayer(parsed);
            if (online != null) {
                offlineNames.remove(parsed);
                return online.getName();
            }

            long now = System.nanoTime();
            CachedName cached = offlineNames.get(parsed);
            if (cached == null || cached.isExpired(now)) {
                cached = new CachedName(Bukkit.getOfflinePlayer(parsed).getName(), now);
                offlineNames.put(parsed, cached);
            }
            return cached.name;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Drops expired names, so the cache does not grow with every player ever looked up.
     */
    public void purgeExpiredNames() {
        long now = System.nanoTime();
        offlineNames.values().removeIf(cached -> cached.isExpired(now));
    }

    private static final class CachedName {
        /** Null when the server does not know the player, which is as slow to find out as a name. */
        private final String name;
        private final long readAt;

        private CachedName(String name, long readAt) {
            this.name = name;
            this.readAt = readAt;
        }

        private boolean isExpired(long now) {
            return now - readAt > OFFLINE_NAME_TTL_NANOS;
        }
    }
}
