package com.assessment.orchestrator.agent;

import com.assessment.orchestrator.engine.Json;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Comparator;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/** The project the agents work on. It is only ever read; changes happen in a copy. */
public record SourceTree(Path root) {

    private static final Set<String> SKIPPED = Set.of("target", "data", ".git", ".idea", "node_modules");

    /** Changes whenever any source file changes, which sends the run back to the analysis stage. */
    public String fingerprint() {
        TreeMap<String, String> hashes = new TreeMap<>();
        forEachFile(file -> hashes.put(relative(file),
                Json.sha256(Base64.getEncoder().encodeToString(Files.readAllBytes(file)))));
        return Json.hash(hashes);
    }

    public void copyTo(Path target) {
        delete(target);
        forEachFile(file -> {
            Path copy = target.resolve(relative(file));
            Files.createDirectories(copy.getParent());
            Files.copy(file, copy);
        });
    }

    public String read(String path) {
        try {
            return Files.readString(root.resolve(path), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + path, e);
        }
    }

    String relative(Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    @FunctionalInterface
    interface FileAction {
        void accept(Path file) throws IOException;
    }

    void forEachFile(FileAction action) {
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : (Iterable<Path>) files.filter(Files::isRegularFile).filter(this::included).sorted()::iterator) {
                action.accept(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private boolean included(Path file) {
        for (Path part : root.relativize(file)) {
            if (SKIPPED.contains(part.toString())) {
                return false;
            }
        }
        return true;
    }

    static void delete(Path directory) {
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : (Iterable<Path>) files.sorted(Comparator.reverseOrder())::iterator) {
                file.toFile().setWritable(true); // git marks its objects read-only, which blocks deletion on Windows
                Files.delete(file);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
