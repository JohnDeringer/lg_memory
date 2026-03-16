package com.directed_ai.lg_memory.agent;

import org.bsc.langgraph4j.state.AgentState;
import org.bsc.langgraph4j.state.Channel;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * LangGraph4j state for the adaptive memory agent.
 *
 * Only serializable types (String, Integer) are stored here so that
 * Checkpoint.copyOf() — called internally between every node — does not
 * fail with NotSerializableException.
 *
 * ChatMessage objects are kept outside the graph state in
 * AdaptiveMemoryAgent.messagesByRunId, looked up via the "run_id" key.
 */
public class AgentRunState extends AgentState {

    /** No special channels — all keys use last-value semantics. */
    public static final Map<String, Channel<?>> SCHEMA = Map.of();

    public AgentRunState(Map<String, Object> data) {
        super(data);
    }

    public String runId()             { return value("run_id", ""); }
    public String goal()              { return value("goal", ""); }
    public String deliverableFormat() { return value("deliverable_format", "markdown"); }
    public String decisionMode()      { return value("decision_mode", "deep"); }
    public int budgetCallsRemaining() { return value("budget_calls_remaining", 10); }
    public int toolCallsUsed()        { return value("tool_calls_used", 0); }
    public int maxToolCalls()         { return value("max_tool_calls", 10); }

    public Optional<String> finalOutput() { return value("final_output"); }
    public Optional<String> lastNoteId()  { return value("last_note_id"); }

    @SuppressWarnings("unchecked")
    public List<String> constraints() {
        return this.<List<String>>value("constraints").orElse(List.of());
    }
}

