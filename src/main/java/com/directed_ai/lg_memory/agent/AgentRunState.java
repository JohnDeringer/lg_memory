package com.directed_ai.lg_memory.agent;

import com.directed_ai.lg_memory.model.DeliberationDecision;
import com.directed_ai.lg_memory.model.RunSpec;
import dev.langchain4j.data.message.ChatMessage;
import org.bsc.langgraph4j.prebuilt.MessagesState;
import org.bsc.langgraph4j.state.Channel;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * LangGraph4j state for the adaptive memory agent.
 * Extends MessagesState to get the appending messages channel,
 * plus custom fields for run spec, decision, budget, and output.
 */
public class AgentRunState extends MessagesState<ChatMessage> {

    public static final Map<String, Channel<?>> SCHEMA;

    static {
        SCHEMA = new HashMap<>(MessagesState.SCHEMA);
        // All other keys use the default last-value channel
    }

    public AgentRunState(Map<String, Object> initData) {
        super(initData);
    }

    public Optional<RunSpec> runSpec() {
        return value("run_spec");
    }

    public Optional<DeliberationDecision> decision() {
        return value("decision");
    }

    public Optional<String> finalOutput() {
        return value("final_output");
    }

    public int budgetCallsRemaining() {
        return this.<Integer>value("budget_calls_remaining").orElse(10);
    }

    public int toolCallsUsed() {
        return this.<Integer>value("tool_calls_used").orElse(0);
    }

    public Optional<String> lastNoteId() {
        return value("last_note_id");
    }
}

