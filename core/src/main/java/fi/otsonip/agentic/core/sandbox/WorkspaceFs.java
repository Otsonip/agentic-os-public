package fi.otsonip.agentic.core.sandbox;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * A jailed view of one directory tree.
 *
 * <p>Stage 1 of the sandbox: the agent may read and write only under {@code root}. Every path is
 * normalised, checked for traversal, checked against a deny list, and — for existing paths —
 * resolved through {@code toRealPath()} so a symlink or junction pointing outside the root is
 * rejected rather than followed.
 *
 * <p>This is a <em>correctness</em> boundary, not a security boundary against hostile local code:
 * the process can still do anything the OS user can. That is exactly why stage 2 replaces it with
 * a container plus a gateway, and why the interface here is narrow enough to be reimplemented
 * against a remote container later.
 */
public final class WorkspaceFs {

    public static final long MAX_FILE_BYTES = 4L * 1024 * 1024;
    public static final int MAX_FILES = 5_000;
    public static final int MAX_LIST = 1_000;

    private static final Set<String> DENIED_SEGMENTS = Set.of(
            ".git", ".mvn", ".idea", ".vscode", ".ssh", "node_modules", "__pycache__");

    private final Path root;

    public WorkspaceFs(Path root) throws IOException {
        if (root == null) {
            throw new IllegalArgumentException("root is required");
        }
        Path abs = root.toAbsolutePath().normalize();
        if (!Files.isDirectory(abs)) {
            Files.createDirectories(abs);
        }
        this.root = abs.toRealPath();
    }

    public Path root() {
        return root;
    }

    /** Resolves a workspace-relative path, refusing anything that escapes the root. */
    public Path resolve(String relative) {
        if (relative == null || relative.isBlank()) {
            return root;
        }
        String normalizedInput = relative.replace('\\', '/');
        if (normalizedInput.startsWith("/") || normalizedInput.matches("^[A-Za-z]:.*")) {
            throw new SandboxException("absolute paths are not allowed: " + relative);
        }
        for (String segment : normalizedInput.split("/")) {
            if (segment.equals("..")) {
                throw new SandboxException("path traversal is not allowed: " + relative);
            }
            if (DENIED_SEGMENTS.contains(segment)) {
                throw new SandboxException("access to '" + segment + "' is not allowed");
            }
        }
        Path candidate = root.resolve(normalizedInput).normalize();
        if (!candidate.startsWith(root)) {
            throw new SandboxException("path escapes the workspace: " + relative);
        }
        // Resolve symlinks/junctions for the deepest existing ancestor.
        Path existing = candidate;
        while (existing != null && !Files.exists(existing, LinkOption.NOFOLLOW_LINKS)) {
            existing = existing.getParent();
        }
        if (existing != null) {
            try {
                Path real = existing.toRealPath();
                if (!real.startsWith(root)) {
                    throw new SandboxException("path resolves outside the workspace: " + relative);
                }
            } catch (IOException e) {
                throw new SandboxException("cannot resolve path: " + relative);
            }
        }
        return candidate;
    }

    public String read(String relative) {
        Path p = resolve(relative);
        if (!Files.isRegularFile(p)) {
            throw new SandboxException("not a file: " + relative);
        }
        try {
            long size = Files.size(p);
            if (size > MAX_FILE_BYTES) {
                throw new SandboxException("file too large: " + size + " bytes (max " + MAX_FILE_BYTES + ")");
            }
            return Files.readString(p, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new SandboxException("cannot read " + relative + ": " + e.getMessage());
        }
    }

    public void write(String relative, String content) {
        if (content == null) {
            throw new SandboxException("content is required");
        }
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_FILE_BYTES) {
            throw new SandboxException("content too large: " + bytes.length + " bytes (max " + MAX_FILE_BYTES + ")");
        }
        Path p = resolve(relative);
        if (Files.isDirectory(p)) {
            throw new SandboxException("is a directory: " + relative);
        }
        try {
            Files.createDirectories(p.getParent());
            Files.write(p, bytes);
        } catch (IOException e) {
            throw new SandboxException("cannot write " + relative + ": " + e.getMessage());
        }
    }

    public void append(String relative, String content) {
        String existing = Files.isRegularFile(resolve(relative)) ? read(relative) : "";
        write(relative, existing + content);
    }

    public List<String> list(String relative) {
        return list(relative, 2);
    }

    /** Recursive listing of workspace-relative paths, at most {@code depth} levels deep. */
    public List<String> list(String relative, int depth) {
        Path base = resolve(relative);
        if (!Files.isDirectory(base)) {
            throw new SandboxException("not a directory: " + relative);
        }
        List<String> out = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(base, Math.max(1, depth))) {
            walk.filter(p -> !p.equals(base))
                    .forEach(p -> {
                        if (out.size() >= MAX_LIST) {
                            return;
                        }
                        if (DENIED_SEGMENTS.contains(p.getFileName().toString())) {
                            return;
                        }
                        String rel = root.relativize(p).toString().replace('\\', '/');
                        out.add(Files.isDirectory(p) ? rel + "/" : rel);
                    });
        } catch (IOException e) {
            throw new SandboxException("cannot list " + relative + ": " + e.getMessage());
        }
        out.sort(Comparator.naturalOrder());
        return out;
    }

    public int countFiles() {
        try (Stream<Path> walk = Files.walk(root)) {
            long c = walk.filter(Files::isRegularFile).count();
            return (int) Math.min(Integer.MAX_VALUE, c);
        } catch (IOException e) {
            return Integer.MAX_VALUE;
        }
    }

    public boolean exists(String relative) {
        return Files.exists(resolve(relative));
    }

    public void delete(String relative) {
        Path p = resolve(relative);
        if (p.equals(root)) {
            throw new SandboxException("cannot delete the workspace root");
        }
        try {
            if (Files.isDirectory(p)) {
                Files.walkFileTree(p, new SimpleFileVisitor<>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                        Files.delete(file);
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                        Files.delete(dir);
                        return FileVisitResult.CONTINUE;
                    }
                });
            } else {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            throw new SandboxException("cannot delete " + relative + ": " + e.getMessage());
        }
    }

    public static final class SandboxException extends RuntimeException {
        public SandboxException(String message) {
            super(message);
        }
    }
}
