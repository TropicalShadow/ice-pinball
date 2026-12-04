package club.tesseract.minestom.pinball;

import club.tesseract.minestom.utils.entity.NoPhysicsEntity;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.metadata.display.BlockDisplayMeta;
import net.minestom.server.instance.block.Block;

/**
 * The pinball itself: a {@code block_display} entity with zero-friction
 * physics driven entirely by us. Nothing ever decays its velocity on its
 * own - only {@link PinballTable#GOAL_GRAVITY} (constant pull towards the
 * drain) and collisions (walls / bumpers / flippers) change it.
 */
public class Ball extends NoPhysicsEntity {

    private double vx;
    private double vz;

    public Ball() {
        super(EntityType.BLOCK_DISPLAY);
        BlockDisplayMeta meta = (BlockDisplayMeta) getEntityMeta();
        meta.setBlockState(Block.ICE);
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

        Pos pos = getPosition();
        double localX = pos.x() - PinballTable.ORIGIN_X;
        double localZ = pos.z() - PinballTable.ORIGIN_Z;

        localX += vx;
        localZ += vz;

        // Side walls - reflect X, lose a little energy.
        if (localX < PinballTable.MIN_X) {
            localX = PinballTable.MIN_X;
            vx = -vx * PinballTable.WALL_RESTITUTION;
        } else if (localX > PinballTable.MAX_X) {
            localX = PinballTable.MAX_X;
            vx = -vx * PinballTable.WALL_RESTITUTION;
        }

        // Top wall (plunger lane ceiling) - reflect Z.
        if (localZ < PinballTable.TOP_Z) {
            localZ = PinballTable.TOP_Z;
            vz = -vz * PinballTable.WALL_RESTITUTION;
        }

        for (Bumper bumper : game.bumpers()) {
            double dx = localX - bumper.x();
            double dz = localZ - bumper.z();
            double dist = Math.hypot(dx, dz);
            if (dist < bumper.radius() && dist > 1.0e-6) {
                double nx = dx / dist;
                double nz = dz / dist;
                // Push the ball back out to the bumper's edge.
                double overlap = bumper.radius() - dist;
                localX += nx * overlap;
                localZ += nz * overlap;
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
            if (flipper.isActive(now) && flipper.contains(localX, localZ)) {
                Vec launch = flipper.launchVector();
                vx = launch.x();
                vz = launch.z();
                game.onFlip(flipper);
            }
        }

        if (localZ > PinballTable.DRAIN_Z) {
            return true;
        }

        teleport(PinballTable.worldPos(localX, localZ));
        return false;
    }
}
