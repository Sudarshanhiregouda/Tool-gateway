package io.toolgate.eval;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class MetricsTest {
    @Test
    void countsHitsAtEachCutoffAndAnyGoldCounts() {
        Metrics m = new Metrics();
        m.add(List.of("a", "b"), Set.of("a"), 1);                      // rank 1
        m.add(List.of("x", "y", "z", "q", "b"), Set.of("b", "nope"), 2); // rank 5
        m.add(List.of("1", "2", "3", "4", "5", "6", "7", "c"), Set.of("c"), 3); // rank 8
        m.add(List.of("x"), Set.of("c"), 4);                           // miss
        assertThat(m.queries()).isEqualTo(4);
        assertThat(m.hitAt1()).isEqualTo(0.25);
        assertThat(m.hitAt5()).isEqualTo(0.5);
        assertThat(m.hitAt10()).isEqualTo(0.75);
        assertThat(m.mrr()).isCloseTo((1 + 0.2 + 0.125) / 4, within(1e-9));
    }

    @Test
    void latencyPercentiles() {
        Metrics m = new Metrics();
        for (int i = 1; i <= 100; i++) {
            m.add(List.of(), Set.of("a"), i);
        }
        assertThat(m.latencyPercentile(50)).isEqualTo(50);
        assertThat(m.latencyPercentile(95)).isEqualTo(95);
    }
}
