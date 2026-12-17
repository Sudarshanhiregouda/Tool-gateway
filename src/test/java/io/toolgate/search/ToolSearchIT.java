package io.toolgate.search;

import io.toolgate.IntegrationTest;
import io.toolgate.registry.ToolDefinition;
import io.toolgate.registry.ToolRegistryService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@IntegrationTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ToolSearchIT {
    private static final String NS = "it-search";

    @Autowired
    ToolRegistryService registry;
    @Autowired
    ToolSearchService search;

    @BeforeAll
    void load() {
        registry.clear(NS);
        for (String tracker : List.of("github", "jira", "linear")) {
            registry.syncServer(NS, tracker, List.of(
                    new ToolDefinition("create_issue", "Create a new issue in a " + tracker + " project.", null),
                    new ToolDefinition("close_issue", "Close or resolve a " + tracker + " issue.", null)));
        }
        registry.syncServer(NS, "pagerduty", List.of(
                new ToolDefinition("acknowledge_alert", "Acknowledge an incident so on-call stops being paged.", null)));
        registry.syncServer(NS, "openweather", List.of(
                new ToolDefinition("current_weather", "Get current weather conditions for a city.", null)));
    }

    @ParameterizedTest
    @EnumSource(SearchMode.class)
    void findsTheNamedProductsTool(SearchMode mode) {
        assertThat(search.search(NS, "open a new issue in jira for the login bug", 3, mode))
                .extracting(ToolHit::id).first().isEqualTo("jira/create_issue");
    }

    @Test
    void vectorSearchUnderstandsParaphrase() {
        // no shared keyword with "Get current weather conditions": only meaning links them
        assertThat(search.search(NS, "is it raining in pune right now", 1, SearchMode.VECTOR))
                .extracting(ToolHit::id).containsExactly("openweather/current_weather");
    }

    @Test
    void hybridKeepsBothSignals() {
        assertThat(search.search(NS, "stop pagerduty from paging me", 2, SearchMode.HYBRID))
                .extracting(ToolHit::id).first().isEqualTo("pagerduty/acknowledge_alert");
    }

    @Test
    void validatesInput() {
        assertThatThrownBy(() -> search.search(NS, " ", 5, SearchMode.HYBRID))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> search.search(NS, "x", 0, SearchMode.HYBRID))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> search.search(NS, "x", 101, SearchMode.HYBRID))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keywordSearchWithOnlySymbolsReturnsNothingInsteadOfFailing() {
        assertThat(search.search(NS, "&& || !!", 5, SearchMode.KEYWORD)).isEmpty();
    }
}
