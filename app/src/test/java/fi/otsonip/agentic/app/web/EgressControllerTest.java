package fi.otsonip.agentic.app.web;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

/**
 * The approval side: a grant is written with a window, the window is capped, and a missing host is a
 * refusal rather than a grant to "" — an empty host would match nothing and look like it worked.
 */
class EgressControllerTest {

    @Test
    void aGrantIsWrittenAndVisibleImmediately(@TempDir Path dir) throws Exception {
        var mvc = standaloneSetup(new EgressController(dir.toString())).build();

        mvc.perform(post("/api/egress/grant")
                        .contentType("application/json")
                        .content("{\"host\":\"repo.maven.apache.org\",\"port\":443,"
                                + "\"sandbox\":\"sbx-1\",\"minutes\":20,\"reason\":\"a build\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ok").value(true))
                .andExpect(jsonPath("$.host").value("repo.maven.apache.org"))
                .andExpect(jsonPath("$.minutes").value(20));

        mvc.perform(get("/api/egress/grants"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.items[0].active").value(true))
                .andExpect(jsonPath("$.items[0].sandbox").value("sbx-1"));
    }

    @Test
    void theWindowIsCappedSoAForgottenGrantStillEnds(@TempDir Path dir) throws Exception {
        var mvc = standaloneSetup(new EgressController(dir.toString())).build();
        mvc.perform(post("/api/egress/grant")
                        .contentType("application/json")
                        .content("{\"host\":\"x.example\",\"minutes\":99999}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.minutes").value(EgressController.MAX_MINUTES));
    }

    @Test
    void aGrantCanBeRevokedThroughTheSameDoor(@TempDir Path dir) throws Exception {
        var mvc = standaloneSetup(new EgressController(dir.toString())).build();
        mvc.perform(post("/api/egress/grant").contentType("application/json")
                .content("{\"host\":\"pypi.org\",\"port\":443,\"minutes\":30}"))
                .andExpect(status().isOk());

        mvc.perform(post("/api/egress/revoke").contentType("application/json")
                        .content("{\"host\":\"pypi.org\",\"port\":443}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.removed").value(1));

        mvc.perform(get("/api/egress/grants")).andExpect(jsonPath("$.count").value(0));
    }

    @Test
    void aGrantWithoutAHostIsRefused(@TempDir Path dir) throws Exception {
        var mvc = standaloneSetup(new EgressController(dir.toString())).build();
        mvc.perform(post("/api/egress/grant")
                        .contentType("application/json")
                        .content("{\"port\":443}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.ok").value(false));
        assert !Files.exists(dir.resolve("egress-grants.json"));
    }
}
