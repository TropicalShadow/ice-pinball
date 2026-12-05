package club.tesseract.minestom.pinball;

import club.tesseract.minestom.utils.entity.NoPhysicsEntity;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.metadata.display.BlockDisplayMeta;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;

/**
 * Purely visual post for a {@link Bumper}: a {@code block_display} entity
 * sized and positioned from the bumper's exact float coordinates - not
 * snapped to the block grid at all.
 * <p>
 * This replaces an earlier per-block-cluster renderer that tested each
 * candidate block against the bumper's circle and lit up the ones that
 * fell inside it. For the small radii used here (1.0-1.3), that rounded
 * every bumper down to whichever single blocks happened to qualify -
 * typically a tiny, jagged handful of blocks (not remotely round), and
 * was ALSO repeatedly wrong about which point of each block to test
 * (corner vs. center), causing a string of half-block visual/collision
 * mismatches. A display entity has no grid to round to: its position and
 * scale are exact floats, so it can be centered and sized to match
 * {@link Ball#tick}'s circular collision check for any radius, exactly,
 * every time - the alignment bug class this replaces can't recur.
 */
public class BumperVisual {

    /** How tall the post stands above the floor. */
    private static final float HEIGHT = 1.1f;
    /** How long the hit-flash lasts before reverting to the idle look. */
    private static final long FLASH_MS = 150;

    private static final Block IDLE_BLOCK = Block.SEA_LANTERN;
    private static final Block FLASH_BLOCK = Block.SHROOMLIGHT;

    private final Bumper bumper;
    private NoPhysicsEntity entity;
    private long flashUntilMs = 0;
    private boolean flashing = false;

    public BumperVisual(Bumper bumper) {
        this.bumper = bumper;
    }

    public void spawn(Instance instance) {
        entity = new NoPhysicsEntity(EntityType.BLOCK_DISPLAY);
        BlockDisplayMeta meta = (BlockDisplayMeta) entity.getEntityMeta();
        meta.setBlockState(IDLE_BLOCK);

        float diameter = (float) (bumper.radius() * 2);
        Vec scale = new Vec(diameter, HEIGHT, diameter);
        meta.setScale(scale);
        // The raw block model's local origin is one CORNER, not the
        // center (see the display-entity transform note in the
        // minestom-server-development skill) - centering the X/Z
        // footprint on the bumper's own (x, z) means offsetting by half
        // the scaled size on those two axes. Y is left un-offset on
        // purpose so the post stands ON the floor and grows upward,
        // instead of being centered through it (and half-buried).
        meta.setTranslation(new Vec(-scale.x() / 2.0, 0, -scale.z() / 2.0));
        entity.setGlowing(true);

        // Floor level (ORIGIN_Y), NOT PinballTable.worldPos's BALL_Y -
        // worldPos() is the ball's flight height, not where a post
        // standing on the floor should be anchored.
        Pos pos = new Pos(
                PinballTable.ORIGIN_X + bumper.x(),
                PinballTable.ORIGIN_Y,
                PinballTable.ORIGIN_Z + bumper.z());
        entity.setInstance(instance, pos).join();
    }

    public void remove() {
        if (entity != null) {
            entity.remove();
            entity = null;
        }
    }

    /** Call from {@link PinballGame#onBumperHit} - starts a brief hit flash. */
    public void flash(long nowMs) {
        flashUntilMs = nowMs + FLASH_MS;
    }

    /** Call every game tick; reverts the flash once it expires. */
    public void tick(long nowMs) {
        if (entity == null) return;
        boolean shouldFlash = nowMs < flashUntilMs;
        if (shouldFlash == flashing) return;
        flashing = shouldFlash;
        BlockDisplayMeta meta = (BlockDisplayMeta) entity.getEntityMeta();
        meta.setBlockState(shouldFlash ? FLASH_BLOCK : IDLE_BLOCK);
    }
}
