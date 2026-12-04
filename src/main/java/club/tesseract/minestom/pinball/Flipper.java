package club.tesseract.minestom.pinball;

import net.minestom.server.coordinate.Vec;

/**
 * A fixed-zone flipper. When "flipped" (triggered by the bound player's
 * left/right click) it is active for {@link PinballTable#FLIPPER_ACTIVE_MS}.
 * Any ball inside its trigger zone during that window gets its velocity
 * replaced (not reflected - real pinball flippers whack the ball in a fixed
 * direction, they don't do physically accurate reflection).
 */
public class Flipper {

    public enum Side { LEFT, RIGHT }

    private final Side side;
    private final double centerX;
    private final double centerZ;
    private final double halfWidth;
    private final double halfDepth;
    private final Vec launchVector;

    private long activeUntilMs = 0;
    private long cooldownUntilMs = 0;

    public Flipper(Side side, double centerX, double centerZ, double halfWidth, double halfDepth, Vec launchVector) {
        this.side = side;
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.halfWidth = halfWidth;
        this.halfDepth = halfDepth;
        this.launchVector = launchVector;
    }

    public Side side() {
        return side;
    }

    public Vec launchVector() {
        return launchVector;
    }

    public boolean contains(double x, double z) {
        return Math.abs(x - centerX) <= halfWidth && Math.abs(z - centerZ) <= halfDepth;
    }

    public boolean isActive(long nowMs) {
        return nowMs <= activeUntilMs;
    }

    /** Triggers the flip if not on cooldown. Returns true if it actually flipped. */
    public boolean trigger(long nowMs) {
        if (nowMs < cooldownUntilMs) return false;
        activeUntilMs = nowMs + PinballTable.FLIPPER_ACTIVE_MS;
        cooldownUntilMs = nowMs + PinballTable.FLIPPER_COOLDOWN_MS;
        return true;
    }
}
