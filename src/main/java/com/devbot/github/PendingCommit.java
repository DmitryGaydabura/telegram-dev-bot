package com.devbot.github;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Represents a set of file changes Claude wants to commit,
 * pending user confirmation.
 */
@Data
@Builder
public class PendingCommit {

    public enum Target { BACKEND, FRONTEND, BOTH }

    /** Which repo(s) to push to */
    private Target target;

    /** Files to create/update in backend repo */
    private List<FileChange> backendChanges;

    /** Files to create/update in frontend repo */
    private List<FileChange> frontendChanges;

    /** Commit message */
    private String commitMessage;

    /** Human-readable summary shown to user */
    private String summary;

    @Data
    @Builder
    public static class FileChange {
        /** File path relative to repo root, e.g. "src/main/java/.../Foo.java" */
        private String path;

        /** Full new content of the file */
        private String content;

        /** Short description of what changed */
        private String description;

        /** true = new file, false = edit existing */
        private boolean isNew;
    }
}
