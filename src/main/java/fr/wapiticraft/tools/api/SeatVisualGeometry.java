package fr.wapiticraft.tools.api;

/** Shared visual geometry for Create seats. Never alters gameplay or the actual rider anchor. */
public final class SeatVisualGeometry {
    private SeatVisualGeometry() {}
    public static final double CUSHION_TOP = 0.5D;

    /** The underside of the seated model's thigh should meet the cushion's top. */
    public static double originY(int blockY, double modelThighHeight) {
        return blockY + CUSHION_TOP - modelThighHeight;
    }

    /** Calibrated model translation relative to the Create passenger anchor. */
    public static double anchorOffset(double anchorAndThighHeight) {
        return CUSHION_TOP - anchorAndThighHeight;
    }
}
