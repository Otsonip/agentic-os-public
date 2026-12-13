package fi.otsonip.agentic.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * agentic-os harness.
 *
 * <p>Layer 1 (harness): chat, model loop, tool execution, sandbox.
 * Layer 2 (protocol): JSON surfaces + component registry, validated before render.
 * Layer 3 (engine): deterministic Monte-Carlo process simulation.
 */
@SpringBootApplication
@org.springframework.scheduling.annotation.EnableScheduling
public class AgenticOsApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgenticOsApplication.class, args);
    }
}
