package com.devbot.github;

import com.devbot.config.BotConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.kohsuke.github.*;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class GitHubService {

    private final BotConfig config;
    private GitHub github;

    @PostConstruct
    public void init() throws IOException {
        github = new GitHubBuilder()
                .withOAuthToken(config.getGithubToken())
                .build();
        log.info("GitHub connected as: {}", github.getMyself().getLogin());
    }

    // ─── Repo structure ───────────────────────────────────────────────────────

    /**
     * Returns a compact file tree of the repo (paths only, no content).
     * Limited to 200 files to avoid huge prompts.
     */
    public List<String> getFileTree(String repoName) {
        try {
            var repo = github.getRepository(repoName);
            var tree = repo.getTreeRecursive(config.getDefaultBranch(), 1);
            return tree.getTree().stream()
                    .filter(entry -> "blob".equals(entry.getType()))
                    .map(GHTreeEntry::getPath)
                    .filter(path -> !path.contains("node_modules") && !path.contains(".git"))
                    .limit(200)
                    .toList();
        } catch (IOException e) {
            log.error("getFileTree failed for {}: {}", repoName, e.getMessage());
            return List.of();
        }
    }

    /**
     * Read file content from repo. Returns null if file doesn't exist.
     */
    public String readFile(String repoName, String path) {
        try {
            var repo = github.getRepository(repoName);
            var content = repo.getFileContent(path, config.getDefaultBranch());
            return content.getContent();  // Already decoded by library
        } catch (IOException e) {
            log.debug("readFile not found: {}/{}", repoName, path);
            return null;
        }
    }

    /**
     * Read multiple files at once. Returns map of path → content.
     */
    public Map<String, String> readFiles(String repoName, List<String> paths) {
        var result = new LinkedHashMap<String, String>();
        for (String path : paths) {
            var content = readFile(repoName, path);
            if (content != null) result.put(path, content);
        }
        return result;
    }

    // ─── Committing ───────────────────────────────────────────────────────────

    /**
     * Commits a list of file changes to the repo in a single commit.
     * Creates files that don't exist, updates those that do.
     */
    public CommitResult commitChanges(String repoName, List<PendingCommit.FileChange> changes,
                                      String commitMessage) {
        try {
            var repo = github.getRepository(repoName);
            var branch = config.getDefaultBranch();

            // Get the current HEAD commit SHA
            var ref = repo.getRef("heads/" + branch);
            var headSha = ref.getObject().getSha();
            var headCommit = repo.getCommit(headSha);
            var baseTreeSha = headCommit.getTree().getSha();

            // Build new tree entries
            var treeBuilder = repo.createTree().baseTree(baseTreeSha);
            for (var change : changes) {
                treeBuilder.add(change.getPath(), change.getContent(), false);
            }
            var newTree = treeBuilder.create();

            // Create commit
            var newCommit = repo.createCommit()
                    .message(commitMessage)
                    .tree(newTree.getSha())
                    .parent(headSha)
                    .create();

            // Update branch ref
            ref.updateTo(newCommit.getSHA1());

            var commitUrl = newCommit.getHtmlUrl().toString();
            log.info("Committed to {}/{}: {}", repoName, branch, commitUrl);
            return new CommitResult(true, commitUrl, newCommit.getSHA1().substring(0, 7));

        } catch (IOException e) {
            log.error("commitChanges failed for {}: {}", repoName, e.getMessage());
            return new CommitResult(false, null, null);
        }
    }

    public record CommitResult(boolean success, String url, String shortSha) {}
}
