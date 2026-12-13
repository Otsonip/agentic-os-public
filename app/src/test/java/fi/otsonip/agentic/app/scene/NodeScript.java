package fi.otsonip.agentic.app.scene;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Runs a node script in the repository so browser logic can be tested without a browser. */
public final class NodeScript {

    public record Result(int exit, String stdout, String stderr) {
        public boolean ok() {
            return exit == 0;
        }
    }

    private NodeScript() {
    }

    public static Result run(Path repoRoot, String scriptRelative) throws Exception {
        Process process = null;
        for (String node : candidates()) {
            try {
                ProcessBuilder pb = new ProcessBuilder(node, repoRoot.resolve(scriptRelative).toString());
                pb.directory(repoRoot.toFile());
                process = pb.start();
                break;
            } catch (Exception ignored) {
                // a missing binary is not a failing test; a wrong one is
            }
        }
        if (process == null) {
            return new Result(-1, "", "node missing");
        }
        String out;
        String err;
        try (InputStream in = process.getInputStream()) {
            out = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (InputStream in = process.getErrorStream()) {
            err = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        boolean done = process.waitFor(120, TimeUnit.SECONDS);
        return new Result(done ? process.exitValue() : -2, out, err);
    }

    private static List<String> candidates() {
        List<String> out = new ArrayList<>();
        String env = System.getenv("NODE");
        if (env != null && !env.isBlank()) {
            out.add(env);
        }
        out.add("node");
        out.add("C:/Program Files/nodejs/node.exe");
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) {
            out.add(local + "/hermes/tools/node-26.7.0-win32-x64/node.exe");
        }
        return out;
    }
}
