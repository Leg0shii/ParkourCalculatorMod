package de.legoshi.parkourcalc.core.route.model;

import java.util.ArrayList;
import java.util.List;

public final class RouteSight {

    public enum Stage { JUMPS, BLOCKS, BUTTONS }

    private static final double PER_BLOCK = 1000.0;

    public Stage stage = Stage.JUMPS;
    public double closest = Double.NaN;
    public double[] way = {};
    public int reached;
    public List<double[]> pads = new ArrayList<double[]>();
    public List<double[]> hops = new ArrayList<double[]>();
    public List<double[]> quirks = new ArrayList<double[]>();
    public List<double[]> quirkPads = new ArrayList<double[]>();
    public List<double[]> tried = new ArrayList<double[]>();
    public double[] stuck;
    public double[] stuckPad;
    public double[] button;
    public List<double[]> opened = new ArrayList<double[]>();

    public static double[] flat(List<double[]> places) {
        double[] out = new double[3 * places.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = Math.round(places.get(i / 3)[i % 3] * PER_BLOCK) / PER_BLOCK;
        }
        return out;
    }
}
