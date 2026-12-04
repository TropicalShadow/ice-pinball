package club.tesseract.minestom.module.impl;

import club.tesseract.minestom.module.Module;
import club.tesseract.minestom.module.ModuleHolder;
import club.tesseract.minestom.pinball.CameraRig;
import club.tesseract.minestom.pinball.Flipper;
import club.tesseract.minestom.pinball.PinballGame;
import club.tesseract.minestom.pinball.PinballTable;
import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.Player;
import net.minestom.server.event.GlobalEventHandler;
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent;
import net.minestom.server.event.player.PlayerDisconnectEvent;
import net.minestom.server.event.player.PlayerHandAnimationEvent;
import net.minestom.server.event.player.PlayerUseItemEvent;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.InstanceManager;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wires the Ice Pinball game into the server: creates the table instance,
 * spawns players into a fixed spectator camera above it, and binds
 * left/right click to the left/right flippers.
 */
public class PinballModule extends Module {

    /** Where the player's camera rig sits & looks from, above the whole table. */
    private static final Pos CAMERA_POS = PinballTable.worldPos(0, PinballTable.DRAIN_Z / 2.0)
            .add(0, 14, 0)
            .withView(90f, 0f); // pitch straight down

    private InstanceContainer instance;
    private PinballGame game;
    private final Map<UUID, Entity> cameraRigs = new HashMap<>();

    public PinballModule(ModuleHolder holder) {
        super(holder);
    }

    @Override
    public void initialise() {
        InstanceManager instanceManager = MinecraftServer.getInstanceManager();
        instance = instanceManager.createInstanceContainer();
        PinballTable.generate(instance);

        game = new PinballGame(instance);
        game.start();

        GlobalEventHandler events = MinecraftServer.getGlobalEventHandler();

        events.addListener(AsyncPlayerConfigurationEvent.class, event -> {
            Player player = event.getPlayer();
            event.setSpawningInstance(instance);
            player.setRespawnPoint(CAMERA_POS);
        });

        events.addListener(net.minestom.server.event.player.PlayerSpawnEvent.class, event -> {
            Player player = event.getPlayer();
            if (player.getInstance() != instance) return;

            // Give a dummy item so right-click reliably fires PlayerUseItemEvent.
            player.setItemInMainHand(ItemStack.of(Material.STICK));

            Entity rig = CameraRig.spawn(instance, CAMERA_POS);
            cameraRigs.put(player.getUuid(), rig);
            CameraRig.attach(player, rig);

            game.addPlayer(player);
        });

        events.addListener(PlayerHandAnimationEvent.class, event -> {
            // Left click / hand swing -> left flipper.
            game.triggerFlipper(Flipper.Side.LEFT);
        });

        events.addListener(PlayerUseItemEvent.class, event -> {
            // Right click with item in hand -> right flipper.
            game.triggerFlipper(Flipper.Side.RIGHT);
        });

        events.addListener(PlayerDisconnectEvent.class, event -> {
            Player player = event.getPlayer();
            game.removePlayer(player);
            Entity rig = cameraRigs.remove(player.getUuid());
            if (rig != null) {
                rig.remove();
            }
        });
    }

    @Override
    public void close() {
        if (game != null) {
            game.stop();
        }
        cameraRigs.values().forEach(Entity::remove);
        cameraRigs.clear();
    }
}
