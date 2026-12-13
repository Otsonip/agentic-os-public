package fi.otsonip.agentic.core.sandbox;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * How the harness asks Docker to do something. An interface so the sandbox can be tested without a
 * Docker daemon, and so one machine can reach its daemon differently from another (here: the engine
 * lives inside WSL, so the command prefix is {@code wsl.exe -d Debian -u root -- docker}).
 */
public interface DockerCli {

    record Result(int exit, String stdout, String stderr, long ms) {
    }

    Result run(List<String> argv, Duration timeout);

    /**
     * The real thing: a process, a timeout, and output that is read to the end.
     *
     * <p>On timeout the process is destroyed <b>forcibly</b> and the result says so — a sandbox that
     * outlives its limit is a resource leak that looks like a slow build.
     */
    static DockerCli process(List<String> prefix) {
        return (argv, timeout) -> {
            long start = System.nanoTime();
            ProcessBuilder pb = new ProcessBuilder();
            pb.command().addAll(prefix);
            pb.command().addAll(argv);
            pb.redirectErrorStream(false);
            try {
                Process p = pb.start();
                p.getOutputStream().close();
                // Both streams are drained on their own threads: reading stdout to EOF on this thread
                // would block until the command exits, and the timeout would never be reached.
                byte[][] out = new byte[2][];
                Thread stdout = Thread.ofVirtual().start(() -> out[0] = readAll(p.getInputStream()));
                Thread stderr = Thread.ofVirtual().start(() -> out[1] = readAll(p.getErrorStream()));
                boolean finished = p.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
                if (!finished) {
                    p.destroyForcibly();
                    p.waitFor(10, TimeUnit.SECONDS);
                }
                stdout.join(Duration.ofSeconds(5));
                stderr.join(Duration.ofSeconds(5));
                long ms = (System.nanoTime() - start) / 1_000_000;
                String so = out[0] == null ? "" : new String(out[0], StandardCharsets.UTF_8);
                String se = out[1] == null ? "" : new String(out[1], StandardCharsets.UTF_8);
                if (!finished) {
                    se = se + (se.isEmpty() ? "" : "\n") + "sandbox: killed after " + timeout.getSeconds() + " s";
                    return new Result(124, so, se, ms);
                }
                return new Result(p.exitValue(), so, se, ms);
            } catch (IOException e) {
                return new Result(127, "", "docker not runnable: " + e.getMessage(), 0);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return new Result(130, "", "interrupted", 0);
            }
        };
    }

    private static byte[] readAll(java.io.InputStream in) {
        try (in) {
            return in.readAllBytes();
        } catch (IOException e) {
            return new byte[0];
        }
    }
}
