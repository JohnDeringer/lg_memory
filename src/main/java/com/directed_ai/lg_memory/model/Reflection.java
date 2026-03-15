package com.directed_ai.lg_memory.model;

import java.util.List;

/**
 * Structured output from the reflect node.
 * The LLM distils learnings into a memory note.
 */
public class Reflection {

    private String noteTitle;
    private List<String> noteTags;
    private List<String> newRules;
    private String whatWorked;
    private String whatFailed;

    public Reflection() {}

    public String getNoteTitle() { return noteTitle; }
    public void setNoteTitle(String noteTitle) { this.noteTitle = noteTitle; }

    public List<String> getNoteTags() { return noteTags; }
    public void setNoteTags(List<String> noteTags) { this.noteTags = noteTags; }

    public List<String> getNewRules() { return newRules; }
    public void setNewRules(List<String> newRules) { this.newRules = newRules; }

    public String getWhatWorked() { return whatWorked; }
    public void setWhatWorked(String whatWorked) { this.whatWorked = whatWorked; }

    public String getWhatFailed() { return whatFailed; }
    public void setWhatFailed(String whatFailed) { this.whatFailed = whatFailed; }

    @Override
    public String toString() {
        return "Reflection{noteTitle='" + noteTitle + "', tags=" + noteTags + ", newRules=" + newRules + "}";
    }
}

