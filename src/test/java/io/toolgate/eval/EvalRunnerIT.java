package io.toolgate.eval;

import io.toolgate.IntegrationTest;
import io.toolgate.registry.ToolDefinition;
import io.toolgate.registry.ToolRegistryService;
import io.toolgate.search.SearchMode;
import io.toolgate.search.ToolSearchService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@IntegrationTest
class EvalRunnerIT {
    @Autowired
    ToolRegistryService registry;
    @Autowired
    ToolSearchService search;
    @Autowired
    com.fasterxml.jackson.databind.ObjectMapper json;

    private EvalData.Catalog catalog() {
        List<EvalData.Server> servers = new ArrayList<>();
        for (String s : List.of("github", "jira", "slack", "gmail", "datadog", "dropbox")) {
            servers.add(new EvalData.Server(s, List.of(
                    new ToolDefinition("create_item", "Create an item in " + s, null),
                    new ToolDefinition("delete_item", "Delete an item from " + s, null))));
        }
        return new EvalData.Catalog("tiny", servers);
    }

    @Test
    void scoresEveryQueryInEveryPoolSizeAndCleansUp() {
        EvalRunner runner = new EvalRunner(registry, search, json);
        List<EvalData.Query> queries = List.of(
                new EvalData.Query("q1", "create an item in jira", List.of("jira/create_item"), "precise"),
                new EvalData.Query("q2", "remove the dropbox item", List.of("dropbox/delete_item"), "casual"),
                new EvalData.Query("q3", "create an item anywhere",
                        List.of("github/create_item", "jira/create_item"), "unnamed"));
        List<Map<String, Object>> rows = runner.evaluate(catalog(), queries, List.of("4", "all"),
                List.of(SearchMode.KEYWORD, SearchMode.HYBRID), 1);
        assertThat(rows).hasSize(4);
        assertThat(rows).allSatisfy(r -> assertThat(r.get("queries")).isEqualTo(3));
        assertThat(rows.get(2).get("poolSize")).isEqualTo(12);
        assertThat((double) rows.get(3).get("hitAt10")).isEqualTo(1.0);
        assertThat(registry.count("eval-4-0")).isZero();
        assertThat(registry.count("eval-12-0")).isZero();
    }

    @Test
    void failsFastWhenAQueryHasNoGoldToolInTheCatalog() {
        EvalRunner runner = new EvalRunner(registry, search, json);
        List<EvalData.Query> queries = List.of(new EvalData.Query("q", "x", List.of("nope/none"), "precise"));
        assertThatThrownBy(() -> runner.evaluate(catalog(), queries, List.of("all"), List.of(SearchMode.KEYWORD), 1))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("q");
    }
}
