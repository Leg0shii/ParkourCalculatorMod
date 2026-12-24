package de.legoshi.parkourcalc.core.routesearch;

final class RouteChainLean {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.lean"));
    static final double SEAMS = Double.parseDouble(System.getProperty("pkc.lean.seams", "0.9"));
    static final boolean NARROW = "true".equals(System.getProperty("pkc.lean.narrow"));
    static final long LEG_NANOS = Long.getLong("pkc.lean.legMillis", 20_000L) * 1_000_000L;
    static final int FEW = Integer.getInteger("pkc.lean.threads", 4);
    private static final double PATIENCE_SHARE = Double.parseDouble(System.getProperty("pkc.lean.patienceShare", "0.15"));
    private static final double CUTS = Double.parseDouble(System.getProperty("pkc.lean.cuts", "6"));
    private static final long WAITS_MILLIS = 100L;

    private final int few;
    private final double patience;
    private final RouteChainLedger ledger;
    private int inside;
    private boolean gains = true;

    RouteChainLean(int threads, double patience, RouteChainLedger ledger) {
        this.patience = patience;
        this.few = few(threads);
        this.ledger = ledger;
    }

    static int few(int threads) {
        return Math.max(1, Math.min(FEW, threads));
    }

    synchronized boolean enters() {
        if (inside >= few) {
            pause();
            return false;
        }
        inside++;
        return true;
    }

    synchronized boolean gains() {
        return gains;
    }

    synchronized void leaves(boolean ran) {
        inside--;
        gains = ran;
        notify();
    }

    synchronized boolean waits() {
        pause();
        return true;
    }

    boolean may(RouteChainLedger.Part part) {
        return ledger.dry(part) < Math.max(part == RouteChainLedger.Part.CUT ? CUTS * patience : patience, PATIENCE_SHARE * ledger.seconds());
    }

    private void pause() {
        try {
            wait(WAITS_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
