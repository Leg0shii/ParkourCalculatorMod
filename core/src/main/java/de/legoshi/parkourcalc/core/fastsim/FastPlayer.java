package de.legoshi.parkourcalc.core.fastsim;

public final class FastPlayer {

    public double posX, posY, posZ;
    public double minX, minY, minZ, maxX, maxY, maxZ;
    public double motionX, motionY, motionZ;
    public float yaw;
    public boolean onGround;
    public boolean collidedHorizontally;
    public boolean collidedVertically;
    public boolean inWater;
    public boolean inWeb;
    public boolean sprinting;
    public boolean sneaking;
    public int jumpTicks;
    public float jumpMovementFactor = 0.02F;
    public float fallDistance;
    public boolean prevSneak;
    public float prevMoveForward;
    public int sprintToggleTimer;
    public int sprintingTicksLeft;
    public int speed;
    public int slowness;
    public int jumpBoost;
    public float moveForward;
    public float moveStrafe;
    public int medium;

    public FastPlayer copy() {
        FastPlayer p = new FastPlayer();
        p.copyFrom(this);
        return p;
    }

    public void copyFrom(FastPlayer o) {
        posX = o.posX;
        posY = o.posY;
        posZ = o.posZ;
        minX = o.minX;
        minY = o.minY;
        minZ = o.minZ;
        maxX = o.maxX;
        maxY = o.maxY;
        maxZ = o.maxZ;
        motionX = o.motionX;
        motionY = o.motionY;
        motionZ = o.motionZ;
        yaw = o.yaw;
        onGround = o.onGround;
        collidedHorizontally = o.collidedHorizontally;
        collidedVertically = o.collidedVertically;
        inWater = o.inWater;
        inWeb = o.inWeb;
        sprinting = o.sprinting;
        sneaking = o.sneaking;
        jumpTicks = o.jumpTicks;
        jumpMovementFactor = o.jumpMovementFactor;
        fallDistance = o.fallDistance;
        prevSneak = o.prevSneak;
        prevMoveForward = o.prevMoveForward;
        sprintToggleTimer = o.sprintToggleTimer;
        sprintingTicksLeft = o.sprintingTicksLeft;
        speed = o.speed;
        slowness = o.slowness;
        jumpBoost = o.jumpBoost;
        moveForward = o.moveForward;
        moveStrafe = o.moveStrafe;
        medium = o.medium;
    }
}
