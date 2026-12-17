package io.toolgate.api;

import io.toolgate.IntegrationTest;
import io.toolgate.registry.ToolRegistryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
@AutoConfigureMockMvc
class ToolControllerIT {
    /** Tenants and keys come from application-test.yml. */
    private static final String NS = "it-api";
    private static final String KEY = "it-api-test-key-0001";
    private static final String OTHER = "other-team";
    private static final String OTHER_KEY = "other-team-test-key-0002";

    private static final String SLACK = """
            {"tools":[{"name":"send_message","description":"Send a message to a Slack channel.",
              "inputSchema":{"type":"object","properties":{"channel":{},"text":{}}}},
             {"name":"set_status","description":"Set the user's Slack status."}]}""";

    @Autowired
    MockMvc mvc;
    @Autowired
    ToolRegistryService registry;

    @BeforeEach
    void clean() {
        registry.clear(NS);
        registry.clear(OTHER);
    }

    static MockHttpServletRequestBuilder sync(String key, String server, String body) {
        return put("/api/servers/" + server + "/tools").header("X-API-Key", key)
                .contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void syncThenSearch() throws Exception {
        mvc.perform(sync(KEY, "slack", SLACK))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tools").value(2))
                .andExpect(jsonPath("$.namespaceTotal").value(2));

        mvc.perform(get("/api/tools/search").header("X-API-Key", KEY)
                        .param("q", "post a note in the deploys channel").param("k", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("hybrid"))
                .andExpect(jsonPath("$.tools[0].server").value("slack"))
                .andExpect(jsonPath("$.tools[0].name").value("send_message"));

        mvc.perform(get("/api/servers").header("X-API-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].server").value("slack"))
                .andExpect(jsonPath("$[0].tools").value(2));
    }

    @Test
    void namespaceComesFromTheKey() throws Exception {
        mvc.perform(sync(KEY, "slack", SLACK)).andExpect(status().isOk());
        mvc.perform(get("/api/tools/search").header("X-API-Key", OTHER_KEY).param("q", "send a slack message"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tools").isEmpty());
        mvc.perform(delete("/api/namespaces/" + NS).header("X-API-Key", OTHER_KEY))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/namespaces/" + NS).header("X-API-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(2));
    }

    @Test
    void requestsNeedAValidKey() throws Exception {
        mvc.perform(get("/api/servers")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/servers").header("X-API-Key", "made-up-key-made-up-key")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void rejectsBadInput() throws Exception {
        mvc.perform(sync(KEY, "slack", "{\"tools\":[{\"description\":\"no name\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0]").exists());
        mvc.perform(get("/api/tools/search").header("X-API-Key", KEY).param("q", "x").param("k", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").exists());
        mvc.perform(get("/api/tools/search").header("X-API-Key", KEY).param("q", "x").param("mode", "magic"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(containsString("keyword, vector or hybrid")));
        mvc.perform(get("/api/tools/search").header("X-API-Key", KEY).param("q", "x").param("k", "ten"))
                .andExpect(status().isBadRequest());
        mvc.perform(sync(KEY, "bad%20name", "{\"tools\":[]}"))
                .andExpect(status().isBadRequest());
        mvc.perform(sync(KEY, "slack", "{\"tools\":[{\"name\":\"t\",\"description\":\"" + "x".repeat(300_000) + "\"}]}"))
                .andExpect(status().isPayloadTooLarge());
    }
}
