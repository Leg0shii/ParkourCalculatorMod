package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.ports.MinecraftAccess;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.sim.BlockPatch;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.List;

final class RouteLocalRun implements RouteRun, RouteRig.Told {

    private static final long POLL_MILLIS = 4L;

    private final MinecraftAccess mc;
    private final RouteHelperWire.Press press;
    private volatile RouteHelperWire.State state = new RouteHelperWire.State();
    private volatile boolean stops;
    private volatile boolean forgotten;
    private RouteHelperWire.Route next;

    private RouteLocalRun(RouteHelperWire.Press press, MinecraftAccess mc) {
        this.press = press;
        this.mc = mc;
    }

    static RouteLocalRun begin(RouteHelperWire.Press press, MinecraftAccess mc) {
        try {
            RouteLocalRun run = new RouteLocalRun(RouteHelperWire.press(read(RouteHelperWire.pack(b -> RouteHelperWire.press(b, press)))), mc);
            Thread t = new Thread(run::work, "pkc-route-local");
            t.setDaemon(true);
            t.start();
            return run;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static DataInputStream read(byte[] bytes) {
        return new DataInputStream(new ByteArrayInputStream(bytes));
    }

    private void work() {
        RouteRig rig = null;
        try {
            rig = new RouteRig(press, this::world, this, () -> Double.NaN);
            boolean told = false;
            while (!forgotten && rig.goesOn()) {
                if (stops && !told) {
                    told = true;
                    rig.controller.cancel();
                }
                Thread.sleep(POLL_MILLIS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            RouteHelperWire.State s = new RouteHelperWire.State();
            s.over = true;
            s.done = true;
            s.failure = RouteRig.UNREAD.equals(t.getMessage()) ? RouteRig.UNREAD : "Stopped: " + t;
            state = s;
        } finally {
            if (rig != null && forgotten) rig.controller.onDocumentReplaced();
        }
    }

    private FastWorld world(int[] box, List<BlockPatch> patches) {
        return mc.runOnServerThread(() -> mc.snapshotFastWorld(box[0], box[1], box[2], box[3], box[4], box[5], patches));
    }

    @Override
    public synchronized void route(RouteHelperWire.Route r) throws IOException {
        next = RouteHelperWire.route(read(RouteHelperWire.pack(b -> RouteHelperWire.route(b, r))));
    }

    @Override
    public void state(RouteHelperWire.State s) throws IOException {
        state = RouteHelperWire.state(read(RouteHelperWire.pack(b -> RouteHelperWire.state(b, s))));
    }

    @Override
    public RouteHelperWire.State state() {
        return state;
    }

    @Override
    public boolean broken() {
        return false;
    }

    @Override
    public synchronized RouteHelperWire.Route take() {
        RouteHelperWire.Route r = next;
        next = null;
        return r;
    }

    @Override
    public void stop() {
        stops = true;
    }

    @Override
    public void forget() {
        forgotten = true;
    }
}
