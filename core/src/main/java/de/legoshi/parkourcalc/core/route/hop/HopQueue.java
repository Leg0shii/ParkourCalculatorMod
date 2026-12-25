package de.legoshi.parkourcalc.core.route.hop;

import java.util.ArrayDeque;
import java.util.function.ToIntFunction;

final class HopQueue {

    @SuppressWarnings("unchecked")
    private final ArrayDeque<HopNode>[] levels = new ArrayDeque[3 * HopDesk.MOST];
    private final ToIntFunction<HopNode> order;
    private int first = levels.length;

    HopQueue(ToIntFunction<HopNode> order) {
        this.order = order;
    }

    int first() {
        return first;
    }

    void push(HopNode node) {
        int level = level(node);
        if (levels[level] == null) {
            levels[level] = new ArrayDeque<HopNode>();
        }
        levels[level].push(node);
        first = Math.min(first, level);
    }

    HopNode poll(int limit) {
        while (first < levels.length) {
            HopNode node = levels[first] == null ? null : levels[first].poll();
            if (node == null) {
                first++;
            } else if (!node.taken && node.score < limit) {
                if (level(node) <= first) {
                    return node;
                }
                push(node);
            }
        }
        return null;
    }

    private int level(HopNode node) {
        return Math.min(order.applyAsInt(node), levels.length - 1);
    }
}
