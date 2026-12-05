package club.tesseract.minestom.pinball;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Entity;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.entity.Player;
import net.minestom.server.entity.metadata.display.ItemDisplayMeta;
import net.minestom.server.instance.Instance;
import net.minestom.server.item.ItemStack;
import net.minestom.server.item.Material;

/**
 * Locks a spectating player's camera to a fixed point via
 * {@link Player#spectate(Entity)} - a packet-level "render my view from
 * this entity's eyes" camera lock, independent of gamemode and passenger/
 * vehicle relationships. The camera angle is entirely server-controlled
 * (position/rotation of the rig entity) - the player has no WASD/look
 * control while spectating it, which is exactly what a pinball machine's
 * single fixed viewing angle needs.
 * <p>
 * A second rig (different position/rotation) can be added later for an
 * alternate camera angle if time allows - calling {@code spectate} on a
 * different rig entity is all that's required.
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
     * Locks {@code player}'s camera to {@code rig}'s eyes. Deliberately
     * ADVENTURE, not SPECTATOR - spectator mode has its own free-fly/
     * noclip camera semantics that fight the locked view and gives an
     * x-ray view of the table; adventure mode has no such override.
     */
    public static void attach(Player player, Entity rig) {
        player.setGameMode(GameMode.ADVENTURE);
        player.spectate(rig);
    }

    public static void detach(Player player) {
        player.stopSpectating();
        player.setGameMode(GameMode.ADVENTURE);
    }
}
