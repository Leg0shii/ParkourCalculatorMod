package de.legoshi.parkourcalc.forge.core.lwjgl2;

public final class MissedClicks {

    public static final int BUTTONS = 3;
    private static final int PATIENT_FRAMES = 10;

    private final boolean[] was = new boolean[BUTTONS];
    private final int[] pressed = new int[BUTTONS];
    private final int[] seen = new int[BUTTONS];
    private final int[] ahead = new int[BUTTONS];
    private final boolean[] replaying = new boolean[BUTTONS];
    private final int[][] pressAt = new int[BUTTONS][2];
    private final int[][] releaseAt = new int[BUTTONS][2];

    public void event(int button, boolean down, int x, int y) {
        if (button < 0 || button >= BUTTONS) return;
        int[] at = down ? pressAt[button] : releaseAt[button];
        at[0] = x;
        at[1] = y;
        if (down) pressed[button]++;
    }

    public void reset() {
        for (int b = 0; b < BUTTONS; b++) {
            seen[b] = pressed[b];
            ahead[b] = 0;
            replaying[b] = false;
        }
    }

    public int[] frame(int button, boolean down) {
        if (down && !was[button]) seen[button]++;
        was[button] = down;
        if (replaying[button]) {
            replaying[button] = false;
            return down ? null : new int[] {0, releaseAt[button][0], releaseAt[button][1]};
        }
        if (pressed[button] > seen[button]) {
            seen[button] = pressed[button];
            ahead[button] = 0;
            if (down) return null;
            replaying[button] = true;
            return new int[] {1, pressAt[button][0], pressAt[button][1]};
        }
        ahead[button] = seen[button] > pressed[button] ? ahead[button] + 1 : 0;
        if (ahead[button] > PATIENT_FRAMES) {
            seen[button] = pressed[button];
            ahead[button] = 0;
        }
        return null;
    }
}
