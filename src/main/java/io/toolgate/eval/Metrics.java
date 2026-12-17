package io.toolgate.eval;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** Accumulates retrieval quality and latency for one (pool size, mode) cell. */
public class Metrics {
    private int queries;
    private int hit1;
    private int hit5;
    private int hit10;
    private double reciprocalRankSum;
    private final List<Double> latenciesMs = new ArrayList<>();

    /** Records one query: {@code ranked} is the returned tool ids in order, {@code gold} the correct ids. */
    public void add(List<String> ranked, Set<String> gold, double latencyMs) {
        queries++;
        latenciesMs.add(latencyMs);
        int rank = -1;
        for (int i = 0; i < ranked.size(); i++) {
            if (gold.contains(ranked.get(i))) {
                rank = i + 1;
                break;
            }
        }
        if (rank == -1) {
            return;
        }
        reciprocalRankSum += 1.0 / rank;
        if (rank <= 1) {
            hit1++;
        }
        if (rank <= 5) {
            hit5++;
        }
        if (rank <= 10) {
            hit10++;
        }
    }

    public int queries() {
        return queries;
    }

    public double hitAt1() {
        return ratio(hit1);
    }

    public double hitAt5() {
        return ratio(hit5);
    }

    public double hitAt10() {
        return ratio(hit10);
    }

    public double mrr() {
        return queries == 0 ? 0 : reciprocalRankSum / queries;
    }

    public double latencyPercentile(double p) {
        if (latenciesMs.isEmpty()) {
            return 0;
        }
        List<Double> sorted = new ArrayList<>(latenciesMs);
        Collections.sort(sorted);
        int idx = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, idx)));
    }

    private double ratio(int n) {
        return queries == 0 ? 0 : (double) n / queries;
    }
}
