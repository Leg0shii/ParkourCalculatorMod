package de.legoshi.parkourcalc.core.route.smooth;

public final class ConvexSmoother implements RouteSmoother {

    @Override
    public void smooth(Task task, Better better) {
        ConvexWindow.calm(task, (keys, yaws) -> {
            if (whole(yaws)) {
                better.take(keys, yaws);
            }
        });
    }

    private static boolean whole(float[] yaws) {
        for (float yaw : yaws) {
            if (Float.isNaN(yaw) || Float.isInfinite(yaw)) {
                return false;
            }
        }
        return true;
    }
}
