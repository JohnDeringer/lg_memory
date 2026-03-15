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
import org.bsc.langgraph4j.checkpoint.MemorySaver;
import org.bsc.langgraph4j.prebuilt.MessagesState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.CompletableFuture;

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

        compiledGraph = graph.compile(
                CompileConfig.builder().checkpointSaver(new MemorySaver()).build());
        log.info("AdaptiveMemoryAgent graph compiled successfully.");
    }

    // ── Nodes ──────────────────────────────────────────────────────────────────

    private CompletableFuture<Map<String, Object>> deliberateNode(AgentRunState s, RunnableConfig c) {
        RunSpec spec = s.runSpec().orElseThrow(() -> new IllegalStateException("run_spec missing from state"));
        String prompt = "Goal: " + spec.goal()
                + "\nConstraints: " + spec.constraints()
                + "\nDecide whether to use fast or deep reasoning. "
                + "Respond with mode (fast|deep), reason, and suggestedFirstStep.";
        DeliberationDecision decision = deliberator.deliberate(prompt);
        log.info("[deliberate] mode={} reason={}", decision.getMode(), decision.getReason());
        return completedFuture(Map.of(
                "decision",               decision,
                "budget_calls_remaining", spec.maxToolCalls(),
                "tool_calls_used",        0));
    }

    private CompletableFuture<Map<String, Object>> agentNode(AgentRunState s, RunnableConfig c) {
        boolean fast = "fast".equalsIgnoreCase(
                s.decision().map(DeliberationDecision::getMode).orElse("deep"));
        ChatModel model = fast ? fastModel : deepModel;
        ChatRequest req = ChatRequest.builder()
                .messages(new ArrayList<>(s.messages()))
                .toolSpecifications(toolSpecs)
                .build();
        AiMessage ai = model.chat(req).aiMessage();
        log.info("[agent] hasToolCalls={} text={}", ai.hasToolExecutionRequests(),
                ai.text() != null ? ai.text().substring(0, Math.min(80, ai.text().length())) : "");
        return completedFuture(Map.of("messages", List.of(ai)));
    }

    private CompletableFuture<Map<String, Object>> toolsNode(AgentRunState s, RunnableConfig c) {
        List<ChatMessage> msgs = s.messages();
        AiMessage last = (AiMessage) msgs.getLast();
        List<ChatMessage> results = new ArrayList<>();
        for (ToolExecutionRequest req : last.toolExecutionRequests()) {
            String result = executeToolCall(req);
            log.info("[tools] executed={} resultLen={}", req.name(), result.length());
            results.add(ToolExecutionResultMessage.from(req, result));
        }
        int used = s.toolCallsUsed() + last.toolExecutionRequests().size();
        return completedFuture(Map.of("messages", results, "tool_calls_used", used));
    }

    private CompletableFuture<Map<String, Object>> finalizeNode(AgentRunState s, RunnableConfig c) {
        List<ChatMessage> msgs = new ArrayList<>(s.messages());
        msgs.add(UserMessage.from("Produce the final answer in "
                + s.runSpec().map(RunSpec::deliverableFormat).orElse("markdown") + " format."));
        ChatResponse resp = deepModel.chat(ChatRequest.builder().messages(msgs).build());
        String output = resp.aiMessage().text();
        log.info("[finalize] outputLen={}", output.length());
        return completedFuture(Map.of("final_output", output, "messages", List.of(resp.aiMessage())));
    }

    /**
     * Reflexion node — stores an atomic note (Zettelkasten-style) containing the goal and
     * final output as JSON content, then auto-links the new note to semantically similar
     * existing notes using cosine similarity (threshold ≥ 0.4).
     */
    private CompletableFuture<Map<String, Object>> reflectNode(AgentRunState s) {
        // Fix 3: content is {"goal": "...", "final": "..."} JSON
        String goal   = s.runSpec().map(RunSpec::goal).orElse("");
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

        // Fix 1: timestamp-based note ID matching notebook format
        String noteId = "note_" + System.currentTimeMillis();

        Note note = Note.of(noteId,
                ref.getNoteTitle(),
                contentJson,
                Optional.ofNullable(ref.getNoteTags()).orElse(List.of()),
                goal);
        memoryGraph.addNote(note);
        log.info("[reflect] saved note='{}' id={}", note.title(), noteId);

        // Fix 4: auto-link to semantically similar existing notes (score >= 0.4)
        List<MemoryGraph.NoteMatch> similar = memoryGraph.searchWithScores(goal + " " + output, 5);
        for (MemoryGraph.NoteMatch match : similar) {
            if (!match.note().noteId().equals(noteId) && match.score() >= 0.4) {
                memoryGraph.link(noteId, match.note().noteId());
                log.info("[reflect] linked {} → {} (score={})", noteId, match.note().noteId(), match.score());
            }
        }

        return completedFuture(Map.of("last_note_id", noteId));
    }

    // ── Routing ────────────────────────────────────────────────────────────────

    private CompletableFuture<String> routeAgent(AgentRunState s) {
        List<ChatMessage> msgs = s.messages();
        if (!msgs.isEmpty()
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
     * @param threadId conversation/session ID used by the MemorySaver checkpointer
     * @return the final answer string
     */
    public String runAgent(RunSpec spec, String threadId) throws Exception {
        Map<String, Object> input = new HashMap<>();
        input.put("run_spec", spec);
        input.put(MessagesState.MESSAGES_STATE, List.of(
                SystemMessage.from(
                        "You are a research agent with access to web-fetch and a memory graph. "
                        + "Use your tools to accomplish the user goal, then produce a clear final answer."),
                UserMessage.from(spec.goal())));

        RunnableConfig runCfg = RunnableConfig.builder().threadId(threadId).build();
        var result = compiledGraph.invoke(input, runCfg);
        return result.flatMap(st -> st.<String>value("final_output")).orElse("No output produced.");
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
