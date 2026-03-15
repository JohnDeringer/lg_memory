package com.directed_ai.lg_memory.memory;

import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.data.embedding.Embedding;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * In-memory graph of Notes with embedding-based similarity search and link traversal.
 */
@Component
public class MemoryGraph {

    private static final Logger log = LoggerFactory.getLogger(MemoryGraph.class);

    private final EmbeddingModel embeddingModel;
    private final Map<String, Note> notes = new ConcurrentHashMap<>();
    private final Map<String, float[]> embeddings = new ConcurrentHashMap<>();

    public MemoryGraph(EmbeddingModel embeddingModel) {
        this.embeddingModel = embeddingModel;
    }

    /** Store a note and compute its embedding. */
    public Note addNote(Note note) {
        notes.put(note.noteId(), note);
        try {
            Embedding emb = embeddingModel.embed(note.title() + "\n" + note.content()).content();
            embeddings.put(note.noteId(), emb.vector());
        } catch (Exception e) {
            log.warn("Could not embed note {}: {}", note.noteId(), e.getMessage());
        }
        return note;
    }

    /** Retrieve a note by ID. */
    public Optional<Note> getNote(String noteId) {
        return Optional.ofNullable(notes.get(noteId));
    }

    /** A note paired with its similarity score. */
    public record NoteMatch(Note note, double score) {}

    /** Semantic search — returns top-k notes with similarity scores. */
    public List<NoteMatch> searchWithScores(String query, int k) {
        if (notes.isEmpty()) return List.of();
        float[] queryVec;
        try {
            queryVec = embeddingModel.embed(query).content().vector();
        } catch (Exception e) {
            log.warn("Could not embed query: {}", e.getMessage());
            return List.of();
        }
        return notes.values().stream()
                .filter(n -> embeddings.containsKey(n.noteId()))
                .map(n -> new NoteMatch(n, cosineSimilarity(queryVec, embeddings.get(n.noteId()))))
                .sorted(Comparator.comparingDouble(nm -> -nm.score()))
                .limit(k)
                .collect(Collectors.toList());
    }

    /** Semantic search — returns top-k notes closest to the query. */
    public List<Note> search(String query, int k) {
        return searchWithScores(query, k).stream().map(NoteMatch::note).collect(Collectors.toList());
    }

    /** Return notes directly linked to the given note. */
    public List<Note> neighbors(String noteId) {
        Note note = notes.get(noteId);
        if (note == null) return List.of();
        return note.linkedNoteIds().stream()
                .map(notes::get)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /** Add a bidirectional link between two notes. */
    public void link(String noteIdA, String noteIdB) {
        updateLinks(noteIdA, noteIdB);
        updateLinks(noteIdB, noteIdA);
    }

    /**
     * We construct an agentic memory graph inspired by the Zettelkasten method,
     * where each interaction is stored as an atomic note.
     * We embed each note and connect it to semantically related notes using similarity scores.
     *
     * @param from
     * @param to
     */
    private void updateLinks(String from, String to) {
        Note n = notes.get(from);
        if (n == null) return;
        List<String> links = new ArrayList<>(n.linkedNoteIds());
        if (!links.contains(to)) {
            links.add(to);
            notes.put(from, n.withLinks(links));
        }
    }

    public int size() { return notes.size(); }

    private double cosineSimilarity(float[] a, float[] b) {
        double dot = 0, normA = 0, normB = 0;
        int len = Math.min(a.length, b.length);
        for (int i = 0; i < len; i++) {
            dot   += a[i] * b[i];
            normA += a[i] * a[i];
            normB += b[i] * b[i];
        }
        double denom = Math.sqrt(normA) * Math.sqrt(normB);
        return denom == 0 ? 0 : dot / denom;
    }
}

