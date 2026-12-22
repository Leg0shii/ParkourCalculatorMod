package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class ExactChain {

    private final ProofNode[] nodes;

    ExactChain(List<ProofNode> nodes) {
        this.nodes = nodes.toArray(new ProofNode[0]);
    }

    static ExactChain of(ProofSearch.Entry goal) {
        List<ProofNode> nodes = new ArrayList<ProofNode>();
        for (ProofSearch.Entry e = goal; e != null; e = e.parent) nodes.add(e.node);
        Collections.reverse(nodes);
        return new ExactChain(nodes);
    }

    int ticks() {
        return nodes.length - 1;
    }

    ProofNode node(int tick) {
        return nodes[tick];
    }

    double miss() {
        return 0.0;
    }

    double[] pushX() {
        return new double[ticks()];
    }

    double[] pushZ() {
        return new double[ticks()];
    }

    double[] weights(int tick) {
        return new double[4];
    }
}
