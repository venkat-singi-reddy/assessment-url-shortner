package com.assessment.orchestrator.governance;

import com.assessment.orchestrator.engine.Json;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Append-only event log. Each event contains the hash of the one before it, so changing or removing
 * an event breaks the chain from that point on.
 */
public final class AuditLog {

    public enum Type {
        RUN_STARTED, RUN_RESUMED, RUN_FINISHED, PLANNED, STAGE_STARTED, ATTEMPT_FAILED, FALLBACK_USED,
        STAGE_SUCCEEDED, STAGE_FAILED, INVALIDATED, ROLLED_BACK, WAITING_FOR_HUMAN, HUMAN_DECISION, SAFE_STOP
    }

    public record Event(int sequence, Instant at, String actor, Type type, String stage,
                        Map<String, String> details, String previousHash, String hash) {

        private String computeHash() {
            return Json.hash(new Event(sequence, at, actor, type, stage, details, previousHash, null));
        }
    }

    private static final String GENESIS = "0".repeat(64);

    private final Path file;
    private final Clock clock;
    private final Consumer<Event> listener;
    private final List<Event> events;

    public AuditLog(Path file, Clock clock, Consumer<Event> listener) {
        this.file = file;
        this.clock = clock;
        this.listener = listener;
        this.events = new ArrayList<>(read(file));
    }

    public synchronized void append(String actor, Type type, String stage, Map<String, String> details) {
        Event unsigned = new Event(events.size() + 1, clock.instant(), actor, type, stage,
                new TreeMap<>(details), head(), null);
        Event event = new Event(unsigned.sequence(), unsigned.at(), actor, type, stage, unsigned.details(),
                unsigned.previousHash(), unsigned.computeHash());
        try {
            Files.writeString(file, Json.write(event) + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            throw new UncheckedIOException("Audit log not writable; refusing to continue unaudited", e);
        }
        events.add(event);
        listener.accept(event);
    }

    public synchronized String head() {
        return events.isEmpty() ? GENESIS : events.getLast().hash();
    }

    public synchronized List<Event> events() {
        return List.copyOf(events);
    }

    /**
     * @param expectedHead a hash that must be in the log, which reveals events cut off the end
     * @return the first problem found, or empty when the log is intact
     */
    public synchronized Optional<String> verify(String expectedHead) {
        String previous = GENESIS;
        boolean headSeen = expectedHead == null || expectedHead.equals(GENESIS);
        for (int i = 0; i < events.size(); i++) {
            Event event = events.get(i);
            if (event.sequence() != i + 1 || !event.previousHash().equals(previous)
                    || !event.computeHash().equals(event.hash())) {
                return Optional.of("Audit log was altered at event " + (i + 1));
            }
            previous = event.hash();
            headSeen |= previous.equals(expectedHead);
        }
        return headSeen ? Optional.empty() : Optional.of("Audit log is missing events at the end");
    }

    private static List<Event> read(Path file) {
        if (!Files.exists(file)) {
            return List.of();
        }
        try {
            List<Event> events = new ArrayList<>();
            for (String line : Files.readAllLines(file)) {
                events.add(Json.MAPPER.readValue(line, Event.class));
            }
            return events;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read audit log " + file, e);
        }
    }
}
