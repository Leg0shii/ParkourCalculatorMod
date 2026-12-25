package de.legoshi.parkourcalc.core.route.hop;

import de.legoshi.parkourcalc.core.route.model.FastPlayer;
import de.legoshi.parkourcalc.core.route.model.FastWorld;
import de.legoshi.parkourcalc.core.route.model.Movement189;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public final class HopScenes {

    private static final double WIDE = 6.0;
    private static final double DEEP = 3.0;
    private static final int GRID = 2;
    private static final int MOST = 400;

    private final AtomicInteger made = new AtomicInteger();
    private final Map<Object, Integer> ids = new ConcurrentHashMap<Object, Integer>();
    private final AtomicInteger next = new AtomicInteger();
    private final Map<Object, List<HopScene>> scenes = recent();
    private final Map<Object, HopGuide> guides = recent();
    private final Map<Object, Map<Integer, int[]>> leaps = recent();

    private static <T> Map<Object, T> recent() {
        return new LinkedHashMap<Object, T>(16, 0.75F, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Object, T> eldest) {
                return size() > MOST;
            }
        };
    }

    int id(Object place) {
        return ids.computeIfAbsent(place, key -> next.getAndIncrement());
    }

    HopGuide guide(FastWorld[] worlds, FastPlayer start, HopGoal goal, Map<FastWorld, HopScene> used, int times) {
        double wide = times * WIDE;
        double deep = times * DEEP;
        int[] low = {even(Math.min(start.posX, goal.box[0]) - wide), (int) Math.floor(Math.min(start.posY, goal.height) - times * deep), even(Math.min(start.posZ, goal.box[2]) - wide)};
        int[] high = {even(Math.max(start.posX, goal.box[1]) + wide) + GRID, (int) Math.floor(Math.max(start.posY, goal.height) + deep), even(Math.max(start.posZ, goal.box[3]) + wide) + GRID};
        List<Integer> place = Arrays.asList(low[0], low[1], low[2], high[0], high[1], high[2]);
        List<HopScene> all = new ArrayList<HopScene>();
        for (FastWorld world : worlds) {
            if (used.containsKey(world)) {
                continue;
            }
            HopScene scene = scene(place, world, low, high, start);
            used.put(world, scene);
            if (!all.contains(scene)) {
                all.add(scene);
            }
        }
        double jump = Movement189.jumpMotion(start.jumpBoost);
        double run = Movement189.sprintSpeed(start.speed, start.slowness);
        double past = times == 1 ? 0.0 : HopRunup.PAST;
        all.sort((a, b) -> Integer.compare(a.id, b.id));
        List<Object> key = new ArrayList<Object>(all);
        key.addAll(Arrays.<Object>asList(goal.climbs, goal.height, Arrays.toString(goal.box), jump, run, past, all.stream().anyMatch(HopScene::bounces) ? start.motionY : 0.0));
        HopGuide out;
        synchronized (guides) {
            out = guides.get(key);
        }
        if (out == null) {
            out = new HopGuide(all, next.get(), goal, jump, run, high[1], start.motionY, past);
            synchronized (guides) {
                guides.put(key, out);
            }
        }
        return new HopGuide(out);
    }

    HopGuide exact(HopGuide guide, Collection<HopScene> scenes, FastPlayer start) {
        Map<HopScene, Map<Integer, int[]>> known = new LinkedHashMap<HopScene, Map<Integer, int[]>>();
        synchronized (leaps) {
            for (HopScene scene : scenes) {
                known.put(scene, leaps.computeIfAbsent(Arrays.<Object>asList(scene, start.jumpBoost, start.speed, start.slowness, guide.size()), key -> new ConcurrentHashMap<Integer, int[]>()));
            }
        }
        return guide.exact(known, start);
    }

    private static int even(double at) {
        return Math.floorDiv((int) Math.floor(at), GRID) * GRID;
    }

    private HopScene scene(List<Integer> place, FastWorld world, int[] low, int[] high, FastPlayer start) {
        List<HopScene> known;
        synchronized (scenes) {
            known = new ArrayList<HopScene>(scenes.computeIfAbsent(place, key -> new ArrayList<HopScene>()));
        }
        for (HopScene scene : known) {
            if (scene.shows(world) && !scene.around(start)) {
                return scene;
            }
        }
        HopScene out = new HopScene(this, made.getAndIncrement(), world, low, high, start);
        synchronized (scenes) {
            if (!out.opened) {
                scenes.computeIfAbsent(place, key -> new ArrayList<HopScene>()).add(out);
            }
        }
        return out;
    }
}
