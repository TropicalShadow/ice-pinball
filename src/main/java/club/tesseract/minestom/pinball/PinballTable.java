package club.tesseract.minestom.pinball;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.coordinate.Vec;
import net.minestom.server.instance.Instance;
import net.minestom.server.instance.InstanceContainer;
import net.minestom.server.instance.LightingChunk;
import net.minestom.server.instance.block.Block;

import java.util.List;

/**
 * Static geometry & tuning for the Ice Pinball table.
 * <p>
 * The table lives on a flat plane: X is "left/right" (lane width), Z is
 * "up/down the table" (0 = top/plunger lane, {@link #DRAIN_Z} = bottom/drain).
 * There is no real gravity on the ball - instead a constant velocity bias
 * is added towards +Z every tick ("gravity towards goal"), per the design:
 * nothing stops on its own, only collisions (walls/bumpers/flippers) and
 * that constant pull change its momentum.
 */
public final class PinballTable {

    private PinballTable() {}

    // --- World placement ---
    public static final int ORIGIN_X = 0;
    public static final int ORIGIN_Y = 40;
    public static final int ORIGIN_Z = 0;

    // --- Lane bounds (simulation space, relative to origin) ---
    public static final double MIN_X = -5.5;
    public static final double MAX_X = 5.5;
    public static final double TOP_Z = 1.0;     // plunger / launch lane
    public static final double DRAIN_Z = 21.0;  // crossing this = drained

    /**
     * The ball starts a few blocks below the top wall, not pinned right on
     * it - otherwise the plunger's "strong shove up-table" just slams the
     * ball into the top wall on tick one instead of actually travelling
     * up the lane first.
     */
    public static final double PLUNGER_SPAWN_Z = TOP_Z + 3.0;

    public static final double BALL_Y = ORIGIN_Y + 1.5;

    // --- Physics tuning ---
    public static final double GOAL_GRAVITY = 0.016;   // added to vz every tick
    public static final double MAX_SPEED = 0.9;         // per-tick speed clamp
    public static final double WALL_RESTITUTION = 0.96; // energy kept on wall bounce
    public static final double BUMPER_BOOST = 1.35;      // speed multiplier on bumper hit
    public static final double PLUNGER_LAUNCH_VZ = -0.75; // strong shove up-table (auto-respawn ball)

    // --- Spring-charge plunger (manual launch via holding jump/sneak) ---
    /** A tap launches at (roughly) this power - same floor as a real spring barely pulled. */
    public static final double PLUNGER_CHARGED_VZ_MIN = -0.4;
    /**
     * A fully-held charge launches at this power - stays under
     * {@link #MAX_SPEED} on purpose, since the per-tick speed clamp would
     * otherwise flatten any charge beyond 0.9 to the exact same speed,
     * erasing the "longer hold = harder push" feel entirely.
     */
    public static final double PLUNGER_CHARGED_VZ_MAX = -0.85;
    /** Below this hold, the charge doesn't even reach the minimum launch power. */
    public static final long PLUNGER_MIN_HOLD_MS = 80;
    /** Holding longer than this doesn't add any more power - fully charged. */
    public static final long PLUNGER_MAX_HOLD_MS = 1500;
    /** Caps simultaneous balls so multiball doesn't turn into unmanageable clutter. */
    public static final int MAX_BALLS_IN_PLAY = 4;

    public static final double FLIPPER_LAUNCH_SPEED = 0.95;
    public static final long FLIPPER_ACTIVE_MS = 180;
    public static final long FLIPPER_COOLDOWN_MS = 320;

    public static final int STARTING_LIVES = 3;

    public static List<Bumper> bumpers() {
        return List.of(
                new Bumper(-2.5, 7, 1.1, 100),
                new Bumper(2.5, 7, 1.1, 100),
                new Bumper(0, 10.5, 1.3, 250),
                new Bumper(-3.2, 14, 1.0, 150),
                new Bumper(3.2, 14, 1.0, 150)
        );
    }

    public static Flipper leftFlipper() {
        return new Flipper(Flipper.Side.LEFT, -2.6, DRAIN_Z - 2.0, 2.4, 1.4,
                new Vec(0.55, 0, -PinballTable.FLIPPER_LAUNCH_SPEED));
    }

    public static Flipper rightFlipper() {
        return new Flipper(Flipper.Side.RIGHT, 2.6, DRAIN_Z - 2.0, 2.4, 1.4,
                new Vec(-0.55, 0, -PinballTable.FLIPPER_LAUNCH_SPEED));
    }

    // --- Flipper paddle visuals: hinge position + rest/active swing angle ---
    public static final float LEFT_FLIPPER_REST_YAW = -35f;
    public static final float LEFT_FLIPPER_ACTIVE_YAW = 35f;
    // Right was visually ~180 degrees off from the (correctly mirrored on
    // paper) 35/-35 values - reported directly from a live client test,
    // not re-derived from more geometry reasoning this time. Adding 180
    // flips the paddle to the other end of the same rotation axis without
    // touching the translation/reach fix (which wasn't reported as wrong).
    public static final float RIGHT_FLIPPER_REST_YAW = 35f + 180f;
    public static final float RIGHT_FLIPPER_ACTIVE_YAW = -35f + 180f;

    public static Pos leftFlipperPivot() {
        return worldPos(-4.0, DRAIN_Z - 2.0);
    }

    public static Pos rightFlipperPivot() {
        return worldPos(4.0, DRAIN_Z - 2.0);
    }

    public static Pos plungerSpawn() {
        return worldPos(0, PLUNGER_SPAWN_Z);
    }

    public static Pos worldPos(double x, double z) {
        return new Pos(ORIGIN_X + x, BALL_Y, ORIGIN_Z + z);
    }

    /** Wall height: 2 blocks, bracketing the ball's flight height (airY + 1.5). */
    public static final int WALL_HEIGHT = 2;
    /** Bumpers render as short glowing posts this tall. */
    public static final int BUMPER_HEIGHT = 1;

    /** Builds the Ice Pinball table: floor, side/top rail walls, and bumper posts. */
    public static void generate(InstanceContainer instance) {
        // Real light computation (proper sky/block light propagation,
        // relight()-able) instead of the default DynamicChunk, which
        // doesn't track light at all - without this the table is pitch
        // black for players since nothing emits light.
        instance.setChunkSupplier(LightingChunk::new);

        int floorY = ORIGIN_Y - 1;
        int airY = ORIGIN_Y;
        // One block outside the collision bound, so the ball's physics
        // boundary (MIN_X/MAX_X/TOP_Z) sits right against the visible
        // rail instead of clipping into it.
        int wallMinX = (int) Math.floor(MIN_X) - 1;
        int wallMaxX = (int) Math.ceil(MAX_X) + 1;
        int wallTopZ = (int) Math.floor(TOP_Z) - 1;
        int wallBottomZ = (int) Math.ceil(DRAIN_Z) + 1; // rails run a bit past the drain too
        List<Bumper> bumpers = bumpers();

        instance.setGenerator(unit -> {
            var start = unit.absoluteStart();
            var size = unit.size();
            for (int x = 0; x < size.blockX(); x++) {
                for (int z = 0; z < size.blockZ(); z++) {
                    int worldX = start.blockX() + x;
                    int worldZ = start.blockZ() + z;
                    unit.modifier().setBlock(worldX, floorY, worldZ, Block.PACKED_ICE);
                    unit.modifier().setBlock(worldX, airY, worldZ, Block.AIR);

                    boolean onSideWall = (worldX == wallMinX || worldX == wallMaxX)
                            && worldZ >= wallTopZ && worldZ <= wallBottomZ;
                    boolean onTopWall = worldZ == wallTopZ && worldX >= wallMinX && worldX <= wallMaxX;
                    if (onSideWall || onTopWall) {
                        for (int h = 0; h < WALL_HEIGHT; h++) {
                            unit.modifier().setBlock(worldX, airY + h, worldZ, Block.LIGHT_BLUE_STAINED_GLASS);
                        }
                    }

                    for (Bumper bumper : bumpers) {
                        // Ball.tick()'s collision math compares the ball's
                        // continuous position against bumper.x()/z()
                        // directly - the true collision circle is centered
                        // there. A placed block spans [worldX, worldX+1],
                        // so its CENTER (worldX+0.5) is what actually sits
                        // at that circle's radius, not its corner
                        // (worldX itself) - testing the corner rendered
                        // the visible bumper shifted half a block off from
                        // where the ball really bounces.
                        double dx = (worldX + 0.5) - bumper.x();
                        double dz = (worldZ + 0.5) - bumper.z();
                        if (Math.hypot(dx, dz) <= bumper.radius()) {
                            for (int h = 0; h < BUMPER_HEIGHT; h++) {
                                unit.modifier().setBlock(worldX, airY + h, worldZ, Block.SEA_LANTERN);
                            }
                        }
                    }
                }
            }
        });
    }

    /**
     * Forces a full relight of every currently-loaded chunk in the
     * instance - call once chunks around the table are actually loaded
     * (e.g. from PlayerSpawnEvent), since a bare generate() call alone
     * doesn't compute light for chunks that load lazily afterwards.
     */
    public static void relight(Instance instance) {
        LightingChunk.relight(instance, instance.getChunks());
    }

}
