package club.tesseract.minestom.module.impl;

import club.tesseract.minestom.module.Module;
import club.tesseract.minestom.module.ModuleHolder;
import club.tesseract.minestom.pinball.CameraRig;
import club.tesseract.minestom.pinball.Flipper;
import club.tesseract.minestom.pinball.PinballGame;
import club.tesseract.minestom.pinball.PinballTable;
import club.tesseract.minestom.pinball.TableManager;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.Player;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent;
import net.minestom.server.event.player.PlayerDisconnectEvent;
import net.minestom.server.event.player.PlayerHandAnimationEvent;
import net.minestom.server.event.player.PlayerInputEvent;
import net.minestom.server.event.player.PlayerSpawnEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wires Ice Pinball into the server: a {@link TableManager} seats each
 * connecting player at a table with a free flipper slot (spinning up a new
 * table/instance if every existing one is full, capacity 2 per table),
 * then locks their camera to a fixed rig above that table and binds
 * left/right click to whichever flipper they own on it.
 */
public class PinballModule extends Module {

    /** Camera offset above the table, looking almost straight down. */
    private static final Pos CAMERA_POS = PinballTable.worldPos(0, PinballTable.DRAIN_Z / 2.0)
            .add(0, 14, 0)
            // Pos#withView is (yaw, pitch), not (pitch, yaw) - pitch=90 is
            // straight down (fixed previously). Pitch EXACTLY 90 is also a
            // known gimbal-lock singularity for look-straight-down
            // cameras: yaw stops defining a horizontal facing direction
            // and only the camera's roll/up-vector is left, which several
            // engines (apparently including this one, per live testing)
            // resolve inconsistently right at that exact angle, flipping
            // the rendered view upside down. 89f is visually
            // indistinguishable from fully vertical but keeps yaw
            // well-defined, avoiding the singularity entirely.
            .withView(0f, 89f);

    private TableManager tableManager;
    private final Map<UUID, Entity> cameraRigs = new HashMap<>();

    public PinballModule(ModuleHolder holder) {
        super(holder);
    }

    /** Package-visible for tests; drives real event dispatch without a network client. */
    TableManager tableManager() {
        return tableManager;
    }

    int activeCameraRigCount() {
        return cameraRigs.size();
    }

    @Override
    public void initialise() {
        tableManager = new TableManager(MinecraftServer.getInstanceManager());

        GlobalEventHandler events = MinecraftServer.getGlobalEventHandler();

        events.addListener(AsyncPlayerConfigurationEvent.class, event -> {
            Player player = event.getPlayer();
            PinballGame table = tableManager.join(player);
            event.setSpawningInstance(table.instance());
            player.setRespawnPoint(CAMERA_POS);
        });

        events.addListener(PlayerSpawnEvent.class, event -> {
            Player player = event.getPlayer();
            PinballGame table = tableManager.tableOf(player);
            if (table == null || player.getInstance() != table.instance()) return;

            // Give a dummy item so right-click reliably fires PlayerUseItemEvent.
            player.setItemInMainHand(ItemStack.of(Material.STICK));

            // Scoreboard/chat packets are PLAY-state only - safe to send
            // now, but not during AsyncPlayerConfigurationEvent (see
            // PinballGame.addPlayer's javadoc).
            table.onPlayerReady(player);

            // Chunks only actually load (and get their light computed)
            // once a player is placed in the instance - relight now so
            // the table isn't pitch black for them.
            PinballTable.relight(table.instance());

            Entity rig = CameraRig.spawn(table.instance(), CAMERA_POS);
            cameraRigs.put(player.getUuid(), rig);
            CameraRig.attach(player, rig);
        });

        events.addListener(PlayerHandAnimationEvent.class, event ->
                routeClick(event.getPlayer(), Flipper.Side.LEFT));

        events.addListener(PlayerUseItemEvent.class, event ->
                routeClick(event.getPlayer(), Flipper.Side.RIGHT));

        events.addListener(PlayerInputEvent.class, event -> {
            PinballGame table = tableManager.tableOf(event.getPlayer());
            if (table == null) return;
            long now = System.currentTimeMillis();
            // Either jump or sneak charges/releases the same plunger -
            // whichever's comfortable to hold. hasPressed.../hasReleased...
            // fire exactly once on the tick the key state actually changes,
            // so this won't re-trigger every tick while held.
            if (event.hasPressedJumpKey() || event.hasPressedShiftKey()) {
                table.startChargingPlunger(now);
            }
            if (event.hasReleasedJumpKey() || event.hasReleasedShiftKey()) {
                table.releasePlunger(now);
            }
        });

        events.addListener(PlayerDisconnectEvent.class, event -> {
            Player player = event.getPlayer();
            tableManager.leave(player);
            Entity rig = cameraRigs.remove(player.getUuid());
            if (rig != null) {
                rig.remove();
            }
        });
    }

    private void routeClick(Player player, Flipper.Side side) {
        PinballGame table = tableManager.tableOf(player);
        if (table != null) {
            table.onPlayerClick(player, side);
        }
    }

    @Override
    public void close() {
        if (tableManager != null) {
            tableManager.shutdown();
        }
        cameraRigs.values().forEach(Entity::remove);
        cameraRigs.clear();
    }
}
