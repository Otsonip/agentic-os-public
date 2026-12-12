package fi.otsonip.agentic.app.docs;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The package is a claim too, and it has no runtime to test: these assertions are about the files a
 * person receives. A release script that quietly includes a key, or a Dockerfile that starts nothing,
 * would pass every other test in this repository.
 */
class PackagingTest {

    private static final Path ROOT = Path.of("..").toAbsolutePath().normalize();

    private static String read(String relative) throws IOException {
        return Files.readString(ROOT.resolve(relative));
    }

    @Test
    void theExampleEnvironmentNamesKeysAndAssignsNone() throws IOException {
        String env = read(".env.example");
        List<String> assignments = env.lines()
                .map(String::strip)
                .filter(l -> l.contains("=") && !l.startsWith("#"))
                .toList();
        assertFalse(assignments.isEmpty(), "the example has to name what a run needs");
        for (String line : assignments) {
            String name = line.substring(0, line.indexOf('=')).strip().toUpperCase();
            String value = line.substring(line.indexOf('=') + 1).strip();
            boolean secret = name.contains("KEY") || name.contains("SECRET")
                    || name.contains("TOKEN") || name.contains("PASSWORD");
            // A model name or a mode is documentation; a key must be empty, because an example
            // that carries a working value is how a key ends up in a repository.
            assertTrue(!secret || value.isEmpty(),
                    "a secret must be empty in the example, not a working value: " + line);
        }
    }

    @Test
    void theGatewayImageStartsTheGatewayAndNothingElse() throws IOException {
        String dockerfile = read("docker/Dockerfile.gateway");
        assertTrue(dockerfile.contains("fi.otsonip.agentic.gateway.GatewayMain"),
                "the image's entrypoint is the gateway main class");
        assertTrue(dockerfile.contains("3128"), "and it listens on the proxy port");
        assertTrue(dockerfile.contains("USER 10001"), "and it does not run as root");
    }

    @Test
    void theGatewayImageCopiesWhatTheBuildActuallyProduces() throws IOException {
        // The image copies gateway/target/lib and the jar. For a while nothing produced the lib directory,
        // so `docker build` failed and the egress smoke test never reached a policy check — the trust
        // boundary was unproven because of a missing plugin execution, not a wrong rule. This test keeps
        // the three names in step: the Dockerfile's COPY, the pom's output directory, and the script.
        String dockerfile = read("docker/Dockerfile.gateway");
        String pom = read("gateway/pom.xml");

        assertTrue(dockerfile.contains("COPY gateway/target/lib/"), "the image copies lib/");
        assertTrue(pom.contains("<outputDirectory>${project.build.directory}/lib</outputDirectory>"),
                "the build has to put the runtime dependencies in exactly that directory");
        assertTrue(pom.contains("<includeScope>runtime</includeScope>"),
                "and only the runtime scope: a test jar in the image is dead weight a reviewer must read");
        assertTrue(pom.contains("<phase>package</phase>"), "bound to package, so `mvn package` is enough");

        String script = read("tools/gateway-image.sh");
        assertTrue(script.contains("gateway/target/lib"),
                "the script the Dockerfile's comment promises has to check the same path");
        assertTrue(Files.isExecutable(ROOT.resolve("tools/gateway-image.sh")));
    }

    @Test
    void theReleaseRefusesToCarryASecretOrState() throws IOException {
        String script = read("tools/release.sh");
        assertTrue(script.contains("for forbidden in .env data"),
                "the release must check what it must not contain");
        assertTrue(Files.isExecutable(ROOT.resolve("tools/release.sh")));
        assertTrue(Files.isExecutable(ROOT.resolve("tools/install-check.sh")));

        String check = read("tools/install-check.sh");
        assertTrue(check.contains("outside the repository"),
                "the install check must refuse a package inside the repository");
    }
}
