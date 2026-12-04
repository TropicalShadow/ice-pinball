package club.tesseract.minestom.pinball;

import net.minestom.server.instance.Instance;
import net.minestom.testing.Env;
import net.minestom.testing.EnvTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The actual "zero friction" physics: gravity-toward-goal never stops on
 * its own, walls/bumpers only change momentum via reflection, bumpers
 * score, and crossing the drain line ends the ball. Run against a real
 * {@link Ball} entity ticking inside a real Minestom instance.
 */
@EnvTest
class BallPhysicsTest {

    private Ball spawnBall(Env env, Instance instance) {
        Ball ball = new Ball();
        ball.setInstance(instance, PinballTable.plungerSpawn()).join();
        ball.placeAt(0, PinballTable.PLUNGER_SPAWN_Z);
        return ball;
    }

    @Test
    void launchGivesStrongUpTableVelocityAndGravityErodesIt(Env env) {
        Instance instance = env.createFlatInstance();
        Ball ball = spawnBall(env, instance);
        PinballGame game = new PinballGame(instance);

        ball.launchFromPlunger();
        assertEquals(PinballTable.PLUNGER_LAUNCH_VZ, ball.vz(), 1e-9);

        double firstVz = ball.vz();
        ball.tick(game);
        // Gravity is added every tick (never decays on its own otherwise).
        assertEquals(firstVz + PinballTable.GOAL_GRAVITY, ball.vz(), 1e-9);
    }

    @Test
    void neverStopsOnItsOwnAcrossManyTicksWithNoObstacles(Env env) {
        Instance instance = env.createFlatInstance();
        Ball ball = spawnBall(env, instance);
        PinballGame game = new PinballGame(instance);

        ball.setVelocity2D(0.1, 0.1);
        for (int i = 0; i < 20; i++) {
            ball.tick(game);
            // Speed should never spontaneously drop to (near) zero absent a
            // collision - that's the whole "zero friction" premise.
            assertTrue(Math.hypot(ball.vx(), ball.vz()) > 0.001,
                    "ball lost momentum on its own at tick " + i);
        }
    }

    @Test
    void sideWallReflectsHorizontalVelocity(Env env) {
        Instance instance = env.createFlatInstance();
        Ball ball = spawnBall(env, instance);
        PinballGame game = new PinballGame(instance);

        // Start right at the wall's edge with a big rightward push, so this
        // single tick's integration is guaranteed to overshoot MAX_X.
        ball.placeAt(PinballTable.MAX_X - 0.05, PinballTable.TOP_Z + 5);
        ball.setVelocity2D(5.0, 0);
        ball.tick(game);
        assertTrue(ball.vx() < 0, "expected the wall to reverse vx, was " + ball.vx());
        assertEquals(PinballTable.MAX_X, ball.localX(), 1e-6);
    }

    @Test
    void bumperHitReflectsVelocityAndScores(Env env) {
        Instance instance = env.createFlatInstance();
        Ball ball = spawnBall(env, instance);
        PinballGame game = new PinballGame(instance);
        Bumper bumper = game.bumpers().get(0);

        // Start right at the bumper's edge, moving straight at its center,
        // fast enough that this single tick's integration reaches inside it.
        ball.placeAt(bumper.x() - bumper.radius() + 0.05, bumper.z());
        ball.setVelocity2D(1.0, 0);

        ball.tick(game);

        // A collision at tick-time scores and deflects (vx should no longer
        // be the raw +1.0 we set - either reflected or boosted/clamped).
        assertNotEquals(1.0, ball.vx(), 1e-6);
        assertTrue(ball.vx() < 0, "expected the bumper to bounce the ball back, vx=" + ball.vx());
        assertTrue(game.score() > 0, "bumper hit should have scored points");
        assertEquals(bumper.value(), game.score());
    }

    @Test
    void crossingDrainLineEndsTheBall(Env env) {
        Instance instance = env.createFlatInstance();
        Ball ball = spawnBall(env, instance);
        PinballGame game = new PinballGame(instance);

        ball.placeAt(0, PinballTable.DRAIN_Z - 0.05);
        ball.setVelocity2D(0, 1.0); // guaranteed to cross the drain line this tick

        boolean drained = ball.tick(game);
        assertTrue(drained);
    }

    @Test
    void flipperActiveWindowLaunchesBallWithFixedVector(Env env) {
        Instance instance = env.createFlatInstance();
        Ball ball = spawnBall(env, instance);
        PinballGame game = new PinballGame(instance);
        Flipper left = game.flippers().stream()
                .filter(f -> f.side() == Flipper.Side.LEFT).findFirst().orElseThrow();

        left.trigger(System.currentTimeMillis());
        ball.placeAt(-2.6, PinballTable.DRAIN_Z - 2.0); // inside the left flipper zone
        ball.setVelocity2D(0, 0); // small nudge; the flip should override whatever this was

        ball.tick(game);

        assertEquals(left.launchVector().x(), ball.vx(), 1e-6);
        assertEquals(left.launchVector().z(), ball.vz(), 1e-6);
    }
}
