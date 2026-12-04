package club.tesseract.minestom.pinball;

import club.tesseract.minestom.utils.entity.NoPhysicsEntity;
import club.tesseract.minestom.utils.math.Quaternion;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.metadata.display.BlockDisplayMeta;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.block.Block;

/**
 * Purely visual paddle for a {@link Flipper}: a stretched {@code
 * block_display} entity (scaled on one axis) that rotates about its pivot
 * to mirror the logic flipper's active/idle state. It does no collision
 * itself - {@link Flipper} + {@link Ball} own gameplay, this just has to
 * look right.
 */
public class FlipperVisual {

    private static final Vec PADDLE_SCALE = new Vec(2.6, 0.4, 0.6);
    private static final int INTERPOLATION_TICKS = 3;

    private final Flipper flipper;
    private final Pos pivot;
    private final float restAngleDeg;
    private final float activeAngleDeg;

    private NoPhysicsEntity entity;
    private boolean lastActive = false;

    /**
     * @param pivot          world position of the hinge the paddle swings from
     * @param restAngleDeg   yaw (degrees) the paddle rests at when idle
     * @param activeAngleDeg yaw (degrees) the paddle swings to when flipped
     */
    public FlipperVisual(Flipper flipper, Pos pivot, float restAngleDeg, float activeAngleDeg) {
        this.flipper = flipper;
        this.pivot = pivot;
        this.restAngleDeg = restAngleDeg;
        this.activeAngleDeg = activeAngleDeg;
    }

    public void spawn(Instance instance) {
        entity = new NoPhysicsEntity(EntityType.BLOCK_DISPLAY);
        BlockDisplayMeta meta = (BlockDisplayMeta) entity.getEntityMeta();
        meta.setBlockState(flipper.side() == Flipper.Side.LEFT ? Block.RED_CONCRETE : Block.BLUE_CONCRETE);
        meta.setScale(PADDLE_SCALE);
        // Shift the unit cube so it extends outward from the pivot (its
        // local origin) along its LONG axis (X, 2.6 wide) instead of being
        // centered on it - that's what makes rotating "about the pivot"
        // look like a flipper swing, not a spin in place. The direction
        // must mirror by side: each pivot sits at the OUTER wall (left at
        // x=-4, right at x=+4), so the paddle has to reach back TOWARD the
        // table center (+X for the left flipper, -X for the right one) -
        // using the same sign for both (the previous bug) pointed one of
        // the two paddles the wrong way.
        double reachSign = flipper.side() == Flipper.Side.LEFT ? 1.0 : -1.0;
        meta.setTranslation(new Vec(reachSign * PADDLE_SCALE.x() / 2.0, 0, 0));
        meta.setTransformationInterpolationDuration(INTERPOLATION_TICKS);
        applyRotation(restAngleDeg, meta);
        entity.setInstance(instance, pivot).join();
    }

    public void remove() {
        if (entity != null) {
            entity.remove();
            entity = null;
        }
    }

    /** Call every tick; only pushes a new rotation when the active state flips. */
    public void tick(long nowMs) {
        if (entity == null) return;
        boolean active = flipper.isActive(nowMs);
        if (active == lastActive) return;
        lastActive = active;

        BlockDisplayMeta meta = (BlockDisplayMeta) entity.getEntityMeta();
        meta.setPosRotInterpolationDuration(INTERPOLATION_TICKS);
        applyRotation(active ? activeAngleDeg : restAngleDeg, meta);
    }

    private void applyRotation(float angleDeg, BlockDisplayMeta meta) {
        float rad = (float) Math.toRadians(angleDeg);
        Quaternion rotation = Quaternion.fromAxisAngle(new Vec(0, 1, 0), rad);
        meta.setLeftRotation(rotation.getArray());
    }
}
