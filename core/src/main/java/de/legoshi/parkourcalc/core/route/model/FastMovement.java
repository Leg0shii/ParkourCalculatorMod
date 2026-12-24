package de.legoshi.parkourcalc.core.route.model;

public interface FastMovement {

    int W = 1;
    int S = 1 << 1;
    int A = 1 << 2;
    int D = 1 << 3;
    int JUMP = 1 << 4;
    int SNEAK = 1 << 5;
    int SPRINT = 1 << 6;

    void reset(FastPlayer p, double x, double y, double z, double vx, double vy, double vz, float yaw);

    void setPosition(FastPlayer p, double x, double y, double z);

    void tick(FastPlayer p, int keys);
}
