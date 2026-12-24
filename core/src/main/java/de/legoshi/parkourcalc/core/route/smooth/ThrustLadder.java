package de.legoshi.parkourcalc.core.route.smooth;

public final class ThrustLadder implements RouteSmoother {

    @Override
    public void smooth(Task task, Better better) {
        ThrustCalm calm = new ThrustCalm();
        calm.order = "c100";
        calm.smooth(task, better);
    }
}
