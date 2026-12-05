package club.tesseract.minestom.pinball;

import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.testing.Env;
import net.minestom.testing.EnvTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Flipper-ownership logic: solo control, 2-player split, promotion back to
 * solo on disconnect. Exercised against a real {@link PinballGame} with
 * real Minestom {@link Player} entities (via the Minestom testing env), not
 * mocks, so the Sidebar/viewer wiring is also exercised for real.
 */
@EnvTest
class PinballGameTest {

    private static Player player(Env env, Instance instance) {
        return env.createPlayer(instance, new Pos(0, 42, 0));
    }

    @Test
    void soloPlayerOwnsBothFlippers(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        Player solo = player(env, instance);

        assertFalse(game.isFull());
        game.addPlayer(solo);
        assertFalse(game.isFull()); // still room for a 2nd distinct player
        assertFalse(game.isEmpty());

        game.onPlayerClick(solo, Flipper.Side.LEFT);
        assertTrue(leftFlipper(game).isActive(System.currentTimeMillis()));

        game.onPlayerClick(solo, Flipper.Side.RIGHT);
        assertTrue(rightFlipper(game).isActive(System.currentTimeMillis()));
    }

    @Test
    void secondDistinctPlayerTakesRightFlipperAndTableBecomesFull(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        Player p1 = player(env, instance);
        Player p2 = player(env, instance);

        game.addPlayer(p1);
        game.addPlayer(p2);
        assertTrue(game.isFull());

        // p1 only owns left now.
        game.onPlayerClick(p1, Flipper.Side.LEFT);
        assertTrue(leftFlipper(game).isActive(System.currentTimeMillis()));

        resetFlippers(game);
        game.onPlayerClick(p1, Flipper.Side.RIGHT);
        assertFalse(rightFlipper(game).isActive(System.currentTimeMillis()),
                "p1 shouldn't be able to fire p2's flipper");

        // p2 only owns right.
        game.onPlayerClick(p2, Flipper.Side.RIGHT);
        assertTrue(rightFlipper(game).isActive(System.currentTimeMillis()));

        resetFlippers(game);
        game.onPlayerClick(p2, Flipper.Side.LEFT);
        assertFalse(leftFlipper(game).isActive(System.currentTimeMillis()),
                "p2 shouldn't be able to fire p1's flipper");
    }

    @Test
    void thirdDistinctPlayerCannotJoinAFullTable(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        game.addPlayer(player(env, instance));
        game.addPlayer(player(env, instance));

        assertTrue(game.isFull());
        assertThrows(IllegalStateException.class, () -> game.addPlayer(player(env, instance)));
    }

    @Test
    void remainingPlayerIsPromotedToFullControlWhenPartnerLeaves(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        Player p1 = player(env, instance);
        Player p2 = player(env, instance);
        game.addPlayer(p1);
        game.addPlayer(p2); // p1=left, p2=right

        boolean empty = game.removePlayer(p1);
        assertFalse(empty);
        assertFalse(game.isFull()); // room again for a new 2nd player

        // p2 should now own BOTH flippers.
        game.onPlayerClick(p2, Flipper.Side.LEFT);
        assertTrue(leftFlipper(game).isActive(System.currentTimeMillis()));
        resetFlippers(game);
        game.onPlayerClick(p2, Flipper.Side.RIGHT);
        assertTrue(rightFlipper(game).isActive(System.currentTimeMillis()));
    }

    @Test
    void tableIsEmptyOnlyAfterBothPlayersLeave(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        Player p1 = player(env, instance);
        Player p2 = player(env, instance);
        game.addPlayer(p1);
        game.addPlayer(p2);

        assertFalse(game.removePlayer(p1));
        assertTrue(game.removePlayer(p2));
        assertTrue(game.isEmpty());
    }

    @Test
    void scoringAccumulates(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        game.addScore(100);
        game.addScore(250);
        assertEquals(350, game.score());
    }

    @Test
    void releasingPlungerAddsAMultiballWithoutRemovingTheExistingOne(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        game.start(); // places the first ball, waiting on the plunger
        assertEquals(1, game.ballsInPlay());

        long now = System.currentTimeMillis();
        // The first release just launches the waiting starter ball - it
        // doesn't add a second one.
        game.startChargingPlunger(now);
        game.releasePlunger(now + 500);
        assertEquals(1, game.ballsInPlay(), "the first release launches the waiting ball, not adds one");

        // A second charge/release, now that nothing's waiting, is a
        // genuine multiball add.
        game.startChargingPlunger(now + 1000);
        game.releasePlunger(now + 1500);
        assertEquals(2, game.ballsInPlay(), "multiball: the charged launch should ADD a ball, not replace one");
        game.stop();
    }

    @Test
    void plungerChargeCapsAtMaxBallsInPlay(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        game.start();

        long now = System.currentTimeMillis();
        for (int i = 0; i < PinballTable.MAX_BALLS_IN_PLAY + 3; i++) {
            game.startChargingPlunger(now);
            game.releasePlunger(now + 500);
        }

        assertEquals(PinballTable.MAX_BALLS_IN_PLAY, game.ballsInPlay(),
                "shouldn't be able to pile up more balls than the cap");
        game.stop();
    }

    @Test
    void releasingWithoutHavingChargedDoesNothing(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        game.start();
        assertEquals(1, game.ballsInPlay());

        game.releasePlunger(System.currentTimeMillis()); // never called startChargingPlunger
        assertEquals(1, game.ballsInPlay(), "a release with no matching charge shouldn't launch anything");
        game.stop();
    }

    @Test
    void newlyPlacedBallDoesNotMoveUntilLaunched(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        game.start();

        Ball ball = game.balls().get(0);
        assertTrue(ball.isWaitingForLaunch(), "the starter ball should sit waiting, not auto-launch");
        double startZ = ball.localZ();

        env.tick(); // run the real scheduled tick task once
        assertEquals(startZ, ball.localZ(), 1e-9, "a waiting ball shouldn't move before being launched");

        long now = System.currentTimeMillis();
        game.startChargingPlunger(now);
        game.releasePlunger(now + 500);
        assertFalse(ball.isWaitingForLaunch(), "releasing the plunger should launch the waiting ball");

        game.stop();
    }

    @Test
    void gameOverThenRestartResetsScoreLivesAndPlacesWaitingBall(Env env) {
        Instance instance = env.createFlatInstance();
        PinballGame game = new PinballGame(instance);
        game.start();
        assertFalse(game.isGameOver());

        // Drain STARTING_LIVES balls in a row to trigger game over. Each
        // ball is teleported right next to the drain and given a strong
        // push straight into it; call onDrain() directly instead of
        // relying on the scheduled tick task's exact timing (not
        // guaranteed to run on any particular number of env.tick() calls).
        for (int life = 0; life < PinballTable.STARTING_LIVES; life++) {
            Ball ball = game.balls().get(0);
            ball.placeAt(0, PinballTable.DRAIN_Z - 0.5);
            ball.launchFromPlunger(1.0);
            boolean drained = ball.tick(game);
            assertTrue(drained, "ball should have crossed the drain line this tick");
            game.onDrain(java.util.List.of(ball));
        }

        assertTrue(game.isGameOver(), "should be game over after losing every life");
        assertEquals(0, game.ballsInPlay(), "no ball should be waiting while the game is over");

        game.restart();

        assertFalse(game.isGameOver());
        assertEquals(PinballTable.STARTING_LIVES, game.lives());
        assertEquals(0, game.score());
        assertEquals(1, game.ballsInPlay(), "restart should place a fresh waiting ball");

        game.stop();
    }

    private static Flipper leftFlipper(PinballGame game) {
        return game.flippers().stream().filter(f -> f.side() == Flipper.Side.LEFT).findFirst().orElseThrow();
    }

    private static Flipper rightFlipper(PinballGame game) {
        return game.flippers().stream().filter(f -> f.side() == Flipper.Side.RIGHT).findFirst().orElseThrow();
    }

    /** Flippers have a cooldown; wait it out so the next trigger() call is accepted fresh. */
    private static void resetFlippers(PinballGame game) {
        try {
            Thread.sleep(PinballTable.FLIPPER_COOLDOWN_MS + 10);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
