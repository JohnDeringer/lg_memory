package com.directed_ai.lg_memory.controller;

import com.directed_ai.lg_memory.memory.MemoryGraph;
import com.directed_ai.lg_memory.model.RunSpec;
import com.directed_ai.lg_memory.agent.AdaptiveMemoryAgent;
import com.directed_ai.lg_memory.agent.AgentTools;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST API for the adaptive memory agent and memory graph.
 *
 * POST  /agent/run          — run the agent with a goal
 * GET   /memory/search      — semantic search over stored notes
 * GET   /memory/neighbors   — fetch linked neighbors of a note
 * GET   /memory/note/{id}   — fetch a single note by ID
 */
@RestController
public class AgentController {

    private final AdaptiveMemoryAgent agent;
    private final MemoryGraph memoryGraph;
    private final AgentTools agentTools;

    public AgentController(AdaptiveMemoryAgent agent,
                           MemoryGraph memoryGraph,
                           AgentTools agentTools) {
        this.agent       = agent;
        this.memoryGraph = memoryGraph;
        this.agentTools  = agentTools;
    }

    // ── Agent run ──────────────────────────────────────────────────────────────

    public record RunRequest(
            String goal,
            List<String> constraints,
            int maxToolCalls,
            String threadId) {

        public RunRequest {
            if (constraints  == null) constraints  = List.of();
            if (maxToolCalls == 0)    maxToolCalls  = 10;
            if (threadId     == null) threadId      = "default";
        }
    }

    public record RunResponse(String threadId, String output) {}

    @PostMapping("/agent/run")
    public ResponseEntity<RunResponse> run(@RequestBody RunRequest req) {
        try {
            RunSpec spec = RunSpec.of(req.goal(), req.constraints(), req.maxToolCalls());
            String output = agent.runAgent(spec, req.threadId());
            return ResponseEntity.ok(new RunResponse(req.threadId(), output));
        } catch (Exception e) {
            return ResponseEntity.internalServerError()
                    .body(new RunResponse(req.threadId(), "ERROR: " + e.getMessage()));
        }
    }

    // ── Memory search ──────────────────────────────────────────────────────────

    @GetMapping("/memory/search")
    public ResponseEntity<String> search(
            @RequestParam String q,
            @RequestParam(defaultValue = "3") int k) {
        // Returns the same JSON format shown in the markdown sample
        return ResponseEntity.ok(agentTools.memorySearch(q, k));
    }

    // ── Memory neighbors ───────────────────────────────────────────────────────

    @GetMapping("/memory/neighbors")
    public ResponseEntity<String> neighbors(@RequestParam String noteId) {
        return ResponseEntity.ok(agentTools.memoryNeighbors(noteId));
    }

    // ── Single note ────────────────────────────────────────────────────────────

    @GetMapping("/memory/note/{noteId}")
    public ResponseEntity<?> note(@PathVariable String noteId) {
        return memoryGraph.getNote(noteId)
                .<ResponseEntity<?>>map(n -> ResponseEntity.ok(Map.of(
                        "note_id",  n.noteId(),
                        "title",    n.title(),
                        "tags",     n.tags(),
                        "content",  n.content(),
                        "links",    n.linkedNoteIds(),
                        "created",  n.createdAt().toString())))
                .orElse(ResponseEntity.notFound().build());
    }
}

