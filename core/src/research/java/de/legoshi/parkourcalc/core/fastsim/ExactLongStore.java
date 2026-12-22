package de.legoshi.parkourcalc.core.fastsim;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class ExactLongStore {

    static final int NEVER = 1 << 20;

    static final class Key {
        final long y;
        final long vy;
        final boolean ground;
        final int block;
        final int partition;
        final int tile;
        final int cell;

        Key(long y, double vy, boolean ground, int block, int partition, int tile, int cell) {
            this.y = y;
            this.vy = Double.doubleToLongBits(vy + 0.0);
            this.ground = ground;
            this.block = block;
            this.partition = partition;
            this.tile = tile;
            this.cell = cell;
        }

        @Override
        public boolean equals(Object o) {
            Key k = (Key) o;
            return y == k.y && vy == k.vy && tile == k.tile && cell == k.cell && partition == k.partition && block == k.block && ground == k.ground;
        }

        @Override
        public int hashCode() {
            long h = y * 0x9E3779B97F4A7C15L + vy;
            h = (h ^ h >>> 31) * 0xBF58476D1CE4E5B9L + tile * 40503L + cell * 1000003L + partition * 7919L + block * 31L;
            h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
            return (int) (h >>> 32) ^ (ground ? 1 : 0);
        }
    }

    static final class Place {
        final Key key;
        final ProofTiles.Tile tile;
        final double vy;
        Held[] held = new Held[1];
        int count;
        int since = NEVER;
        Held fresh;

        Place(Key key, ProofTiles.Tile tile, double vy) {
            this.key = key;
            this.tile = tile;
            this.vy = vy;
        }
    }

    static final class Held {
        final Place place;
        final int tick;
        ProofSet set;
        double low;
        double high;
        int gait;
        int need = NEVER;
        Held next;
        Held[] sources = new Held[1];
        int sourceCount;

        Held(Place place, int tick, ProofSet set, double low, double high, int gait) {
            this.place = place;
            this.tick = tick;
            this.set = set;
            this.low = low;
            this.high = high;
            this.gait = gait;
        }

        void from(Held source) {
            if (source == null) return;
            for (int i = Math.max(0, sourceCount - 4); i < sourceCount; i++) if (sources[i] == source) return;
            if (sourceCount == sources.length) sources = Arrays.copyOf(sources, 2 * sourceCount);
            sources[sourceCount++] = source;
        }
    }

    static final class Child {
        final Key key;
        final ProofTiles.Tile tile;
        final double vy;
        final ProofSet set;
        final double low;
        final double high;
        final int gait;
        final Held source;

        Child(Key key, ProofTiles.Tile tile, double vy, ProofSet set, double low, double high, int gait, Held source) {
            this.key = key;
            this.tile = tile;
            this.vy = vy;
            this.set = set;
            this.low = low;
            this.high = high;
            this.gait = gait;
            this.source = source;
        }
    }

    final int most;
    final double slop;
    final double slip;
    final double wide;
    final Map<Key, Place>[] places;
    long dominated;
    long joined;
    long kept;
    long hulled;

    @SuppressWarnings("unchecked")
    ExactLongStore(int shards, int most, double slop, double slip, double wide) {
        this.most = most;
        this.slop = slop;
        this.slip = slip;
        this.wide = wide;
        places = new Map[shards];
        for (int i = 0; i < shards; i++) places[i] = new HashMap<Key, Place>();
    }

    int shard(Key key) {
        int h = key.hashCode();
        return (h ^ h >>> 16) & 0x7FFFFFFF & places.length - 1;
    }

    static double over(ProofSet a, ProofSet b, double slop, double slip) {
        if (a instanceof ExactLongBox && b instanceof ExactLongBox) return ((ExactLongBox) a).over((ExactLongBox) b, slop, slip);
        double most = 0.0;
        for (int p = 0; p < ProofSet.ANGLES; p++) {
            for (int k = 0; k < ProofSet.COUNT; k++) {
                double lead = ProofSet.LEADS[k];
                most = Math.max(most, (a.at(p, lead) - b.at(p, lead)) / (slop + slip * Math.abs(lead)));
            }
            if (most > 1.0) return most;
            most = Math.max(most, (a.supportSpeed(ProofSet.PX[p], ProofSet.PZ[p]) - b.supportSpeed(ProofSet.PX[p], ProofSet.PZ[p])) / slip);
            if (most > 1.0) return most;
        }
        return most;
    }

    static ProofSet inflate(ProofSet set, double slop, double slip) {
        if (set instanceof ExactLongBox) return ((ExactLongBox) set).inflated(slop, slip);
        double[] bound = new double[ProofSet.ANGLES * ProofSet.WIDTH];
        for (int p = 0; p < ProofSet.ANGLES; p++) {
            for (int k = 0; k < ProofSet.COUNT; k++) {
                double lead = ProofSet.LEADS[k];
                bound[p * ProofSet.WIDTH + k] = set.at(p, lead) + slop + slip * Math.abs(lead);
            }
            bound[p * ProofSet.WIDTH + ProofSet.SPEED] = set.supportSpeed(ProofSet.PX[p], ProofSet.PZ[p]) + slip;
        }
        return new ProofSet(bound);
    }

    private boolean inside(double low, double high, int gait, ProofSet set, Held in) {
        return low >= in.low - 1.0e-12 && high <= in.high + 1.0e-12 && (in.gait & ~gait) == 0 && over(set, in.set, slop, slip) <= 0.9;
    }

    void take(int shard, List<Child> children, List<Place> touched) {
        Map<Key, Place> own = places[shard];
        for (Child c : children) {
            Place place = own.get(c.key);
            if (place == null) {
                place = new Place(c.key, c.tile, c.vy);
                own.put(c.key, place);
            }
            boolean done = false;
            for (int i = place.count - 1; i >= 0 && !done; i--) {
                Held h = place.held[i];
                if (!inside(c.low, c.high, c.gait, c.set, h)) continue;
                h.from(c.source);
                done = true;
            }
            if (done) {
                synchronizedDominated();
                continue;
            }
            if (place.fresh == null) touched.add(place);
            Held into = null;
            for (Held f = place.fresh; f != null; f = f.next) {
                if (Math.max(f.high, c.high) - Math.min(f.low, c.low) > wide) continue;
                into = f;
                break;
            }
            if (into == null) {
                Held f = new Held(place, 0, c.set.copy(), c.low, c.high, c.gait);
                f.from(c.source);
                f.next = place.fresh;
                place.fresh = f;
                continue;
            }
            into.set.join(c.set);
            into.low = Math.min(into.low, c.low);
            into.high = Math.max(into.high, c.high);
            into.gait &= c.gait;
            into.from(c.source);
        }
    }

    private synchronized void synchronizedDominated() {
        dominated++;
    }

    void settle(List<Place> touched, int tick, List<Held> out) {
        for (Place place : touched) {
            Held f = place.fresh;
            place.fresh = null;
            place.since = Math.min(place.since, tick);
            for (; f != null; f = f.next) {
                Held stay = new Held(place, tick, f.set, f.low, f.high, f.gait);
                stay.sources = f.sources;
                stay.sourceCount = f.sourceCount;
                int alike = 0;
                int near = -1;
                for (int i = 0; i < place.count; i++) {
                    Held h = place.held[i];
                    if (Math.max(h.high, stay.high) - Math.min(h.low, stay.low) > wide) continue;
                    alike++;
                    near = i;
                }
                if (alike >= most) {
                    Held h = place.held[near];
                    stay.set.join(h.set);
                    stay.low = Math.min(stay.low, h.low);
                    stay.high = Math.max(stay.high, h.high);
                    stay.gait &= h.gait;
                    place.held[near] = place.held[--place.count];
                }
                stay.set = inflate(stay.set, slop, slip);
                if (place.count == place.held.length) place.held = Arrays.copyOf(place.held, 2 * place.count);
                place.held[place.count++] = stay;
                out.add(stay);
            }
        }
    }

    int size() {
        int n = 0;
        for (Map<Key, Place> m : places) n += m.size();
        return n;
    }

    static int backward(List<Held> goals) {
        List<Held> now = new ArrayList<Held>();
        for (Held g : goals) {
            if (g.need <= 1) continue;
            g.need = 1;
            now.add(g);
        }
        int reached = now.size();
        for (int need = 2; !now.isEmpty(); need++) {
            List<Held> then = new ArrayList<Held>();
            for (Held h : now) {
                for (int i = 0; i < h.sourceCount; i++) {
                    Held s = h.sources[i];
                    if (s.need <= need) continue;
                    s.need = need;
                    then.add(s);
                }
            }
            reached += then.size();
            now = then;
        }
        return reached;
    }
}
