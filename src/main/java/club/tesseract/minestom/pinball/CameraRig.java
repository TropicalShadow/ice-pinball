package club.tesseract.minestom.pinball;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.metadata.display.ItemDisplayMeta;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

import net.minestom.server.entity.Entity;

/**
 * Locks a spectating player's camera to a fixed point by riding them on an
 * invisible {@code item_display} entity. The camera angle is entirely
 * server-controlled (position/rotation of the rig entity) - the player has
 * no WASD/look control while mounted, which is exactly what a pinball
 * machine's single fixed viewing angle needs.
 * <p>
 * A second rig (different position/rotation) can be added later for an
 * alternate camera angle if time allows - swapping a player's vehicle is
 * all that's required.
 */
public final class CameraRig {

    private CameraRig() {}

    public static Entity spawn(Instance instance, Pos position) {
        Entity rig = new Entity(EntityType.ITEM_DISPLAY);
        ItemDisplayMeta meta = (ItemDisplayMeta) rig.getEntityMeta();
        meta.setItemStack(ItemStack.of(Material.AIR));
        rig.setInvisible(true);
        rig.setNoGravity(true);
        rig.setInstance(instance, position).join();
        return rig;
    }

    /**
     * Mounts {@code player} as a passenger of the rig so the camera is
     * fully server-controlled while they're riding it. Deliberately
     * ADVENTURE, not SPECTATOR - spectator mode has its own free-fly/
     * noclip camera semantics that fight the rig and gives an x-ray view
     * of the table; adventure mode has no such override, so the mount is
     * the only thing moving the player's view.
     */
    public static void attach(Player player, Entity rig) {
        player.setGameMode(GameMode.ADVENTURE);
        rig.addPassenger(player);
    }

    public static void detach(Player player) {
        Entity vehicle = player.getVehicle();
        if (vehicle != null) {
            vehicle.removePassenger(player);
        }
        player.setGameMode(GameMode.ADVENTURE);
    }
}
