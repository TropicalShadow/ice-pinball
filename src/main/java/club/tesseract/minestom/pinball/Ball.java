package club.tesseract.minestom.pinball;

import club.tesseract.minestom.utils.entity.NoPhysicsEntity;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.metadata.display.BlockDisplayMeta;
import net.minestom.server.instance.block.Block;

/**
 * The pinball itself: a {@code block_display} entity with zero-friction
 * physics driven entirely by us. Nothing ever decays its velocity on its
 * own - only {@link PinballTable#GOAL_GRAVITY} (constant pull towards the
 * drain) and collisions (walls / bumpers / flippers) change it.
 * <p>
 * Authoritative position is kept in {@link #localX}/{@link #localZ}
 * fields, NOT re-derived from {@code getPosition()} each tick:
 * {@code Entity#teleport} is asynchronous, so re-reading the entity's
 * position on the very next tick can observe a stale (pre-teleport) value
 * and silently desync the simulation from what players see.
 */
public class Ball extends NoPhysicsEntity {

    private double vx;
    private double vz;
    private double localX;
    private double localZ;

    public Ball() {
        super(EntityType.BLOCK_DISPLAY);
        BlockDisplayMeta meta = (BlockDisplayMeta) getEntityMeta();
        meta.setBlockState(Block.ICE);
    }

    /** Places the ball at the given table-local coordinates (see {@link PinballTable}). */
    public void placeAt(double localX, double localZ) {
        this.localX = localX;
        this.localZ = localZ;
        teleport(PinballTable.worldPos(localX, localZ));
    }

    public void launchFromPlunger() {
        this.vx = 0;
        this.vz = PinballTable.PLUNGER_LAUNCH_VZ;
    }

    public double vx() {
        return vx;
    }

    public double vz() {
        return vz;
    }

    public double localX() {
        return localX;
    }

    public double localZ() {
        return localZ;
    }

    public void setVelocity2D(double vx, double vz) {
        this.vx = vx;
        this.vz = vz;
    }

    /**
     * Advances the ball one tick: applies goal-gravity, integrates position,
     * resolves wall/bumper/flipper collisions. Returns true if the ball fell
     * into the drain this tick.
     */
    public boolean tick(PinballGame game) {
        vz += PinballTable.GOAL_GRAVITY;

        double speed = Math.hypot(vx, vz);
        if (speed > PinballTable.MAX_SPEED) {
            double scale = PinballTable.MAX_SPEED / speed;
            vx *= scale;
            vz *= scale;
        }

        double newX = localX + vx;
        double newZ = localZ + vz;

        // Side walls - reflect X, lose a little energy.
        if (newX < PinballTable.MIN_X) {
            newX = PinballTable.MIN_X;
            vx = -vx * PinballTable.WALL_RESTITUTION;
        } else if (newX > PinballTable.MAX_X) {
            newX = PinballTable.MAX_X;
            vx = -vx * PinballTable.WALL_RESTITUTION;
        }

        // Top wall (plunger lane ceiling) - reflect Z.
        if (newZ < PinballTable.TOP_Z) {
            newZ = PinballTable.TOP_Z;
            vz = -vz * PinballTable.WALL_RESTITUTION;
        }

        for (Bumper bumper : game.bumpers()) {
            double dx = newX - bumper.x();
            double dz = newZ - bumper.z();
            double dist = Math.hypot(dx, dz);
            if (dist < bumper.radius() && dist > 1.0e-6) {
                double nx = dx / dist;
                double nz = dz / dist;
                // Push the ball back out to the bumper's edge.
                double overlap = bumper.radius() - dist;
                newX += nx * overlap;
                newZ += nz * overlap;
                // Reflect velocity about the bumper normal and boost it.
                double dot = vx * nx + vz * nz;
                vx = (vx - 2 * dot * nx) * PinballTable.BUMPER_BOOST;
                vz = (vz - 2 * dot * nz) * PinballTable.BUMPER_BOOST;
                game.addScore(bumper.value());
                game.onBumperHit(bumper);
            }
        }

        long now = System.currentTimeMillis();
        for (Flipper flipper : game.flippers()) {
            if (flipper.isActive(now) && flipper.contains(newX, newZ)) {
                Vec launch = flipper.launchVector();
                vx = launch.x();
                vz = launch.z();
                game.onFlip(flipper);
            }
        }

        localX = newX;
        localZ = newZ;

        if (localZ > PinballTable.DRAIN_Z) {
            return true;
        }

        teleport(PinballTable.worldPos(localX, localZ));
        return false;
    }
}
