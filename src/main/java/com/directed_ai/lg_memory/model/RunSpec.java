package com.directed_ai.lg_memory.model;

import java.io.Serializable;
import java.util.List;

public record RunSpec(
        String goal,
        List<String> constraints,
        String deliverableFormat,
        boolean mustUseMemory,
        int maxToolCalls
) implements Serializable {
    public static RunSpec of(String goal) {
        return new RunSpec(goal, List.of(), "markdown", false, 10);
    }

    public static RunSpec of(String goal, List<String> constraints, int maxToolCalls) {
        return new RunSpec(goal, constraints, "markdown", false, maxToolCalls);
    }
}

