package com.alphaxine.alphavyne.ps.internal.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Critical-path scheduling and schedule-risk simulation for an activity network (PS-001, PS-009). Plain Java, no framework, so the arithmetic is unit-testable on its own.
 * <p>
 * Time is counted in working days of one calendar: an activity starts at working-day index {@code es} and occupies {@code d} working days, so {@code ef = es + d} is exclusive (a milestone has d = 0).
 * Relationships with a lag in working days (a negative lag is a lead): FS {@code es(s) >= ef(p)+lag}, SS {@code es(s) >= es(p)+lag}, FF {@code ef(s) >= ef(p)+lag}, SF {@code ef(s) >= es(p)+lag}.
 * The backward pass starts every activity at the project finish (or the target when it is earlier) so an activity that has only start-to-start successors is not given float beyond the project end.
 */
public final class NetworkScheduler {
    private NetworkScheduler() {}

    public record Link(String pred, String type, int lag) {}

    /** @param notBefore earliest start index (start-no-earlier-than), or null; @param lfCap latest finish index, exclusive (finish-no-later-than), or null. */
    public record Act(String id, int duration, int optimistic, int pessimistic, Integer notBefore, Integer lfCap, List<Link> preds) {}

    public static final class Cyclic extends RuntimeException {
        public final List<String> members;
        public Cyclic(List<String> members) { super("The dependencies form a loop through " + String.join(", ", members) + "."); this.members = members; }
    }

    public static final class Schedule {
        public final List<Act> acts;
        public final int[] es, ef, ls, lf, tf, ff;
        public final int finish, target;
        public final int[] order;   // topological order

        Schedule(List<Act> acts, int[] es, int[] ef, int[] ls, int[] lf, int[] tf, int[] ff, int finish, int target, int[] order) { this.acts = acts; this.es = es; this.ef = ef; this.ls = ls; this.lf = lf; this.tf = tf; this.ff = ff; this.finish = finish; this.target = target; this.order = order; }

        public boolean critical(int i) { return tf[i] <= 0; }
    }

    static int[] topo(List<Act> acts, Map<String, Integer> idx) {
        int n = acts.size();
        int[] indeg = new int[n];
        List<List<Integer>> succ = new ArrayList<>();
        for (int i = 0; i < n; i++) succ.add(new ArrayList<>());
        for (int i = 0; i < n; i++) for (Link l : acts.get(i).preds()) { int p = idx.get(l.pred()); succ.get(p).add(i); indeg[i]++; }
        ArrayDeque<Integer> q = new ArrayDeque<>();
        for (int i = 0; i < n; i++) if (indeg[i] == 0) q.add(i);
        int[] order = new int[n];
        int k = 0;
        while (!q.isEmpty()) { int a = q.poll(); order[k++] = a; for (int s : succ.get(a)) if (--indeg[s] == 0) q.add(s); }
        if (k < n) { List<String> m = new ArrayList<>(); for (int i = 0; i < n; i++) if (indeg[i] > 0) m.add(acts.get(i).id()); throw new Cyclic(m); }
        return order;
    }

    public static Map<String, Integer> index(List<Act> acts) {
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < acts.size(); i++) m.put(acts.get(i).id(), i);
        return m;
    }

    /** Earliest start of the successor implied by one relationship. */
    static int forward(Link l, int dSucc, int esP, int efP) {
        return switch (l.type()) {
            case "SS" -> esP + l.lag();
            case "FF" -> efP + l.lag() - dSucc;
            case "SF" -> esP + l.lag() - dSucc;
            default -> efP + l.lag();
        };
    }

    public static Schedule schedule(List<Act> acts, int[] durations, Integer targetFinish) {
        int n = acts.size();
        Map<String, Integer> idx = index(acts);
        int[] order = topo(acts, idx);
        int[] d = durations == null ? acts.stream().mapToInt(Act::duration).toArray() : durations;
        int[] es = new int[n], ef = new int[n];
        int finish = 0;
        for (int a : order) {
            Act act = acts.get(a);
            int s = act.notBefore() == null ? 0 : Math.max(0, act.notBefore());
            for (Link l : act.preds()) { int p = idx.get(l.pred()); s = Math.max(s, forward(l, d[a], es[p], ef[p])); }
            es[a] = Math.max(0, s); ef[a] = es[a] + d[a]; finish = Math.max(finish, ef[a]);
        }
        int target = targetFinish == null ? finish : targetFinish;
        int[] lf = new int[n], ls = new int[n];
        Arrays.fill(lf, target);
        // successors by activity for the backward pass
        for (int a = 0; a < n; a++) if (acts.get(a).lfCap() != null) lf[a] = Math.min(lf[a], acts.get(a).lfCap());
        for (int k = n - 1; k >= 0; k--) {
            int s = order[k];
            ls[s] = lf[s] - d[s];
            for (Link l : acts.get(s).preds()) {
                int p = idx.get(l.pred());
                int bound = switch (l.type()) {
                    case "SS" -> ls[s] - l.lag() + d[p];
                    case "FF" -> lf[s] - l.lag();
                    case "SF" -> lf[s] - l.lag() + d[p];
                    default -> ls[s] - l.lag();
                };
                lf[p] = Math.min(lf[p], bound);
            }
        }
        int[] tf = new int[n], ff = new int[n];
        Arrays.fill(ff, Integer.MAX_VALUE);
        for (int a = 0; a < n; a++) tf[a] = (lf[a] - d[a]) - es[a];
        for (int s = 0; s < n; s++) for (Link l : acts.get(s).preds()) {
            int p = idx.get(l.pred());
            int slack = switch (l.type()) { case "SS" -> es[s] - (es[p] + l.lag()); case "FF" -> ef[s] - (ef[p] + l.lag()); case "SF" -> ef[s] - (es[p] + l.lag()); default -> es[s] - (ef[p] + l.lag()); };
            ff[p] = Math.min(ff[p], slack);
        }
        for (int a = 0; a < n; a++) { ff[a] = ff[a] == Integer.MAX_VALUE ? finish - ef[a] : ff[a]; ls[a] = lf[a] - d[a]; }
        return new Schedule(acts, es, ef, ls, lf, tf, ff, finish, target, order);
    }

    /** The driving chain of the critical path: from the critical activity that finishes last back through zero-slack relationships between critical activities. */
    public static List<String> criticalChain(Schedule s) {
        int n = s.acts.size();
        if (n == 0) return List.of();
        Map<String, Integer> idx = index(s.acts);
        int cur = -1;
        for (int a = 0; a < n; a++) if (s.critical(a) && (cur < 0 || s.ef[a] > s.ef[cur] || (s.ef[a] == s.ef[cur] && (s.es[a] > s.es[cur] || (s.es[a] == s.es[cur] && s.acts.get(a).id().compareTo(s.acts.get(cur).id()) < 0))))) cur = a;
        if (cur < 0) return List.of();
        List<String> chain = new ArrayList<>();
        int guard = 0;
        while (cur >= 0 && guard++ <= n) {
            chain.add(0, s.acts.get(cur).id());
            int next = -1;
            for (Link l : s.acts.get(cur).preds()) {
                int p = idx.get(l.pred());
                int slack = switch (l.type()) { case "SS" -> s.es[cur] - (s.es[p] + l.lag()); case "FF" -> s.ef[cur] - (s.ef[p] + l.lag()); case "SF" -> s.ef[cur] - (s.es[p] + l.lag()); default -> s.es[cur] - (s.ef[p] + l.lag()); };
                if (slack == 0 && s.critical(p) && (next < 0 || s.ef[p] > s.ef[next])) next = p;
            }
            cur = next;
        }
        return chain;
    }

    // ---- Monte Carlo ----------------------------------------------------------------------------------------------------------------------

    public record Simulation(int iterations, long seed, int[] finishes, double[] criticalityShare, int deterministicFinish) {
        /** Smallest finish index reached by at least {@code pct} percent of the runs (nearest-rank percentile). */
        public int percentile(int pct) {
            int[] s = finishes.clone();
            Arrays.sort(s);
            int rank = (int) Math.ceil(pct / 100.0 * s.length);
            return s[Math.max(0, Math.min(s.length - 1, rank - 1))];
        }

        /** Share of runs that finish at or before the index (exclusive-end convention), 0..1. */
        public double confidence(int finishIdx) {
            long c = 0;
            for (int f : finishes) if (f <= finishIdx) c++;
            return (double) c / finishes.length;
        }
    }

    static int triangular(Random r, int o, int m, int p) {
        if (p <= o) return m;
        double u = r.nextDouble(), fc = (double) (m - o) / (p - o);
        double x = u < fc ? o + Math.sqrt(u * (p - o) * (m - o)) : p - Math.sqrt((1 - u) * (p - o) * (p - m));
        return (int) Math.max(0, Math.round(x));
    }

    /** Seeded triangular-distribution simulation of durations (optimistic, most likely = planned, pessimistic); the same seed always gives the same result. */
    public static Simulation simulate(List<Act> acts, int iterations, long seed) {
        Random rnd = new Random(seed);
        int n = acts.size();
        int[] finishes = new int[iterations];
        long[] crit = new long[n];
        int det = schedule(acts, null, null).finish;
        for (int it = 0; it < iterations; it++) {
            int[] d = new int[n];
            for (int a = 0; a < n; a++) { Act x = acts.get(a); d[a] = x.duration() == 0 ? 0 : triangular(rnd, Math.min(x.optimistic(), x.duration()), x.duration(), Math.max(x.pessimistic(), x.duration())); }
            Schedule s = schedule(acts, d, null);
            finishes[it] = s.finish;
            for (int a = 0; a < n; a++) if (s.critical(a)) crit[a]++;
        }
        double[] share = new double[n];
        for (int a = 0; a < n; a++) share[a] = (double) crit[a] / iterations;
        return new Simulation(iterations, seed, finishes, share, det);
    }

    // ---- calendar ---------------------------------------------------------------------------------------------------------------------------

    /** Working-day calendar: weekdays worked and holidays. Index 0 is the first working day on or after the start date. */
    public static final class Cal {
        private final Set<DayOfWeek> work;
        private final Set<LocalDate> holidays;
        private final LocalDate first;
        private final List<LocalDate> days = new ArrayList<>();

        public Cal(LocalDate start, Set<DayOfWeek> work, Set<LocalDate> holidays) {
            this.work = work.isEmpty() ? EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY) : work; this.holidays = holidays;
            LocalDate d = start;
            for (int guard = 0; guard < 4000 && !isWork(d); guard++) d = d.plusDays(1);
            this.first = d;
        }

        public static Cal standard(LocalDate start) { return new Cal(start, EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), Set.of()); }

        public boolean isWork(LocalDate d) { return work.contains(d.getDayOfWeek()) && !holidays.contains(d); }

        public LocalDate first() { return first; }

        /** Date of the working day with this index (index 0 = first working day). */
        public LocalDate dateAt(int i) {
            if (i < 0) i = 0;
            if (days.isEmpty()) days.add(first);
            while (days.size() <= i) { LocalDate d = days.get(days.size() - 1).plusDays(1); for (int guard = 0; guard < 4000 && !isWork(d); guard++) d = d.plusDays(1); days.add(d); }
            return days.get(i);
        }

        /** Number of working days from the first working day up to but not including {@code date} (the index of the first working day on or after it). */
        public int countBefore(LocalDate date) {
            if (!date.isAfter(first)) return 0;
            int lo = 0;
            while (dateAt(lo).isBefore(date)) lo++;
            return lo;
        }

        /** Start date of an activity at index {@code es}; finish date for an exclusive end index (a milestone finishes the day it starts). */
        public LocalDate startDate(int es) { return dateAt(es); }

        public LocalDate finishDate(int es, int ef) { return ef <= es ? dateAt(Math.max(0, es - 1)) : dateAt(ef - 1); }

        /** A milestone is dated the end of the working day before its slot (the day its predecessor finishes), so a closing milestone does not fall on the next working day. */
        public LocalDate startDate(int es, int ef) { return ef <= es ? finishDate(es, ef) : dateAt(es); }
    }
}
