package io.toolgate.registry;

import io.toolgate.IntegrationTest;
import io.toolgate.search.SearchMode;
import io.toolgate.search.ToolHit;
import io.toolgate.search.ToolSearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@IntegrationTest
class ToolRegistryIT {
    private static final String NS = "it-registry";

    @Autowired
    ToolRegistryService registry;
    @Autowired
    ToolSearchService search;

    @BeforeEach
    void clean() {
        registry.clear(NS);
        registry.clear(NS + "-other");
    }

    private static ToolDefinition tool(String name, String description) {
        return new ToolDefinition(name, description, null);
    }

    @Test
    void syncMirrorsTheServersToolList() {
        registry.syncServer(NS, "github", List.of(tool("create_issue", "Create an issue"),
                tool("close_issue", "Close an issue")));
        assertThat(registry.count(NS)).isEqualTo(2);

        // close_issue disappears from tools/list, create_issue changes its description
        registry.syncServer(NS, "github", List.of(tool("create_issue", "Open a new bug report")));
        assertThat(registry.count(NS)).isEqualTo(1);
        List<ToolHit> hits = search.search(NS, "bug report", 5, SearchMode.KEYWORD);
        assertThat(hits).extracting(ToolHit::id).containsExactly("github/create_issue");
        assertThat(hits.get(0).description()).isEqualTo("Open a new bug report");
    }

    @Test
    void emptyListRemovesTheServer() {
        registry.syncServer(NS, "slack", List.of(tool("send_message", "Send a message")));
        registry.syncServer(NS, "slack", List.of());
        assertThat(registry.count(NS)).isZero();
    }

    @Test
    void namespacesAreIsolated() {
        registry.syncServer(NS, "jira", List.of(tool("create_issue", "Create a ticket")));
        registry.syncServer(NS + "-other", "linear", List.of(tool("create_issue", "Create an issue")));
        assertThat(search.search(NS, "create ticket issue", 10, SearchMode.HYBRID))
                .extracting(ToolHit::server).containsOnly("jira");
    }

    @Test
    void rejectsDuplicateNamesAndUnsafeIdentifiers() {
        assertThatThrownBy(() -> registry.syncServer(NS, "s", List.of(tool("a", "x"), tool("a", "y"))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Duplicate");
        assertThatThrownBy(() -> registry.syncServer(NS, "bad server/../x", List.of(tool("a", "x"))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(registry.count(NS)).isZero();
    }
}
