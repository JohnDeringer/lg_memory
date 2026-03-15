package com.directed_ai.lg_memory.memory;

import java.time.Instant;
import java.util.List;

/**
 * A single memory note stored in the MemoryGraph.
 */
public record Note(
        String noteId,
        String title,
        String content,
        List<String> tags,
        Instant createdAt,
        String context,
        List<String> linkedNoteIds
) {
    public static Note of(String noteId, String title, String content, List<String> tags, String context) {
        return new Note(noteId, title, content, tags, Instant.now(), context, List.of());
    }

    public Note withLinks(List<String> linkedNoteIds) {
        return new Note(noteId, title, content, tags, createdAt, context, linkedNoteIds);
    }
}

