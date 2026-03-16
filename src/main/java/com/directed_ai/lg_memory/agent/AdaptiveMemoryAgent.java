package com.directed_ai.lg_memory.agent;

import com.directed_ai.lg_memory.memory.MemoryGraph;
import com.directed_ai.lg_memory.memory.Note;
import com.directed_ai.lg_memory.model.DeliberationDecision;
import com.directed_ai.lg_memory.model.Reflection;
import com.directed_ai.lg_memory.model.RunSpec;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.agent.tool.ToolSpecifications;
import dev.langchain4j.data.message.*;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.service.AiServices;
import jakarta.annotation.PostConstruct;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.StateGraph;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import static java.util.concurrent.CompletableFuture.completedFuture;
import static org.bsc.langgraph4j.StateGraph.END;
import static org.bsc.langgraph4j.StateGraph.START;



@Service
public class AdaptiveMemoryAgent {

    private static final Logger log = LoggerFactory.getLogger(AdaptiveMemoryAgent.class);

    private final ChatModel deepModel;
    private final ChatModel fastModel;
    private final AgentTools agentTools;
    private final MemoryGraph memoryGraph;

    private CompiledGraph<AgentRunState> compiledGraph;
    private List<ToolSpecification> toolSpecs;

    /** Messages stored outside graph state to avoid NotSerializableException in Checkpoint.copyOf(). */
    private final Map<String, List<ChatMessage>> messagesByRunId = new ConcurrentHashMap<>();

    interface Deliberator { DeliberationDecision deliberate(String input); }
    interface Reflector   { Reflection reflect(String input); }

    private Deliberator deliberator;
    private Reflector   reflector;

    public AdaptiveMemoryAgent(
            ChatModel chatLanguageModel,
            @Qualifier("fastChatLanguageModel") ChatModel fastChatLanguageModel,
            AgentTools agentTools,
            MemoryGraph memoryGraph) {
        this.deepModel   = chatLanguageModel;
        this.fastModel   = fastChatLanguageModel;
        this.agentTools  = agentTools;
        this.memoryGraph = memoryGraph;
    }

    @PostConstruct
    void buildGraph() throws Exception {
        toolSpecs   = ToolSpecifications.toolSpecificationsFrom(agentTools);
        deliberator = AiServices.create(Deliberator.class, deepModel);
        reflector   = AiServices.create(Reflector.class,   deepModel);

        var graph = new StateGraph<>(AgentRunState.SCHEMA, AgentRunState::new)
                .addNode("deliberate", this::deliberateNode)
                .addNode("agent",      this::agentNode)
                .addNode("tools",      this::toolsNode)
                .addNode("finalize",   this::finalizeNode)
                .addNode("reflect",    this::reflectNode)
                .addEdge(START,        "deliberate")
                .addEdge("deliberate", "agent")
                .addConditionalEdges("agent", this::routeAgent,
                        Map.of("tools", "tools", "finalize", "finalize"))
                .addEdge("tools",    "agent")
                .addEdge("finalize", "reflect")
                .addEdge("reflect",  END);

        compiledGraph = graph.compile(CompileConfig.builder().build());
        log.info("AdaptiveMemoryAgent graph compiled successfully.");
    }

    // ── Nodes ──────────────────────────────────────────────────────────────────

    private CompletableFuture<Map<String, Object>> deliberateNode(AgentRunState s, RunnableConfig c) {
        String prompt = "Goal: " + s.goal()
                + "\nConstraints: " + s.constraints()
                + "\nDecide whether to use fast or deep reasoning. "
                + "Respond with mode (fast|deep), reason, and suggestedFirstStep.";
        DeliberationDecision decision = deliberator.deliberate(prompt);
        log.info("[deliberate] mode={} reason={}", decision.getMode(), decision.getReason());
        return completedFuture(Map.of(
                "decision_mode",          decision.getMode(),
                "budget_calls_remaining", s.maxToolCalls(),
                "tool_calls_used",        0));
    }

    private CompletableFuture<Map<String, Object>> agentNode(AgentRunState s, RunnableConfig c) {
        ChatModel model = "fast".equalsIgnoreCase(s.decisionMode()) ? fastModel : deepModel;
        List<ChatMessage> msgs = messagesByRunId.get(s.runId());
        AiMessage ai = model.chat(ChatRequest.builder()
                .messages(msgs)
                .toolSpecifications(toolSpecs)
                .build()).aiMessage();
        msgs.add(ai);
        log.info("[agent] hasToolCalls={}", ai.hasToolExecutionRequests());
        return completedFuture(Map.of());
    }

    private CompletableFuture<Map<String, Object>> toolsNode(AgentRunState s, RunnableConfig c) {
        List<ChatMessage> msgs = messagesByRunId.get(s.runId());
        AiMessage last = (AiMessage) msgs.getLast();
        int count = 0;
        for (ToolExecutionRequest req : last.toolExecutionRequests()) {
            String result = executeToolCall(req);
            log.info("[tools] executed={} resultLen={}", req.name(), result.length());
            msgs.add(ToolExecutionResultMessage.from(req, result));
            count++;
        }
        return completedFuture(Map.of("tool_calls_used", s.toolCallsUsed() + count));
    }

    private CompletableFuture<Map<String, Object>> finalizeNode(AgentRunState s, RunnableConfig c) {
        List<ChatMessage> msgs = messagesByRunId.get(s.runId());
        msgs.add(UserMessage.from("Produce the final answer in " + s.deliverableFormat() + " format."));
        ChatResponse resp = deepModel.chat(ChatRequest.builder().messages(msgs).build());
        String output = resp.aiMessage().text();
        msgs.add(resp.aiMessage());
        log.info("[finalize] outputLen={}", output.length());
        return completedFuture(Map.of("final_output", output));
    }

    private CompletableFuture<Map<String, Object>> reflectNode(AgentRunState s) {
        String goal   = s.goal();
        String output = s.finalOutput().orElse("");
        String contentJson;
        try {
            contentJson = new com.fasterxml.jackson.databind.ObjectMapper()
                    .writeValueAsString(Map.of("goal", goal, "final", output));
        } catch (Exception e) {
            contentJson = "{\"goal\":\"" + goal + "\",\"final\":\"" + output + "\"}";
        }
        Reflection ref = reflector.reflect(
                "Goal: " + goal + "\nOutput: " + output + "\nToolsUsed: " + s.toolCallsUsed());
        String noteId = "note_" + System.currentTimeMillis();
        Note note = Note.of(noteId, ref.getNoteTitle(), contentJson,
                Optional.ofNullable(ref.getNoteTags()).orElse(List.of()), goal);
        memoryGraph.addNote(note);
        log.info("[reflect] saved note='{}' id={}", note.title(), noteId);
        memoryGraph.searchWithScores(goal + " " + output, 5).stream()
                .filter(m -> !m.note().noteId().equals(noteId) && m.score() >= 0.4)
                .forEach(m -> {
                    memoryGraph.link(noteId, m.note().noteId());
                    log.info("[reflect] linked {} → {} (score={})", noteId, m.note().noteId(), m.score());
                });
        return completedFuture(Map.of("last_note_id", noteId));
    }

    // ── Routing ────────────────────────────────────────────────────────────────

    private CompletableFuture<String> routeAgent(AgentRunState s) {
        List<ChatMessage> msgs = messagesByRunId.get(s.runId());
        if (msgs != null && !msgs.isEmpty()
                && msgs.getLast() instanceof AiMessage ai
                && ai.hasToolExecutionRequests()
                && s.toolCallsUsed() < s.budgetCallsRemaining()) {
            return completedFuture("tools");
        }
        return completedFuture("finalize");
    }

    // ── Public API ─────────────────────────────────────────────────────────────

    /**
     * Run the adaptive memory agent.
     *
     * @param spec     what the agent should do
     * @param threadId conversation/session ID (passed to RunnableConfig)
     * @return the final answer string
     */
    public String runAgent(RunSpec spec, String threadId) throws Exception {
        String runId = "run_" + System.currentTimeMillis();

        // Messages live outside the graph state — no serialization needed
        messagesByRunId.put(runId, new ArrayList<>(List.of(
                SystemMessage.from(
                        "You are a research agent with access to web-fetch and a memory graph. "
                        + "Use your tools to accomplish the user goal, then produce a clear final answer."),
                UserMessage.from(spec.goal()))));

        Map<String, Object> input = new HashMap<>();
        input.put("run_id",             runId);
        input.put("goal",               spec.goal());
        input.put("constraints",        spec.constraints());
        input.put("deliverable_format", spec.deliverableFormat());
        input.put("decision_mode",      "deep");
        input.put("budget_calls_remaining", spec.maxToolCalls());
        input.put("max_tool_calls",     spec.maxToolCalls());
        input.put("tool_calls_used",    0);

        try {
            RunnableConfig runCfg = RunnableConfig.builder().threadId(threadId).build();
            var result = compiledGraph.invoke(input, runCfg);
            return result.flatMap(st -> st.<String>value("final_output")).orElse("No output produced.");
        } finally {
            messagesByRunId.remove(runId);
        }
    }

    // ── Tool dispatch ──────────────────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    private String executeToolCall(ToolExecutionRequest req) {
        try {
            Map<String, Object> args = new com.fasterxml.jackson.databind.ObjectMapper()
                    .readValue(req.arguments(), Map.class);
            return switch (req.name()) {
                case "webGet"          -> agentTools.webGet((String) args.get("url"));
                case "memorySearch"    -> agentTools.memorySearch(
                        (String) args.get("query"),
                        ((Number) args.getOrDefault("k", 3)).intValue());
                case "memoryNeighbors" -> agentTools.memoryNeighbors((String) args.get("noteId"));
                default -> "Unknown tool: " + req.name();
            };
        } catch (Exception e) {
            log.error("[tools] dispatch error for {}: {}", req.name(), e.getMessage());
            return "ERROR: " + e.getMessage();
        }
    }
}
