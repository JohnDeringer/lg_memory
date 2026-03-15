package com.directed_ai.lg_memory.agent;

import com.directed_ai.lg_memory.memory.MemoryGraph;
import com.directed_ai.lg_memory.memory.Note;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.langchain4j.agent.tool.Tool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tools available to the agent: web fetch, memory search, and memory neighbor traversal.
 */
@Component
public class AgentTools {

    private static final Logger log = LoggerFactory.getLogger(AgentTools.class);
    private static final int MAX_BODY_CHARS = 4000;

    private final MemoryGraph memoryGraph;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public AgentTools(MemoryGraph memoryGraph) {
        this.memoryGraph = memoryGraph;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Tool("Fetch the text content of a web page given its URL. Returns up to 4000 characters.")
    public String webGet(String url) {
        log.debug("webGet: {}", url);
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            String body = resp.body();
            return body.length() > MAX_BODY_CHARS ? body.substring(0, MAX_BODY_CHARS) + "…" : body;
        } catch (IOException | InterruptedException e) {
            log.warn("webGet failed for {}: {}", url, e.getMessage());
            return "ERROR: " + e.getMessage();
        }
    }

    @Tool("Search the memory graph for notes semantically similar to the query. Returns a JSON array with note_id, score, title, tags, and content_preview.")
    public String memorySearch(String query, int k) {
        log.debug("memorySearch: query={} k={}", query, k);
        List<MemoryGraph.NoteMatch> results = memoryGraph.searchWithScores(query, k);
        if (results.isEmpty()) return "[]";
        try {
            List<Map<String, Object>> out = new ArrayList<>();
            for (MemoryGraph.NoteMatch m : results) {
                Note n = m.note();
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("note_id", n.noteId());
                entry.put("score",   Math.round(m.score() * 10000.0) / 10000.0);
                entry.put("title",   n.title());
                entry.put("tags",    n.tags());
                entry.put("content_preview", snippet(n.content()));
                out.add(entry);
            }
            return objectMapper.writeValueAsString(out);
        } catch (Exception e) {
            log.warn("memorySearch serialisation error: {}", e.getMessage());
            return "[]";
        }
    }

    @Tool("Retrieve the notes directly linked to the note with the given noteId. Returns a JSON array.")
    public String memoryNeighbors(String noteId) {
        log.debug("memoryNeighbors: noteId={}", noteId);
        List<Note> neighbors = memoryGraph.neighbors(noteId);
        if (neighbors.isEmpty()) return "[]";
        try {
            List<Map<String, Object>> out = new ArrayList<>();
            for (Note n : neighbors) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("note_id", n.noteId());
                entry.put("title",   n.title());
                entry.put("tags",    n.tags());
                entry.put("content_preview", snippet(n.content()));
                out.add(entry);
            }
            return objectMapper.writeValueAsString(out);
        } catch (Exception e) {
            log.warn("memoryNeighbors serialisation error: {}", e.getMessage());
            return "[]";
        }
    }

    private String snippet(String text) {
        return text != null && text.length() > 300 ? text.substring(0, 300) + "…" : text;
    }
}

