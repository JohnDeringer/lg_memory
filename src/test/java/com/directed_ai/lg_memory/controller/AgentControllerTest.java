package com.directed_ai.lg_memory.controller;

import com.directed_ai.lg_memory.agent.AdaptiveMemoryAgent;
import com.directed_ai.lg_memory.agent.AgentTools;
import com.directed_ai.lg_memory.memory.MemoryGraph;
import com.directed_ai.lg_memory.memory.Note;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AgentController.class)
class AgentControllerTest {

    @Autowired MockMvc mockMvc;

    @MockitoBean AdaptiveMemoryAgent agent;
    @MockitoBean MemoryGraph         memoryGraph;
    @MockitoBean AgentTools          agentTools;

    // ── POST /agent/run ───────────────────────────────────────────────────────

    @Test
    @DisplayName("POST /agent/run returns 200 and agent output")
    void run_success() throws Exception {
        when(agent.runAgent(any(), eq("thread-1"))).thenReturn("Agent answer");

        mockMvc.perform(post("/agent/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"goal":"test goal","threadId":"thread-1","maxToolCalls":5}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.threadId").value("thread-1"))
                .andExpect(jsonPath("$.output").value("Agent answer"));
    }

    @Test
    @DisplayName("POST /agent/run returns 500 when agent throws")
    void run_agentThrows_returns500() throws Exception {
        when(agent.runAgent(any(), any())).thenThrow(new RuntimeException("graph failed"));

        mockMvc.perform(post("/agent/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"goal":"test goal","threadId":"thread-1","maxToolCalls":5}
                                """))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.output").value("ERROR: graph failed"));
    }

    @Test
    @DisplayName("POST /agent/run applies RunRequest defaults when fields are null")
    void run_nullFields_defaultsApplied() {
        AgentController.RunRequest req = new AgentController.RunRequest("goal", null, 0, null);
        assertThat(req.constraints()).isEmpty();
        assertThat(req.maxToolCalls()).isEqualTo(10);
        assertThat(req.threadId()).isEqualTo("default");
    }

    // ── GET /memory/search ────────────────────────────────────────────────────

    @Test
    @DisplayName("GET /memory/search returns JSON from agentTools")
    void search_returnsJson() throws Exception {
        String json = "[{\"note_id\":\"note_1\",\"score\":0.9,\"title\":\"T\",\"tags\":[],\"content_preview\":\"...\"}]";
        when(agentTools.memorySearch("incident", 3)).thenReturn(json);

        mockMvc.perform(get("/memory/search").param("q", "incident").param("k", "3"))
                .andExpect(status().isOk())
                .andExpect(content().json(json));
    }

    @Test
    @DisplayName("GET /memory/search uses default k=3 when k is omitted")
    void search_defaultK() throws Exception {
        when(agentTools.memorySearch(eq("incident"), eq(3))).thenReturn("[]");

        mockMvc.perform(get("/memory/search").param("q", "incident"))
                .andExpect(status().isOk())
                .andExpect(content().string("[]"));
    }

    // ── GET /memory/neighbors ─────────────────────────────────────────────────

    @Test
    @DisplayName("GET /memory/neighbors returns JSON from agentTools")
    void neighbors_returnsJson() throws Exception {
        when(agentTools.memoryNeighbors("note_123")).thenReturn("[]");

        mockMvc.perform(get("/memory/neighbors").param("noteId", "note_123"))
                .andExpect(status().isOk())
                .andExpect(content().string("[]"));
    }

    // ── GET /memory/note/{noteId} ─────────────────────────────────────────────

    @Test
    @DisplayName("GET /memory/note/{noteId} returns 200 and note fields when note exists")
    void note_found_returns200() throws Exception {
        Note note = Note.of("note_123", "My Note", "content here", List.of("tag1"), "ctx");
        when(memoryGraph.getNote("note_123")).thenReturn(Optional.of(note));

        mockMvc.perform(get("/memory/note/note_123"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.note_id").value("note_123"))
                .andExpect(jsonPath("$.title").value("My Note"))
                .andExpect(jsonPath("$.tags[0]").value("tag1"))
                .andExpect(jsonPath("$.content").value("content here"));
    }

    @Test
    @DisplayName("GET /memory/note/{noteId} returns 404 when note does not exist")
    void note_notFound_returns404() throws Exception {
        when(memoryGraph.getNote("note_999")).thenReturn(Optional.empty());

        mockMvc.perform(get("/memory/note/note_999"))
                .andExpect(status().isNotFound());
    }
}

