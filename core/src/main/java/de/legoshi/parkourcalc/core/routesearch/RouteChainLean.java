package de.legoshi.parkourcalc.core.routesearch;

final class RouteChainLean {

    static final boolean ON = !"false".equals(System.getProperty("pkc.route.lean"));
    static final double SEAMS = Double.parseDouble(System.getProperty("pkc.lean.seams", "0.9"));
    private static final int FEW = Integer.getInteger("pkc.lean.threads", 4);
    private static final double PATIENCE = Double.parseDouble(System.getProperty("pkc.lean.patience", "15"));
    private static final double PATIENCE_SHARE = Double.parseDouble(System.getProperty("pkc.lean.patienceShare", "0.15"));
    private static final long WAITS_MILLIS = 100L;

    private final int few;
    private final RouteChainLedger ledger;
    private int inside;
    private boolean gains = true;

    RouteChainLean(int threads, RouteChainLedger ledger) {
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
        return ledger.dry(part) < Math.max(PATIENCE, PATIENCE_SHARE * ledger.seconds());
    }

    private void pause() {
        try {
            wait(WAITS_MILLIS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
