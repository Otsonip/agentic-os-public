package fi.otsonip.agentic.core.sandbox;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * A Docker container per command: no long-lived sandbox to leak, and no state that outlives the work.
 *
 * <p>Every flag here is a boundary and none of them is optional:
 *
 * <ul>
 *   <li>{@code --network} — the default is {@code none}: a sandbox with no route anywhere. Attaching
 *       it to an {@code --internal} network (whose only exit is the gateway) is a deployment decision
 *       made in configuration, never by the caller.</li>
 *   <li>{@code --cpus}, {@code --memory}, {@code --pids-limit} — a runaway build dies at its limit
 *       instead of taking the machine with it.</li>
 *   <li>{@code --read-only} + a writable {@code /tmp} — the image cannot be modified; the only writable
 *       place is the mounted workspace and a size-capped tmpfs.</li>
 *   <li>{@code --cap-drop ALL} + {@code no-new-privileges} — nothing in the container can gain a
 *       capability it was not started with.</li>
 *   <li><b>the mount is the whole interface</b>: the container sees {@code /work} and nothing else of
 *       the host. There is no path from a command to the repository, the vault or {@code data/}.</li>
 * </ul>
 *
 * <p>The timeout is enforced by killing the process (see {@link DockerCli#process}), so a command that
 * ignores SIGTERM cannot hold the turn open.
 */
public final class DockerSandbox implements Sandbox {

    private static final int MAX_OUTPUT = 64 * 1024;

    private final WorkspaceFs files;
    private final DockerCli cli;
    private final String image;
    private final String network;
    private final String mountSource;
    private final double cpus;
    private final int memoryMb;
    private final int pids;
    private final java.util.concurrent.atomic.AtomicInteger seq =
            new java.util.concurrent.atomic.AtomicInteger();
    private Boolean available;

    public DockerSandbox(WorkspaceFs files, DockerCli cli, String image, String network,
                         String mountSource, double cpus, int memoryMb, int pids) {
        this.files = files;
        this.cli = cli;
        this.image = image;
        this.network = network == null || network.isBlank() ? "none" : network;
        this.mountSource = mountSource;
        this.cpus = cpus <= 0 ? 1.0 : cpus;
        this.memoryMb = memoryMb <= 0 ? 768 : memoryMb;
        this.pids = pids <= 0 ? 256 : pids;
    }

    /** The command line, exposed so a test can assert the boundary instead of trusting a comment. */
    public List<String> argv(String command) {
        return argv(command, "agentic-sbx");
    }

    public List<String> argv(String command, String name) {
        List<String> argv = new ArrayList<>();
        argv.add("run");
        argv.add("--rm");
        argv.add("--name");
        argv.add(name);
        argv.add("--network=" + network);
        argv.add("--cpus=" + cpus);
        argv.add("--memory=" + memoryMb + "m");
        argv.add("--pids-limit=" + pids);
        argv.add("--read-only");
        argv.add("--tmpfs");
        argv.add("/tmp:rw,noexec,nosuid,size=64m");
        argv.add("--cap-drop");
        argv.add("ALL");
        argv.add("--security-opt");
        argv.add("no-new-privileges");
        argv.add("-v");
        argv.add(mountSource + ":/work:rw");
        argv.add("-w");
        argv.add("/work");
        argv.add("-e");
        argv.add("HOME=/work");
        argv.add(image);
        argv.add("sh");
        argv.add("-lc");
        argv.add(command);
        return argv;
    }

    @Override
    public Outcome exec(String command, int timeoutSeconds) {
        int limit = Math.max(1, Math.min(600, timeoutSeconds <= 0 ? 120 : timeoutSeconds));
        String name = "agentic-sbx-" + seq.incrementAndGet();
        DockerCli.Result r = cli.run(argv(command, name), Duration.ofSeconds(limit));
        if (r.exit() == 124) {
            // Killing the CLI does not necessarily stop the container: remove it by name, or a
            // timed-out build keeps running with the machine's CPU.
            cli.run(List.of("rm", "-f", name), Duration.ofSeconds(15));
        }
        return new Outcome(r.exit(), cut(r.stdout()), cut(r.stderr()), r.ms());
    }

    @Override
    public WorkspaceFs files() {
        return files;
    }

    @Override
    public boolean available() {
        if (available == null) {
            DockerCli.Result r = cli.run(List.of("version", "--format", "{{.Server.Version}}"),
                    Duration.ofSeconds(10));
            available = r.exit() == 0 && !r.stdout().isBlank();
        }
        return available;
    }

    @Override
    public String describe() {
        return "image=" + image + " network=" + network + " cpus=" + cpus + " mem=" + memoryMb + "MiB"
                + " pids=" + pids + " workdir=/work";
    }

    @Override
    public List<String> toolNames() {
        return List.of("sandbox.exec", "sandbox.fs.read", "sandbox.fs.write", "sandbox.fs.list");
    }

    private static String cut(String s) {
        if (s == null) {
            return "";
        }
        if (s.length() <= MAX_OUTPUT) {
            return s;
        }
        return s.substring(0, MAX_OUTPUT) + "\n… truncated at " + MAX_OUTPUT + " characters";
    }
}
