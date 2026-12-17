package io.toolgate.registry;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolDefinitionTest {
    @Test
    void searchTextHasServerNameDescriptionAndParameters() throws Exception {
        var schema = new ObjectMapper().readTree("{\"properties\":{\"run_id\":{},\"step\":{}}}");
        var tool = new ToolDefinition("get_build_logs", "Fetch logs of a build.", schema);
        assertThat(tool.searchText("github_actions"))
                .isEqualTo("github actions get build logs. Fetch logs of a build. run id step");
    }

    @Test
    void pgVectorLiteral() {
        assertThat(PgVector.literal(new float[]{0.5f, -1f})).isEqualTo("[0.5,-1.0]");
    }
}
