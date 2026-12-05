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
        // The raw block model's local origin is one CORNER, not the
        // center (see the display-entity transform note in the
        // minestom-server-development skill) - that corner always maps
        // to exactly (entityPos + translation), for ANY rotation, and
        // the rest of the box only ever swings around THAT fixed point.
        // Leaving translation.x at 0 pins the fixed corner exactly at
        // the pivot - a genuine, stable hinge point for any rotation
        // angle, confirmed by hand for both REST and ACTIVE yaw values:
        // rotating the local +X extent by each side's yaw (with RIGHT's
        // already offset +180 from LEFT's to flip which way it reaches)
        // produces perfectly mirrored endpoints about x=0. A PREVIOUS
        // attempt added an extra side-dependent translateX on top of
        // that already-correct +180 yaw mirroring - double-compensating
        // for the same mirror twice, which dragged the right paddle's
        // whole rendered position toward (and past) table center instead
        // of near its own pivot, as reported from a live screenshot.
        meta.setTranslation(new Vec(0, -PADDLE_SCALE.y() / 2.0, -PADDLE_SCALE.z() / 2.0));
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
