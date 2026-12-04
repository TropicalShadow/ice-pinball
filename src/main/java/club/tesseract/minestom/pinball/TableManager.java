package club.tesseract.minestom.pinball;

import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.InstanceManager;
import net.minestom.server.utils.time.TimeUnit;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lobby logic: assigns connecting players to a table with a free flipper
 * slot, spinning up a brand new table+instance if every existing one is
 * full (capacity 2). Destroys a table's instance once both its players
 * have left, so idle tables don't linger.
 */
public class TableManager {

    private final InstanceManager instanceManager;
    private final List<PinballGame> tables = new CopyOnWriteArrayList<>();
    private final Map<UUID, PinballGame> byPlayer = new ConcurrentHashMap<>();

    public TableManager(InstanceManager instanceManager) {
        this.instanceManager = instanceManager;
    }

    /** Finds a table with room, or creates a fresh one, and seats the player at it. */
    public PinballGame join(Player player) {
        for (PinballGame table : tables) {
            if (!table.isFull()) {
                table.addPlayer(player);
                byPlayer.put(player.getUuid(), table);
                return table;
            }
        }

        InstanceContainer instance = instanceManager.createInstanceContainer();
        PinballTable.generate(instance);
        PinballGame table = new PinballGame(instance);
        table.start();
        tables.add(table);

        table.addPlayer(player);
        byPlayer.put(player.getUuid(), table);
        return table;
    }

    /** Removes the player from their table, tearing the table down if it's now empty. */
    public void leave(Player player) {
        PinballGame table = byPlayer.remove(player.getUuid());
        if (table == null) return;

        boolean empty = table.removePlayer(player);
        if (empty) {
            table.stop();
            tables.remove(table);
            // The disconnecting player can still be technically registered
            // in the instance at the point PlayerDisconnectEvent listeners
            // run (the engine removes them from it around the same time) -
            // unregistering synchronously here can throw "instance has
            // players inside". Poll for a few ticks instead of assuming a
            // fixed ordering; give up (and leak the empty instance rather
            // than crash) if it somehow never clears.
            pollUntilUnregistered(table.instance(), 0);
        }
    }

    private void pollUntilUnregistered(net.minestom.server.instance.Instance instance, int attempt) {
        if (!instance.getPlayers().isEmpty()) {
            if (attempt >= 20) return; // give up rather than retry forever
            MinecraftServer.getSchedulerManager().buildTask(() -> pollUntilUnregistered(instance, attempt + 1))
                    .delay(1, TimeUnit.SERVER_TICK).schedule();
            return;
        }
        instanceManager.unregisterInstance(instance);
    }

    public PinballGame tableOf(Player player) {
        return byPlayer.get(player.getUuid());
    }

    public void shutdown() {
        tables.forEach(PinballGame::stop);
        tables.clear();
        byPlayer.clear();
    }
}
