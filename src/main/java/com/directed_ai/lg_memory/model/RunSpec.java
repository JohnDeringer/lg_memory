package com.directed_ai.lg_memory.model;

import java.util.List;

public record RunSpec(
        String goal,
        List<String> constraints,
        String deliverableFormat,
        boolean mustUseMemory,
        int maxToolCalls
) {
    public static RunSpec of(String goal) {
        return new RunSpec(goal, List.of(), "markdown", false, 10);
    }

    public static RunSpec of(String goal, List<String> constraints, int maxToolCalls) {
        return new RunSpec(goal, constraints, "markdown", false, maxToolCalls);
    }
}

