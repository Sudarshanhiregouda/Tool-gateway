package io.toolgate.api;

import io.toolgate.IntegrationTest;
import io.toolgate.registry.ToolRegistryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
@AutoConfigureMockMvc
class ToolControllerIT {
    private static final String NS = "it-api";

    @Autowired
    MockMvc mvc;
    @Autowired
    ToolRegistryService registry;

    @BeforeEach
    void clean() {
        registry.clear(NS);
    }

    @Test
    void syncThenSearch() throws Exception {
        mvc.perform(put("/api/servers/slack/tools").header("X-Toolgate-Namespace", NS)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"tools":[{"name":"send_message","description":"Send a message to a Slack channel.",
                                  "inputSchema":{"type":"object","properties":{"channel":{},"text":{}}}},
                                 {"name":"set_status","description":"Set the user's Slack status."}]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tools").value(2))
                .andExpect(jsonPath("$.namespaceTotal").value(2));

        mvc.perform(get("/api/tools/search").header("X-Toolgate-Namespace", NS)
                        .param("q", "post a note in the deploys channel").param("k", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("hybrid"))
                .andExpect(jsonPath("$.tools[0].server").value("slack"))
                .andExpect(jsonPath("$.tools[0].name").value("send_message"));

        mvc.perform(get("/api/servers").header("X-Toolgate-Namespace", NS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].server").value("slack"))
                .andExpect(jsonPath("$[0].tools").value(2));
    }

    @Test
    void rejectsBadInput() throws Exception {
        mvc.perform(put("/api/servers/slack/tools").header("X-Toolgate-Namespace", NS)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"tools\":[{\"description\":\"no name\"}]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/tools/search").header("X-Toolgate-Namespace", NS).param("q", "x").param("k", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
        mvc.perform(put("/api/servers/bad%20name/tools").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tools\":[]}"))
                .andExpect(status().isBadRequest());
    }
}
