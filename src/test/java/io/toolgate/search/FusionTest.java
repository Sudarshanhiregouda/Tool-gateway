package io.toolgate.search;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FusionTest {
    private static ToolHit hit(String server, String name) {
        return new ToolHit(server, name, "", 0);
    }

    @Test
    void toolRankedWellByBothListsWins() {
        List<ToolHit> keyword = List.of(hit("a", "x"), hit("b", "y"), hit("c", "z"));
        List<ToolHit> vector = List.of(hit("b", "y"), hit("d", "w"), hit("a", "x"));
        List<ToolHit> fused = ToolSearchService.fuse(List.of(keyword, vector), 10);
        assertThat(fused).extracting(ToolHit::id).startsWith("b/y", "a/x");
        assertThat(fused).hasSize(4);
    }

    @Test
    void respectsK() {
        List<ToolHit> a = List.of(hit("a", "1"), hit("a", "2"), hit("a", "3"));
        assertThat(ToolSearchService.fuse(List.of(a, List.of()), 2)).extracting(ToolHit::id)
                .containsExactly("a/1", "a/2");
    }

    @Test
    void scoreIsSumOfReciprocalRanks() {
        List<ToolHit> fused = ToolSearchService.fuse(List.of(List.of(hit("a", "x")), List.of(hit("a", "x"))), 1);
        assertThat(fused.get(0).score()).isEqualTo(2.0 / (ToolSearchService.RRF_K + 1));
    }
}
