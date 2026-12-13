package fi.otsonip.agentic.app.report;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The API is the contract both authors (a person and the agent) use, so the three things that matter
 * are pinned here: a good report is accepted, a bad one is refused with reasons, and a screenshot
 * travels with the report instead of beside it.
 */
class ReportsControllerTest {

    private MockMvc api(ReportStore store) {
        return MockMvcBuilders.standaloneSetup(new ReportsController(store)).build();
    }

    private String json(String kind, String source, String title) {
        return """
                {
                  "kind": "%s",
                  "source": "%s",
                  "title": "%s",
                  "body": "Kartta piirtyi ilman solmuja.",
                  "area": "surface",
                  "build": { "gitSha": "b241188", "version": "0.1.0", "locale": "en" },
                  "route": "/chat",
                  "viewport": { "w": 390, "h": 844 },
                  "region": { "x": 10, "y": 20, "w": 100, "h": 50 },
                  "run": { "sessionId": "s-1", "graphId": "architecture",
                           "surfaceId": "map-architecture", "lastUserMessage": "what is this?",
                           "turns": 3 },
                  "trace": [ { "name": "self.view", "ok": true, "ms": 26.0, "result": "{\\"ok\\":true}" } ],
                  "state": { "jobs": 0 },
                  "repro": [ "avaa /chat" ]
                }
                """.formatted(kind, source, title);
    }

    @Test
    void aReportFromTheAgentIsAcceptedWithoutAPicture() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));

        api(store).perform(post("/api/reports").contentType("application/json")
                        .content(json("bug", "agent", "The tool did not accept the argument")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.id").exists());
        assertEquals(1, store.list().size());
    }

    @Test
    void aBadReportIsRefusedWithEveryReason() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));

        api(store).perform(post("/api/reports").contentType("application/json")
                        .content(json("moan", "robot", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false))
                .andExpect(jsonPath("$.errors.length()").value(3));
        assertTrue(store.list().isEmpty(), "nothing was stored");
    }

    @Test
    void aScreenshotTravelsWithTheReport() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));
        // meta is a normal form field and shot is the file: a JSON *file* part cannot bind to a
        // String without a converter, and it would also make the browser side needlessly awkward.
        MockMultipartFile shot = new MockMultipartFile("shot", "screen.png", "image/png",
                ReportStoreTest.png());

        // .file() first: .param() returns the parent builder, which has no .file() any more.
        api(store).perform(multipart("/api/reports/upload")
                        .file(shot)
                        .param("meta", json("bug", "human", "Nappi on ruudun ulkopuolella")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shot").exists());

        Report stored = store.list().get(0);
        assertEquals(stored.id() + ".png", stored.shot());
        assertTrue(store.shot(stored.id()).isPresent(), "and the bytes are readable back");
    }

    @Test
    void theListIsSummariesNotBodies() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));
        store.save(ReportStoreTest.draft("feature", "human", "the 3D workspace"), null);

        api(store).perform(get("/api/reports"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.reports[0].title").value("the 3D workspace"))
                .andExpect(jsonPath("$.reports[0].hasShot").value(false));
    }

    @Test
    void oneReportComesBackInFullAndAMissingOneIs404() throws Exception {
        ReportStore store = new ReportStore(Files.createTempDirectory("reports"));
        Report saved = store.save(ReportStoreTest.draft("bug", "human", "yksi raportti"), null);

        api(store).perform(get("/api/reports/" + saved.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(saved.id()))
                .andExpect(jsonPath("$.title").value("yksi raportti"))
                .andExpect(jsonPath("$.trace[0].name").value("self.view"));

        api(store).perform(get("/api/reports/rpt-2026-12-06-9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.ok").value(false));
    }
}
