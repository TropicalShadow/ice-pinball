package club.tesseract.minestom.pinball;

/**
 * Static scoring bumper. Position is in table-local space (see {@link PinballTable}).
 */
public record Bumper(double x, double z, double radius, int value) {
}
