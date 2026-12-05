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
        // Per Mojang's own display-entity spec, the model transform is
        // p' = translation + left_rotation*(scale*(right_rotation*p)),
        // where the raw block model's own local points p span [0,1] on
        // each axis (one corner, NOT the center, is the origin). That
        // means the corner p=(0,0,0) ALWAYS maps to exactly
        // (entityPos + translation), regardless of rotation - rotation
        // only swings the REST of the box around that one fixed corner.
        // So translation doesn't "center" anything; it picks which
        // corner is the hinge. For the paddle to hinge near its pivot and
        // reach INWARD (toward table center) at rest, the hinge-side
        // corner needs to be the one near the pivot, with the scaled box
        // extending toward center from there - and since the box only
        // ever extends in the model's local +X/+Y/+Z from whichever
        // corner translation picks, the LEFT and RIGHT flippers need
        // OPPOSITE translation.x signs to both reach inward from their
        // mirrored pivots (x=-4 outer-left, x=+4 outer-right) - using the
        // same translation for both (every previous attempt) is exactly
        // what kept breaking the mirroring.
        boolean reachesPositiveX = flipper.side() == Flipper.Side.LEFT;
        double translateX = reachesPositiveX ? 0 : -PADDLE_SCALE.x();
        meta.setTranslation(new Vec(translateX, -PADDLE_SCALE.y() / 2.0, -PADDLE_SCALE.z() / 2.0));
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
