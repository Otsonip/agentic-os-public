package fi.otsonip.agentic.app.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/**
 * W1.4, the second half: the dialog gets a prefilled form, and the draft disappears the moment a report
 * is filed. The negative assertions are the important ones — a draft is not a report.
 */
class ReportDraftEndpointTest {

    private static ReportsController controller(Path dir) {
        return new ReportsController(new ReportStore(dir.resolve("reports")));
    }

    @Test
    void withNoDraftTheEndpointSaysNoContent(@TempDir Path dir) throws Exception {
        var mvc = standaloneSetup(controller(dir)).build();
        mvc.perform(get("/api/reports/draft")).andExpect(status().isNoContent());
    }

    @Test
    void aDraftIsReturnedForPrefillAndIsNotInTheQueue(@TempDir Path dir) throws Exception {
        ReportStore store = new ReportStore(dir.resolve("reports"));
        store.putDraft(Map.of("kind", "bug", "title", "graph.load fails", "body", "empty view",
                "area", "chat", "saved", false));

        var mvc = standaloneSetup(new ReportsController(store)).build();
        mvc.perform(get("/api/reports/draft"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("graph.load fails"))
                .andExpect(jsonPath("$.saved").value(false));

        assertTrue(store.list().isEmpty(), "a draft never enters the queue");
    }

    @Test
    void filingConsumesTheDraftSoTheFormDoesNotComeBack(@TempDir Path dir) throws Exception {
        ReportStore store = new ReportStore(dir.resolve("reports"));
        store.putDraft(Map.of("kind", "bug", "title", "a title", "body", "b", "area", "chat", "saved", false));
        var mvc = standaloneSetup(new ReportsController(store)).build();

        mvc.perform(post("/api/reports")
                        .contentType("application/json")
                        .content("{\"kind\":\"bug\",\"source\":\"agent\",\"title\":\"a title\","
                                + "\"body\":\"b\",\"area\":\"chat\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true));

        mvc.perform(get("/api/reports/draft")).andExpect(status().isNoContent());
        assertEquals(1, store.list().size());
    }
}
