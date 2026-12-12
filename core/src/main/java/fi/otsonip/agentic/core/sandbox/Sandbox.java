package fi.otsonip.agentic.core.sandbox;

import java.util.List;

/**
 * Where a command runs when it is not the harness's own code.
 *
 * <p>The contract is deliberately small: run one command, return its exit code and output, and give the
 * caller the file tree the container sees. Everything that makes it a <i>sandbox</i> — the image, the
 * limits, the network, the mount — is fixed when it is built, not chosen per call, because a boundary a
 * caller can widen is not a boundary.
 */
public interface Sandbox {

    /** One finished command. Output is captured, never streamed into the harness's own log. */
    record Outcome(int exit, String stdout, String stderr, long ms) {

        public boolean ok() {
            return exit == 0;
        }
    }

    /**
     * Runs {@code command} with a shell inside the sandbox, in the sandbox's working directory.
     *
     * @param timeoutSeconds hard limit; the sandbox is killed, not left running
     */
    Outcome exec(String command, int timeoutSeconds);

    /** The files the container sees under {@code /work}. Writes here are visible inside, nothing else is. */
    WorkspaceFs files();

    /** Whether this sandbox can actually run anything (a Docker daemon answered, at least once). */
    boolean available();

    /** One line for the log and the audit: image, limits, network. No secrets, no host paths. */
    String describe();

    /** Names of the tools this sandbox makes possible; empty when there is no sandbox at all. */
    List<String> toolNames();
}
