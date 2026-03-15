package com.directed_ai.lg_memory.model;

/**
 * Structured output from the deliberate node.
 * The LLM decides whether to use fast or deep reasoning mode.
 */
public class DeliberationDecision {

    private String mode;        // "fast" or "deep"
    private String reason;
    private String suggestedFirstStep;

    public DeliberationDecision() {}

    public DeliberationDecision(String mode, String reason, String suggestedFirstStep) {
        this.mode = mode;
        this.reason = reason;
        this.suggestedFirstStep = suggestedFirstStep;
    }

    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getSuggestedFirstStep() { return suggestedFirstStep; }
    public void setSuggestedFirstStep(String suggestedFirstStep) { this.suggestedFirstStep = suggestedFirstStep; }

    @Override
    public String toString() {
        return "DeliberationDecision{mode='" + mode + "', reason='" + reason + "', suggestedFirstStep='" + suggestedFirstStep + "'}";
    }
}

