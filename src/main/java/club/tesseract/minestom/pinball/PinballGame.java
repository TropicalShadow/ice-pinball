package club.tesseract.minestom.pinball;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.scoreboard.Sidebar;
import net.minestom.server.timer.Task;
import net.minestom.server.utils.time.TimeUnit;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Orchestrates a single Ice Pinball table: score, lives, the live ball and
 * the per-player sidebar. One {@code PinballGame} = one table/instance.
 */
public class PinballGame {

    private final Instance instance;
    private final List<Bumper> bumpers = PinballTable.bumpers();
    private final List<Flipper> flippers = List.of(PinballTable.leftFlipper(), PinballTable.rightFlipper());
    private final List<FlipperVisual> flipperVisuals = new java.util.ArrayList<>();
    private final CopyOnWriteArrayList<Player> players = new CopyOnWriteArrayList<>();

    private final Sidebar sidebar = new Sidebar(Component.text("Ice Pinball", NamedTextColor.AQUA));

    private Ball ball;
    private int score = 0;
    private int lives = PinballTable.STARTING_LIVES;
    private Task tickTask;
    private boolean gameOver = false;

    public PinballGame(Instance instance) {
        this.instance = instance;
        sidebar.createLine(new Sidebar.ScoreboardLine("score", Component.text("Score: 0"), 2));
        sidebar.createLine(new Sidebar.ScoreboardLine("lives", Component.text("Lives: " + lives), 1));
    }

    public List<Bumper> bumpers() {
        return bumpers;
    }

    public List<Flipper> flippers() {
        return flippers;
    }

    public void addPlayer(Player player) {
        players.add(player);
        sidebar.addViewer(player);
    }

    public void removePlayer(Player player) {
        players.remove(player);
        sidebar.removeViewer(player);
    }

    public void start() {
        spawnBall();

        flipperVisuals.add(new FlipperVisual(flippers.get(0), PinballTable.leftFlipperPivot(),
                PinballTable.LEFT_FLIPPER_REST_YAW, PinballTable.LEFT_FLIPPER_ACTIVE_YAW));
        flipperVisuals.add(new FlipperVisual(flippers.get(1), PinballTable.rightFlipperPivot(),
                PinballTable.RIGHT_FLIPPER_REST_YAW, PinballTable.RIGHT_FLIPPER_ACTIVE_YAW));
        flipperVisuals.forEach(v -> v.spawn(instance));

        tickTask = MinecraftServer.getSchedulerManager().buildTask(() -> {
            flipperVisuals.forEach(v -> v.tick(System.currentTimeMillis()));
            if (ball == null || gameOver) return;
            boolean drained = ball.tick(this);
            if (drained) onDrain();
        }).repeat(1, TimeUnit.SERVER_TICK).schedule();
    }

    public void stop() {
        if (tickTask != null) tickTask.cancel();
        if (ball != null) ball.remove();
        flipperVisuals.forEach(FlipperVisual::remove);
        players.forEach(sidebar::removeViewer);
    }

    public void triggerFlipper(Flipper.Side side) {
        for (Flipper flipper : flippers) {
            if (flipper.side() == side) {
                flipper.trigger(System.currentTimeMillis());
            }
        }
    }

    void addScore(int amount) {
        score += amount;
        sidebar.updateLineContent("score", Component.text("Score: " + score));
    }

    void onBumperHit(Bumper bumper) {
        // Hook for sound/particle juice later.
    }

    void onFlip(Flipper flipper) {
        // Hook for sound/particle juice later.
    }

    private void onDrain() {
        if (ball != null) {
            ball.remove();
            ball = null;
        }
        lives -= 1;
        sidebar.updateLineContent("lives", Component.text("Lives: " + Math.max(lives, 0)));

        if (lives <= 0) {
            gameOver = true;
            players.forEach(p -> p.sendMessage(Component.text(
                    "Game over! Final score: " + score, NamedTextColor.GOLD)));
            return;
        }
        spawnBall();
    }

    private void spawnBall() {
        ball = new Ball();
        ball.setInstance(instance, PinballTable.plungerSpawn()).join();
        ball.launchFromPlunger();
    }
}
