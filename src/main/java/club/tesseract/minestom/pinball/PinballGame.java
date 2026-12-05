package club.tesseract.minestom.pinball;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minestom.server.MinecraftServer;
import net.minestom.server.entity.Player;
import net.minestom.server.instance.Instance;
import net.minestom.server.scoreboard.Sidebar;
import net.minestom.server.timer.Task;
import net.minestom.server.utils.time.TimeUnit;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Orchestrates a single Ice Pinball table: score, lives, the live ball, the
 * per-player sidebar, and which of the (up to 2) connected players owns
 * which flipper.
 * <p>
 * Ownership: the first player to join owns BOTH flippers (full solo
 * control). When a second, distinct player joins, the right flipper is
 * handed to them, splitting control into co-op. If either player leaves,
 * the remaining one is promoted back to owning both flippers.
 */
public class PinballGame {

    private final Instance instance;
    private final List<Bumper> bumpers = PinballTable.bumpers();
    private final List<Flipper> flippers = List.of(PinballTable.leftFlipper(), PinballTable.rightFlipper());
    private final List<FlipperVisual> flipperVisuals = new ArrayList<>();
    private final Map<Bumper, BumperVisual> bumperVisuals = new HashMap<>();

    private final Sidebar sidebar = new Sidebar(Component.text("Ice Pinball", NamedTextColor.AQUA));

    private Player leftOwner;
    private Player rightOwner;

    private final List<Ball> balls = new ArrayList<>();
    private int score = 0;
    private int lives = PinballTable.STARTING_LIVES;
    private Task tickTask;
    private boolean gameOver = false;

    /** Set while any player is holding jump/sneak to charge the manual plunger; 0 = not charging. */
    private long plungerChargeStartMs = 0;

    public PinballGame(Instance instance) {
        this.instance = instance;
        sidebar.createLine(new Sidebar.ScoreboardLine("score", Component.text("Score: 0"), 2));
        sidebar.createLine(new Sidebar.ScoreboardLine("lives", Component.text("Lives: " + lives), 1));
    }

    public Instance instance() {
        return instance;
    }

    /** Package-visible for tests. */
    int score() {
        return score;
    }

    /** Package-visible for tests. */
    int lives() {
        return lives;
    }

    public List<Bumper> bumpers() {
        return bumpers;
    }

    public List<Flipper> flippers() {
        return flippers;
    }

    /** True once 2 distinct players already own a table - a 3rd can't join here. */
    public boolean isFull() {
        return leftOwner != null && rightOwner != null && leftOwner != rightOwner;
    }

    public boolean isEmpty() {
        return leftOwner == null;
    }

    /**
     * Adds a player to this table, assigning flipper ownership. Call only
     * when {@link #isFull()} is false.
     * <p>
     * Deliberately sends no packets: this runs during
     * {@code AsyncPlayerConfigurationEvent}, while the connection is still
     * in the SERVER_CONFIGURATION protocol state, which rejects PLAY-state
     * packets like the scoreboard sidebar and chat messages (Minestom
     * throws {@code IllegalStateException}). Call {@link #onPlayerReady}
     * once the player has actually reached PLAY state instead.
     */
    public void addPlayer(Player player) {
        if (leftOwner == null) {
            leftOwner = player;
            rightOwner = player; // solo: full control until someone else joins
        } else if (rightOwner == leftOwner) {
            rightOwner = player; // second distinct player takes the right side
        } else {
            throw new IllegalStateException("Table is already full");
        }
    }

    /**
     * Call once {@code player} has reached PLAY state (on
     * {@code PlayerSpawnEvent}) to add them as a sidebar viewer and
     * announce flipper ownership - both involve PLAY-state-only packets.
     */
    public void onPlayerReady(Player player) {
        sidebar.addViewer(player);
        broadcastOwners();
    }

    /**
     * Removes a player from this table. If the other slot still holds a
     * different player, they're promoted back to owning both flippers.
     * Returns true if the table is now empty (both slots cleared).
     */
    public boolean removePlayer(Player player) {
        sidebar.removeViewer(player);
        if (player == leftOwner && player == rightOwner) {
            leftOwner = null;
            rightOwner = null;
        } else if (player == leftOwner) {
            leftOwner = rightOwner; // promote remaining player to full control
        } else if (player == rightOwner) {
            rightOwner = leftOwner;
        }
        broadcastOwners();
        return isEmpty();
    }

    public void start() {
        spawnBall(PinballTable.PLUNGER_LAUNCH_VZ);

        flipperVisuals.add(new FlipperVisual(flippers.get(0), PinballTable.leftFlipperPivot(),
                PinballTable.LEFT_FLIPPER_REST_YAW, PinballTable.LEFT_FLIPPER_ACTIVE_YAW));
        flipperVisuals.add(new FlipperVisual(flippers.get(1), PinballTable.rightFlipperPivot(),
                PinballTable.RIGHT_FLIPPER_REST_YAW, PinballTable.RIGHT_FLIPPER_ACTIVE_YAW));
        flipperVisuals.forEach(v -> v.spawn(instance));

        for (Bumper bumper : bumpers) {
            BumperVisual visual = new BumperVisual(bumper);
            visual.spawn(instance);
            bumperVisuals.put(bumper, visual);
        }

        tickTask = MinecraftServer.getSchedulerManager().buildTask(() -> {
            long now = System.currentTimeMillis();
            flipperVisuals.forEach(v -> v.tick(now));
            bumperVisuals.values().forEach(v -> v.tick(now));
            if (gameOver) return;
            // Copy to avoid mutating balls while iterating it below.
            List<Ball> drained = new ArrayList<>();
            for (Ball b : balls) {
                if (b.tick(this)) drained.add(b);
            }
            if (!drained.isEmpty()) onDrain(drained);
        }).repeat(1, TimeUnit.SERVER_TICK).schedule();
    }

    public void stop() {
        if (tickTask != null) tickTask.cancel();
        balls.forEach(Ball::remove);
        balls.clear();
        flipperVisuals.forEach(FlipperVisual::remove);
        bumperVisuals.values().forEach(BumperVisual::remove);
        if (leftOwner != null) sidebar.removeViewer(leftOwner);
        if (rightOwner != null && rightOwner != leftOwner) sidebar.removeViewer(rightOwner);
    }

    /**
     * Routes a player's click to their owned flipper, if any.
     * {@code clickedSide} is LEFT for a left-click (hand swing), RIGHT for a
     * right-click (use item) - matching which physical button was pressed.
     */
    public void onPlayerClick(Player player, Flipper.Side clickedSide) {
        if (clickedSide == Flipper.Side.LEFT && player == leftOwner) {
            triggerFlipper(Flipper.Side.LEFT);
        } else if (clickedSide == Flipper.Side.RIGHT && player == rightOwner) {
            triggerFlipper(Flipper.Side.RIGHT);
        }
    }

    private void triggerFlipper(Flipper.Side side) {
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
        BumperVisual visual = bumperVisuals.get(bumper);
        if (visual != null) visual.flash(System.currentTimeMillis());
    }

    void onFlip(Flipper flipper) {
        // Hook for sound/particle juice later.
    }

    private void broadcastOwners() {
        String leftName = leftOwner != null ? leftOwner.getUsername() : "-";
        String rightName = rightOwner != null ? rightOwner.getUsername() : "-";
        Component message = Component.text(
                "Flippers - left: " + leftName + ", right: " + rightName, NamedTextColor.GRAY);
        if (leftOwner != null) leftOwner.sendMessage(message);
        if (rightOwner != null && rightOwner != leftOwner) rightOwner.sendMessage(message);
    }

    private void onDrain(List<Ball> drained) {
        for (Ball b : drained) {
            b.remove();
            balls.remove(b);
        }

        // Only lose a life once every ball is gone - with multiball, other
        // balls staying in play should cover for one that drains early,
        // same as real multiball pinball.
        if (!balls.isEmpty()) return;

        lives -= 1;
        sidebar.updateLineContent("lives", Component.text("Lives: " + Math.max(lives, 0)));

        if (lives <= 0) {
            gameOver = true;
            if (leftOwner != null) leftOwner.sendMessage(Component.text(
                    "Game over! Final score: " + score, NamedTextColor.GOLD));
            if (rightOwner != null && rightOwner != leftOwner) rightOwner.sendMessage(Component.text(
                    "Game over! Final score: " + score, NamedTextColor.GOLD));
            return;
        }
        spawnBall(PinballTable.PLUNGER_LAUNCH_VZ);
    }

    private void spawnBall(double launchVz) {
        Ball ball = new Ball();
        ball.setInstance(instance, PinballTable.plungerSpawn()).join();
        ball.placeAt(0, PinballTable.PLUNGER_SPAWN_Z);
        ball.launchFromPlunger(launchVz);
        balls.add(ball);
    }

    /** Call when a player starts holding jump/sneak - begins charging the manual plunger. */
    public void startChargingPlunger(long nowMs) {
        if (plungerChargeStartMs == 0) {
            plungerChargeStartMs = nowMs;
        }
    }

    /**
     * Call when a player releases jump/sneak - launches a brand new ball
     * (multiball, added to whatever's already in play) with power scaled
     * by how long the key was held, like pulling a real plunger spring
     * further back for a harder shove. No-ops if nothing was charging, the
     * game's over, or {@link PinballTable#MAX_BALLS_IN_PLAY} is already
     * reached.
     */
    public void releasePlunger(long nowMs) {
        if (plungerChargeStartMs == 0) return;
        long heldMs = nowMs - plungerChargeStartMs;
        plungerChargeStartMs = 0;

        if (gameOver || balls.size() >= PinballTable.MAX_BALLS_IN_PLAY) return;

        long clampedMs = Math.max(PinballTable.PLUNGER_MIN_HOLD_MS,
                Math.min(heldMs, PinballTable.PLUNGER_MAX_HOLD_MS));
        double t = (clampedMs - PinballTable.PLUNGER_MIN_HOLD_MS)
                / (double) (PinballTable.PLUNGER_MAX_HOLD_MS - PinballTable.PLUNGER_MIN_HOLD_MS);
        double vz = PinballTable.PLUNGER_CHARGED_VZ_MIN
                + t * (PinballTable.PLUNGER_CHARGED_VZ_MAX - PinballTable.PLUNGER_CHARGED_VZ_MIN);

        spawnBall(vz);
    }

    /** Package-visible for tests. */
    int ballsInPlay() {
        return balls.size();
    }
}
