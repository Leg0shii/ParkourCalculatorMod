package de.legoshi.parkourcalc.core.route.goal;

import de.legoshi.parkourcalc.core.sim.BlockPatch;

import java.util.Collections;
import java.util.List;

public interface RoutePatches {

    RoutePatches NONE = row -> Collections.emptyList();

    List<BlockPatch> at(int row);
}
