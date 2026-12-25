package de.legoshi.parkourcalc.forge;

import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetworkManager;
//? if >=1.12 {
import net.minecraft.network.play.client.CPacketKeepAlive;
import net.minecraft.network.play.server.SPacketKeepAlive;
//?} else {
/*import net.minecraft.network.play.client.C00PacketKeepAlive;
import net.minecraft.network.play.server.S00PacketKeepAlive;
*///?}
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Util;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.LockSupport;

public final class ReplayLockstep {

    private static final Logger LOG = LogManager.getLogger("ParkourCalculator");
    //? if >=1.12 {
    private static final long MAGIC_PREFIX = 0x504B4C4B00000000L;
    private static final long MAGIC_MASK = 0xFFFFFFFF00000000L;
    //?} else {
    /*private static final int MAGIC_PREFIX = 0x504B0000;
    private static final int MAGIC_MASK = 0xFFFF0000;
    *///?}
    private static final long TIMEOUT_NANOS = 2_000_000_000L;
    private static final long BUSY_SPIN_NANOS = 50_000L;
    private static final long SPIN_PARK_NANOS = 1_000_000L;
    private static final long SERVER_PARK_NANOS = 2_000_000L;
    private static final long REWIND_LATE_THRESHOLD_MS = 8L;
    private static final long REWIND_COOLDOWN_MS = 1000L;
    private static final long REWIND_MS = 48L;
    private static final String PIPELINE_NAME = "pkc_lockstep";

    private static volatile boolean engaged;
    private static volatile boolean startArmed;
    private static volatile boolean serverSideReady;
    private static volatile Thread clientWaiter;
    private static volatile Thread serverWaiter;
    private static final AtomicLong markerSeq = new AtomicLong();
    private static volatile long expectedServerboundId;
    private static volatile long expectedClientboundId;
    private static volatile long seenServerboundId = Long.MIN_VALUE;
    private static volatile long seenClientboundId = Long.MIN_VALUE;
    private static volatile long grantTimeMillis;
    private static boolean tickGated;
    private static long lastRewindMillis;
    private static long pendingTarget = -1L;
    private static final AtomicInteger permits = new AtomicInteger();
    private static final AtomicLong completedTicks = new AtomicLong();
    private static volatile Channel clientChannel;
    private static volatile Channel serverChannel;
    private static volatile NetworkManager serverNetManager;

    private ReplayLockstep() {
    }

    static boolean isEngaged() {
        return engaged;
    }

    public static void engage() {
        if (engaged) return;
        //? if >=1.12 {
        NetHandlerPlayClient nh = Minecraft.getMinecraft().getConnection();
        //?} else {
        /*NetHandlerPlayClient nh = Minecraft.getMinecraft().getNetHandler();
        *///?}
        if (nh == null) return;
        NetworkManager cm = nh.getNetworkManager();
        if (!cm.isLocalChannel()) return;
        Channel ch = cm.channel();
        if (ch == null) return;
        if (ch.pipeline().get(PIPELINE_NAME) == null) {
            ch.pipeline().addBefore("packet_handler", PIPELINE_NAME, new ClientboundMarkerHandler());
        }
        clientChannel = ch;
        permits.set(0);
        pendingTarget = -1L;
        serverSideReady = false;
        engaged = true;
    }

    public static void engageForStart() {
        engage();
        startArmed = true;
    }

    public static void releaseStartArm() {
        startArmed = false;
    }

    public static void wakeServer() {
        Thread t = serverWaiter;
        if (t != null) LockSupport.unpark(t);
    }

    private static void wakeClient() {
        Thread t = clientWaiter;
        if (t != null) LockSupport.unpark(t);
    }

    public static void disengage() {
        if (!engaged && clientChannel == null && serverChannel == null) return;
        engaged = false;
        startArmed = false;
        serverSideReady = false;
        permits.set(0);
        pendingTarget = -1L;
        removeHandler(clientChannel);
        removeHandler(serverChannel);
        clientChannel = null;
        serverChannel = null;
        serverNetManager = null;
        wakeClient();
        wakeServer();
    }

    private static void removeHandler(Channel ch) {
        if (ch == null) return;
        try {
            if (ch.pipeline().get(PIPELINE_NAME) != null) {
                ch.pipeline().remove(PIPELINE_NAME);
            }
        } catch (RuntimeException ignored) {
        }
    }

    public static void clientBarrierPreTick() {
        if (!engaged) return;
        if (pendingTarget < 0L) return;
        if (Minecraft.getMinecraft().isGamePaused()) return;
        if (!spinUntilCompleted(pendingTarget)) {
            abort("server tick completion");
            return;
        }
        if (!spinUntilClientboundMarker()) {
            abort("clientbound flush");
            return;
        }
        drainClientScheduledTasks();
        pendingTarget = -1L;
    }

    public static void clientBarrierPostTick() {
        if (!engaged) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.isGamePaused()) {
            permits.set(0);
            pendingTarget = -1L;
            return;
        }
        if (startArmed) return;
        if (!serverSideReady) return;
        if (pendingTarget >= 0L) return;
        //? if >=1.12 {
        NetHandlerPlayClient nh = mc.getConnection();
        //?} else {
        /*NetHandlerPlayClient nh = mc.getNetHandler();
        *///?}
        if (nh == null) {
            disengage();
            return;
        }
        long sbSeq = markerSeq.incrementAndGet();
        expectedServerboundId = sbSeq;
        //? if >=1.12 {
        nh.sendPacket(new CPacketKeepAlive(MAGIC_PREFIX | (sbSeq & 0xFFFFFFFFL)));
        //?} else {
        /*nh.addToSendQueue(new C00PacketKeepAlive(MAGIC_PREFIX | (int) (sbSeq & 0xFFFFL)));
        *///?}
        if (!spinUntilServerboundMarker(sbSeq)) {
            abort("serverbound flush");
            return;
        }
        long cbSeq = markerSeq.incrementAndGet();
        expectedClientboundId = cbSeq;
        pendingTarget = completedTicks.get() + 1;
        grantTimeMillis = System.currentTimeMillis();
        permits.incrementAndGet();
        wakeServer();
    }

    public static void serverTickStart() {
        tickGated = false;
        if (!engaged) return;
        MinecraftServer server = net.minecraftforge.fml.common.FMLCommonHandler.instance().getMinecraftServerInstance();
        if (server == null) return;
        if (!serverSideReady) {
            injectServerSide(server);
            if (!serverSideReady) return;
        }
        serverWaiter = Thread.currentThread();
        try {
            while (engaged && server.isServerRunning()) {
                if (Minecraft.getMinecraft().isGamePaused()) return;
                if (consumePermit()) {
                    maybeRewindPacing(server);
                    tickGated = true;
                    return;
                }
                pumpFutureTasks(server);
                LockSupport.parkNanos(SERVER_PARK_NANOS);
            }
        } finally {
            serverWaiter = null;
        }
    }

    private static boolean consumePermit() {
        while (true) {
            int p = permits.get();
            if (p <= 0) return false;
            if (permits.compareAndSet(p, p - 1)) return true;
        }
    }

    public static void serverTickEnd() {
        if (!tickGated) return;
        tickGated = false;
        NetworkManager nm = serverNetManager;
        if (nm != null) {
            long cbSeq = expectedClientboundId;
            //? if >=1.12 {
            nm.sendPacket(new SPacketKeepAlive(MAGIC_PREFIX | (cbSeq & 0xFFFFFFFFL)));
            //?} else {
            /*nm.sendPacket(new S00PacketKeepAlive(MAGIC_PREFIX | (int) (cbSeq & 0xFFFFL)));
            *///?}
        }
        completedTicks.incrementAndGet();
        wakeClient();
    }

    private static void maybeRewindPacing(MinecraftServer server) {
        long now = System.currentTimeMillis();
        if (now - grantTimeMillis <= REWIND_LATE_THRESHOLD_MS) return;
        if (now - lastRewindMillis <= REWIND_COOLDOWN_MS) return;
        lastRewindMillis = now;
        server.currentTime -= REWIND_MS;
    }

    private static void injectServerSide(MinecraftServer server) {
        //? if >=1.12 {
        EntityPlayerMP sp = server.getPlayerList().getPlayerByUsername(server.getServerOwner());
        if (sp == null || sp.connection == null) return;
        NetworkManager nm = sp.connection.netManager;
        //?} else {
        /*EntityPlayerMP sp = server.getConfigurationManager().getPlayerByUsername(server.getServerOwner());
        if (sp == null || sp.playerNetServerHandler == null) return;
        NetworkManager nm = sp.playerNetServerHandler.netManager;
        *///?}
        if (!nm.isLocalChannel()) return;
        Channel ch = nm.channel();
        if (ch == null) return;
        if (ch.pipeline().get(PIPELINE_NAME) == null) {
            ch.pipeline().addBefore("packet_handler", PIPELINE_NAME, new ServerboundMarkerHandler());
        }
        serverChannel = ch;
        serverNetManager = nm;
        serverSideReady = true;
    }

    private static void pumpFutureTasks(MinecraftServer server) {
        synchronized (server.futureTaskQueue) {
            while (!server.futureTaskQueue.isEmpty()) {
                Util.runTask(server.futureTaskQueue.poll(), LOG);
            }
        }
    }

    private static void drainClientScheduledTasks() {
        Minecraft mc = Minecraft.getMinecraft();
        synchronized (mc.scheduledTasks) {
            while (!mc.scheduledTasks.isEmpty()) {
                Util.runTask(mc.scheduledTasks.poll(), LOG);
            }
        }
    }

    private static boolean spinUntilServerboundMarker(long target) {
        long start = System.nanoTime();
        clientWaiter = Thread.currentThread();
        try {
            while (seenServerboundId != target) {
                if (!engaged || !spinPause(start)) return false;
            }
            return true;
        } finally {
            clientWaiter = null;
        }
    }

    private static boolean spinUntilCompleted(long target) {
        long start = System.nanoTime();
        clientWaiter = Thread.currentThread();
        try {
            while (completedTicks.get() < target) {
                if (!engaged || !spinPause(start)) return false;
            }
            return true;
        } finally {
            clientWaiter = null;
        }
    }

    private static boolean spinUntilClientboundMarker() {
        long target = expectedClientboundId;
        long start = System.nanoTime();
        clientWaiter = Thread.currentThread();
        try {
            while (seenClientboundId != target) {
                if (!engaged || !spinPause(start)) return false;
            }
            return true;
        } finally {
            clientWaiter = null;
        }
    }

    private static boolean spinPause(long startNanos) {
        long elapsed = System.nanoTime() - startNanos;
        if (elapsed > TIMEOUT_NANOS) return false;
        if (elapsed < BUSY_SPIN_NANOS) {
            Thread.yield();
        } else {
            LockSupport.parkNanos(SPIN_PARK_NANOS);
        }
        return true;
    }

    private static void abort(String reason) {
        System.out.println("[PC-LOCKSTEP] barrier timeout (" + reason + "), disengaging lockstep");
        disengage();
    }

    private static final class ServerboundMarkerHandler extends ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            //? if >=1.12 {
            if (msg instanceof CPacketKeepAlive && (((CPacketKeepAlive) msg).getKey() & MAGIC_MASK) == MAGIC_PREFIX) {
                long seq = ((CPacketKeepAlive) msg).getKey() & 0xFFFFFFFFL;
                if ((expectedServerboundId & 0xFFFFFFFFL) == seq) {
                    seenServerboundId = expectedServerboundId;
                    wakeClient();
                }
                return;
            }
            //?} else {
            /*if (msg instanceof C00PacketKeepAlive && (((C00PacketKeepAlive) msg).getKey() & MAGIC_MASK) == MAGIC_PREFIX) {
                int seq = ((C00PacketKeepAlive) msg).getKey() & 0xFFFF;
                if ((int) (expectedServerboundId & 0xFFFFL) == seq) {
                    seenServerboundId = expectedServerboundId;
                    wakeClient();
                }
                return;
            }
            *///?}
            ctx.fireChannelRead(msg);
        }
    }

    private static final class ClientboundMarkerHandler extends ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            //? if >=1.12 {
            if (msg instanceof SPacketKeepAlive && (((SPacketKeepAlive) msg).getId() & MAGIC_MASK) == MAGIC_PREFIX) {
                long seq = ((SPacketKeepAlive) msg).getId() & 0xFFFFFFFFL;
                if ((expectedClientboundId & 0xFFFFFFFFL) == seq) {
                    seenClientboundId = expectedClientboundId;
                    wakeClient();
                }
                return;
            }
            //?} else {
            /*if (msg instanceof S00PacketKeepAlive && (((S00PacketKeepAlive) msg).func_149134_c() & MAGIC_MASK) == MAGIC_PREFIX) {
                int seq = ((S00PacketKeepAlive) msg).func_149134_c() & 0xFFFF;
                if ((int) (expectedClientboundId & 0xFFFFL) == seq) {
                    seenClientboundId = expectedClientboundId;
                    wakeClient();
                }
                return;
            }
            *///?}
            ctx.fireChannelRead(msg);
        }
    }
}
