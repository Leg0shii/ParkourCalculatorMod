package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.RouteSight;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;

public final class RouteHelperMain {

    private static final int MOST_SILENT = 60;
    private static final long BEAT_MILLIS = 1000L;

    private final DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 1 << 16));
    private volatile RouteJob job;
    private volatile int silent;

    private RouteHelperMain() {
    }

    public static void main(String[] args) throws IOException {
        RouteHelperMain own = new RouteHelperMain();
        PrintStream lines = new PrintStream(own.new Lines(), true, "UTF-8");
        System.setOut(lines);
        System.setErr(lines);
        Thread beat = new Thread(own::beat, "pkc-route-beat");
        beat.setDaemon(true);
        beat.start();
        own.send(RouteWire.READY, 0, null);
        try {
            own.read(new DataInputStream(new BufferedInputStream(System.in, 1 << 16)));
        } finally {
            Runtime.getRuntime().halt(0);
        }
    }

    private void beat() {
        while (silent++ < MOST_SILENT) {
            try {
                Thread.sleep(BEAT_MILLIS);
            } catch (InterruptedException e) {
                break;
            }
            send(RouteWire.ALIVE, 0, null);
        }
        Runtime.getRuntime().halt(0);
    }

    private void read(DataInputStream in) throws IOException {
        while (true) {
            int type = in.readByte();
            int run = in.readInt();
            String text = RouteWire.text(in);
            silent = 0;
            RouteJob now = job;
            if (type == RouteWire.PRESS) {
                if (now != null) now.forget();
                RouteJob.Worlds worlds = RouteWire.worlds(in);
                RouteAsk ask = RouteWire.read(text, RouteAsk.class);
                RouteJob next = new RouteJob(ask, worlds, new RouteJob.Told() {
                    @Override
                    public void route(RouteAsk.Route route) {
                        send(RouteWire.ROUTE, run, route);
                    }

                    @Override
                    public void progress(RouteAsk.Progress progress) {
                        send(RouteWire.PROGRESS, run, progress);
                    }

                    @Override
                    public void sight(RouteSight sight) {
                        send(RouteWire.SIGHT, run, sight);
                    }
                });
                job = next;
                new Thread(next::run, "pkc-route").start();
            } else if (type == RouteWire.STOP && now != null) {
                now.stop();
            } else if (type == RouteWire.HURRY && now != null) {
                now.hurry();
            } else if (type == RouteWire.FORGET && now != null) {
                now.forget();
            }
        }
    }

    private void send(int type, int run, Object value) {
        try {
            RouteWire.send(out, type, run, value);
        } catch (IOException gone) {
            Runtime.getRuntime().halt(0);
        }
    }

    private final class Lines extends ByteArrayOutputStream {
        @Override
        public void flush() {
            String text = toString().trim();
            reset();
            if (!text.isEmpty()) send(RouteWire.LINE, 0, text);
        }
    }
}
