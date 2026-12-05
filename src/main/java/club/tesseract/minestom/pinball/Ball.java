package club.tesseract.minestom.pinball;

import club.tesseract.minestom.utils.entity.NoPhysicsEntity;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.metadata.display.BlockDisplayMeta;
import net.minestom.server.instance.block.Block;

import java.util.concurrent.ThreadLocalRandom;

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

    /** Scaled down from a full block so it reads as a ball, not a cube. */
    private static final Vec BALL_SCALE = new Vec(0.45, 0.45, 0.45);

    private double vx;
    private double vz;
    private double localX;
    private double localZ;
    /**
     * True from placement until {@link #launchFromPlunger} is called - a
     * waiting ball sits still (no gravity, no movement, can't drain) so a
     * freshly spawned/respawned ball doesn't silently auto-launch before
     * the player actually presses the plunger key.
     */
    private boolean waitingForLaunch = true;

    public Ball() {
        super(EntityType.BLOCK_DISPLAY);
        BlockDisplayMeta meta = (BlockDisplayMeta) getEntityMeta();
        // Bright saturated red against the pale packed-ice floor/walls -
        // Block.ICE (the original choice) was nearly invisible, barely
        // distinguishable in color/brightness from the floor it rolls on.
        meta.setBlockState(Block.REDSTONE_BLOCK);
        meta.setScale(BALL_SCALE);
        // Center the scaled-down cube on its position instead of leaving
        // it anchored at a corner.
        meta.setTranslation(new Vec(-BALL_SCALE.x() / 2.0, -BALL_SCALE.y() / 2.0, -BALL_SCALE.z() / 2.0));
        setGlowing(true); // outline always visible even if lighting is uneven
    }

    /** Places the ball at the given table-local coordinates (see {@link PinballTable}). */
    public void placeAt(double localX, double localZ) {
        this.localX = localX;
        this.localZ = localZ;
        teleport(PinballTable.worldPos(localX, localZ));
    }

    /** Launches with a fixed default power - used for the automatic ball that respawns after a drain. */
    public void launchFromPlunger() {
        launchFromPlunger(PinballTable.PLUNGER_LAUNCH_VZ);
    }

    /**
     * Launches with a caller-chosen power (negative = up-table), for the
     * manual hold-to-charge plunger - longer holds should pass a stronger
     * (more negative) {@code vz}.
     */
    public void launchFromPlunger(double vz) {
        // A real plunger lane confines the ball to a narrow channel along
        // one wall - this gives it a fixed, modest leftward bias (toward
        // the main field) instead of a random jitter. While the ball is
        // below PLUNGER_LANE_GAP_Z, the divider collision below keeps
        // bouncing it back into the lane, so it just rattles gently up the
        // channel; once it climbs above the gap (divider no longer
        // blocks), that same residual vx is what actually carries it off
        // the rail and into the field - without it, the ball would sail
        // straight up and back down the lane and never reach the table.
        this.vx = -0.12;
        this.vz = vz;
        this.waitingForLaunch = false;
    }

    public boolean isWaitingForLaunch() {
        return waitingForLaunch;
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
        // Explicitly setting velocity (used directly by physics tests
        // that skip the plunger entirely) is as clear a signal as
        // launchFromPlunger that the ball is meant to be in motion now.
        this.waitingForLaunch = false;
    }

    /**
     * Advances the ball one tick: applies goal-gravity, integrates position,
     * resolves wall/bumper/flipper collisions. Returns true if the ball fell
     * into the drain this tick.
     */
    public boolean tick(PinballGame game) {
        if (waitingForLaunch) return false; // sitting on the plunger, untouched until launched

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

        // Plunger lane divider: a thin internal wall running up the
        // right-side launch channel, matching a real cabinet's plunger
        // lane, open only above PLUNGER_LANE_GAP_Z near the top so a
        // launched ball can roll off the rail into the main field. Which
        // side of it counts as "crossing" depends on which side the ball
        // started the tick on (same idea as the MIN_X/MAX_X wall checks
        // above, just for an internal boundary instead of the table edge).
        if (newZ < PinballTable.PLUNGER_LANE_GAP_Z) {
            if (localX >= PinballTable.PLUNGER_LANE_DIVIDER_X && newX < PinballTable.PLUNGER_LANE_DIVIDER_X) {
                newX = PinballTable.PLUNGER_LANE_DIVIDER_X;
                vx = -vx * PinballTable.WALL_RESTITUTION;
            } else if (localX < PinballTable.PLUNGER_LANE_DIVIDER_X && newX >= PinballTable.PLUNGER_LANE_DIVIDER_X) {
                newX = PinballTable.PLUNGER_LANE_DIVIDER_X;
                vx = -vx * PinballTable.WALL_RESTITUTION;
            }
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
                // Tiny jitter so a dead-center hit can't re-settle into
                // the same vx=0 symmetric trap launchFromPlunger() guards
                // against (e.g. bouncing between two symmetric bumpers).
                vx += ThreadLocalRandom.current().nextDouble(-0.015, 0.015);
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
