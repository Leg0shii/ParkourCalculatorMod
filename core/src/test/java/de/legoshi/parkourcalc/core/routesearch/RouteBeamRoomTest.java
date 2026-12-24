package de.legoshi.parkourcalc.core.routesearch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class RouteBeamRoomTest {

    @Test
    public void aReturnedArrayServesTheNextOfItsSize() {
        RouteBeamRoom<Object> room = RouteBeamRoom.ofRun(100);
        room.clear();
        long[] first = room.longs(5000);
        assertEquals(8192, first.length);
        assertNotSame(first, room.longs(5000));
        room.back(first);
        assertSame(first, room.longs(8192));
        int[] small = room.ints(7);
        assertEquals(7, small.length);
        room.back(small);
        assertNotSame(small, room.ints(7));
        for (int least = 1; least < 70000; least += 13) {
            int size = RouteBeamRoom.size(least);
            assertTrue(size >= least && size < 2 * least && Integer.bitCount(size) == 1);
        }
        room.clear();
    }

    @Test
    public void aStockNobodyTouchesIsLetGo() {
        RouteBeamRoom<Object> room = RouteBeamRoom.ofRun(100);
        room.clear();
        long[] kept = new long[2048];
        room.back(kept);
        for (int i = 0; i < 4; i++) {
            RouteBeamRoom.sweep();
        }
        assertSame(kept, room.longs(2048));
        room.back(kept);
        for (int i = 0; i < 5; i++) {
            RouteBeamRoom.sweep();
        }
        assertNotSame(kept, room.longs(2048));
        room.clear();
    }

    @Test
    public void searchesOfOneRunShareAndOthersDoNot() throws InterruptedException {
        ThreadGroup run = new ThreadGroup("run");
        Object[] rooms = new Object[3];
        Thread a = new Thread(run, () -> rooms[0] = RouteBeamRoom.ofRun(100));
        Thread b = new Thread(run, () -> rooms[1] = RouteBeamRoom.ofRun(100));
        a.start();
        a.join();
        b.start();
        b.join();
        rooms[2] = RouteBeamRoom.ofRun(100);
        assertSame(rooms[0], rooms[1]);
        assertNotSame(rooms[0], rooms[2]);
    }
}
