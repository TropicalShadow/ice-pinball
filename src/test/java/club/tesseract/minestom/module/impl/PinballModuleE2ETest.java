package club.tesseract.minestom.module.impl;

import club.tesseract.minestom.module.ModuleHolder;
import club.tesseract.minestom.module.Module;
import club.tesseract.minestom.pinball.Flipper;
import club.tesseract.minestom.pinball.PinballGame;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.PlayerHand;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent;
import net.minestom.server.event.player.PlayerDisconnectEvent;
import net.minestom.server.event.player.PlayerHandAnimationEvent;
import net.minestom.server.event.player.PlayerSpawnEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.Material;
import net.minestom.testing.Env;
import net.minestom.testing.EnvTest;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Drives {@link PinballModule} through the exact same event dispatch a real
 * client connection produces (configuration -> spawn -> clicks ->
 * disconnect), without a network client. This is the closest thing to a
 * full end-to-end test runnable in-process: every listener the module
 * registers in {@code initialise()} actually fires.
 */
@EnvTest
class PinballModuleE2ETest {

    /** Minimal holder - this module doesn't look anything up on it. */
    private static final ModuleHolder NOOP_HOLDER = new ModuleHolder() {
        public void onStart() {}
        public void onStop() {}
        public <T extends Module> Optional<T> get(Class<T> type) { return Optional.empty(); }
        public boolean has(Class<? extends Module> type) { return false; }
        public <T extends Module> T register(T module) { return module; }
        public boolean unregister(Class<? extends Module> type) { return false; }
    };

    /** Simulates a real client fully connecting: config -> instance move -> spawn. */
    private static void connect(Env env, PinballModule module, Player player) {
        GlobalEventHandler events = MinecraftServer.getGlobalEventHandler();

        AsyncPlayerConfigurationEvent config = new AsyncPlayerConfigurationEvent(player, true);
        // AsyncPlayerConfigurationEvent must be dispatched from a virtual
        // thread (that's how the real connection pipeline calls it).
        runInVirtualThread(() -> events.call(config));

        // Minestom's test env runs its own additional logic around
        // AsyncPlayerConfigurationEvent that can override whatever
        // spawningInstance our module's listener set on the event object -
        // so don't trust config.getSpawningInstance() here, trust our
        // module's own bookkeeping instead (verified correct on its own by
        // PinballGameTest/TableManagerTest already).
        PinballGame table = module.tableManager().tableOf(player);
        assertNotNull(table, "module must have assigned a table during configuration");
        Instance target = table.instance();

        if (player.getInstance() != target) {
            player.setInstance(target, player.getPosition()).join();
        }
        // Entity/instance mutations in Minestom can be tick-deferred even
        // after their CompletableFuture resolves; tick once so getInstance()
        // and friends are guaranteed consistent before we fire the spawn event.
        env.tick();

        events.call(new PlayerSpawnEvent(player, target, true));
    }

    private static void runInVirtualThread(Runnable task) {
        try {
            Thread.ofVirtual().start(task).join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
    }

    private static void leftClick(Player player) {
        MinecraftServer.getGlobalEventHandler().call(new PlayerHandAnimationEvent(player, PlayerHand.MAIN));
    }

    private static void rightClick(Player player) {
        MinecraftServer.getGlobalEventHandler().call(
                new PlayerUseItemEvent(player, PlayerHand.MAIN, player.getItemInMainHand(), 0));
    }

    private static void disconnect(Player player) {
        MinecraftServer.getGlobalEventHandler().call(new PlayerDisconnectEvent(player));
    }

    @Test
    void connectingPlayerGetsLockedCameraAndAFlipperItem(Env env) {
        PinballModule module = new PinballModule(NOOP_HOLDER);
        module.initialise();

        Player player = env.createPlayer(env.createFlatInstance(), new Pos(0, 42, 0));
        connect(env, module, player);

        // Adventure, not spectator - spectator's free-fly/noclip camera
        // fights the rig and x-rays the table (see CameraRig.attach).
        assertEquals(GameMode.ADVENTURE, player.getGameMode());
        // CameraRig.attach uses Player.spectate(Entity), a packet-level
        // camera lock with no vehicle/passenger relationship to assert on -
        // the camera rig actually having been created and tracked is the
        // observable proxy for "the player is locked onto it".
        assertEquals(1, module.activeCameraRigCount());
        assertEquals(Material.STICK, player.getItemInMainHand().material());

        module.close();
    }

    @Test
    void soloPlayerControlsBothFlippersViaClicks(Env env) {
        PinballModule module = new PinballModule(NOOP_HOLDER);
        module.initialise();

        Player player = env.createPlayer(env.createFlatInstance(), new Pos(0, 42, 0));
        connect(env, module, player);

        PinballGame table = module.tableManager().tableOf(player);
        assertNotNull(table);

        leftClick(player);
        assertTrue(leftFlipper(table).isActive(System.currentTimeMillis()));

        rightClick(player);
        assertTrue(rightFlipper(table).isActive(System.currentTimeMillis()));

        module.close();
    }

    @Test
    void twoPlayersShareATableAndOnlyControlTheirOwnFlipper(Env env) {
        PinballModule module = new PinballModule(NOOP_HOLDER);
        module.initialise();

        Instance seed = env.createFlatInstance();
        Player p1 = env.createPlayer(seed, new Pos(0, 42, 0));
        Player p2 = env.createPlayer(seed, new Pos(0, 42, 0));
        connect(env, module, p1);
        connect(env, module, p2);

        PinballGame table = module.tableManager().tableOf(p1);
        assertSame(table, module.tableManager().tableOf(p2), "2nd player should join the 1st player's table");
        assertEquals(2, module.activeCameraRigCount());

        // p1 (left owner) right-clicking must NOT fire the right flipper (p2 owns it).
        rightClick(p1);
        assertFalse(rightFlipper(table).isActive(System.currentTimeMillis()));

        // p2 (right owner) actually right-clicking does fire it.
        rightClick(p2);
        assertTrue(rightFlipper(table).isActive(System.currentTimeMillis()));

        module.close();
    }

    @Test
    void disconnectFreesTheirSlotAndRemovesTheirCameraRig(Env env) {
        PinballModule module = new PinballModule(NOOP_HOLDER);
        module.initialise();

        Instance seed = env.createFlatInstance();
        Player p1 = env.createPlayer(seed, new Pos(0, 42, 0));
        Player p2 = env.createPlayer(seed, new Pos(0, 42, 0));
        connect(env, module, p1);
        connect(env, module, p2);
        assertEquals(2, module.activeCameraRigCount());

        disconnect(p1);
        assertEquals(1, module.activeCameraRigCount());
        assertNull(module.tableManager().tableOf(p1));

        // Remaining player promoted to full control.
        PinballGame table = module.tableManager().tableOf(p2);
        leftClick(p2);
        assertTrue(leftFlipper(table).isActive(System.currentTimeMillis()));

        disconnect(p2);
        assertEquals(0, module.activeCameraRigCount());
        assertNull(module.tableManager().tableOf(p2));

        module.close();
    }

    @Test
    void aThirdPlayerGetsTheirOwnTableNotTheFullOne(Env env) {
        PinballModule module = new PinballModule(NOOP_HOLDER);
        module.initialise();

        Instance seed = env.createFlatInstance();
        Player p1 = env.createPlayer(seed, new Pos(0, 42, 0));
        Player p2 = env.createPlayer(seed, new Pos(0, 42, 0));
        Player p3 = env.createPlayer(seed, new Pos(0, 42, 0));
        connect(env, module, p1);
        connect(env, module, p2);
        connect(env, module, p3);

        PinballGame fullTable = module.tableManager().tableOf(p1);
        PinballGame newTable = module.tableManager().tableOf(p3);
        assertNotSame(fullTable, newTable);
        assertEquals(3, module.activeCameraRigCount());

        module.close();
    }

    private static Flipper leftFlipper(PinballGame game) {
        return game.flippers().stream().filter(f -> f.side() == Flipper.Side.LEFT).findFirst().orElseThrow();
    }

    private static Flipper rightFlipper(PinballGame game) {
        return game.flippers().stream().filter(f -> f.side() == Flipper.Side.RIGHT).findFirst().orElseThrow();
    }
}
