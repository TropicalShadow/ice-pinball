package club.tesseract.minestom.pinball;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.testing.Env;
import net.minestom.testing.EnvTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The lobby: table assignment, overflow into new tables, and instance
 * teardown once a table empties out.
 */
@EnvTest
class TableManagerTest {

    private static Player player(Env env, Instance seedInstance) {
        return env.createPlayer(seedInstance, new Pos(0, 42, 0));
    }

    @Test
    void firstTwoPlayersShareATable(Env env) {
        TableManager manager = new TableManager(MinecraftServer.getInstanceManager());
        Instance seed = env.createFlatInstance();
        Player p1 = player(env, seed);
        Player p2 = player(env, seed);

        PinballGame table1 = manager.join(p1);
        PinballGame table2 = manager.join(p2);

        assertSame(table1, table2, "a 2nd player should fill the 1st table's free slot");
        assertTrue(table1.isFull());
    }

    @Test
    void thirdPlayerGetsABrandNewTable(Env env) {
        TableManager manager = new TableManager(MinecraftServer.getInstanceManager());
        Instance seed = env.createFlatInstance();
        Player p1 = player(env, seed);
        Player p2 = player(env, seed);
        Player p3 = player(env, seed);

        PinballGame table1 = manager.join(p1);
        manager.join(p2);
        PinballGame table2 = manager.join(p3);

        assertNotSame(table1, table2);
        assertNotSame(table1.instance(), table2.instance(), "each table must be its own isolated instance");
    }

    @Test
    void leavingTableOfTwoPromotesTheOtherPlayer(Env env) {
        TableManager manager = new TableManager(MinecraftServer.getInstanceManager());
        Instance seed = env.createFlatInstance();
        Player p1 = player(env, seed);
        Player p2 = player(env, seed);
        manager.join(p1);
        PinballGame table = manager.join(p2);

        manager.leave(p1);
        assertFalse(table.isFull(), "table should have a free slot again after p1 left");
        assertSame(table, manager.tableOf(p2));
    }

    @Test
    void tableInstanceIsUnregisteredOnceEveryoneLeaves(Env env) {
        TableManager manager = new TableManager(MinecraftServer.getInstanceManager());
        Instance seed = env.createFlatInstance();
        Player p1 = player(env, seed);
        PinballGame table = manager.join(p1);
        Instance tableInstance = table.instance();

        assertTrue(MinecraftServer.getInstanceManager().getInstances().contains(tableInstance));

        manager.leave(p1);
        for (int i = 0; i < 25 && MinecraftServer.getInstanceManager().getInstances().contains(tableInstance); i++) {
            env.tick(); // the instance-unregister cleanup polls across a few ticks
        }

        assertNull(manager.tableOf(p1));
        assertFalse(MinecraftServer.getInstanceManager().getInstances().contains(tableInstance),
                "an empty table's instance should be unregistered, not leaked");
    }

    @Test
    void joiningAfterEveryoneLeftGetsAFreshTable(Env env) {
        TableManager manager = new TableManager(MinecraftServer.getInstanceManager());
        Instance seed = env.createFlatInstance();
        Player p1 = player(env, seed);
        PinballGame firstTable = manager.join(p1);
        manager.leave(p1);

        Player p2 = player(env, seed);
        PinballGame secondTable = manager.join(p2);

        assertNotSame(firstTable, secondTable);
        assertNotSame(firstTable.instance(), secondTable.instance());
    }
}
