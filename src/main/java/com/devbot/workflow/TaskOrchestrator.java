package com.devbot.workflow;

import com.devbot.claude.ClaudeService;
import com.devbot.claude.Prompts;
import com.devbot.config.BotConfig;
import com.devbot.github.GitHubService;
import com.devbot.github.PendingCommit;
import com.devbot.telegram.SessionManager;
import com.devbot.telegram.SessionManager.Session;
import com.devbot.telegram.SessionManager.State;
import com.devbot.telegram.TelegramClient;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

@Slf4j
@Service
@RequiredArgsConstructor
public class TaskOrchestrator {

    private final TelegramClient telegram;
    private final ClaudeService claude;
    private final GitHubService github;
    private final SessionManager sessions;
    private final BotConfig config;

    // ─── Chat ─────────────────────────────────────────────────────────────────

    /**
     * Main chat handler: sends user message to Claude and streams back the response.
     */
    @Async
    public void handleChat(long chatId, String userText) {
        var session = sessions.getOrCreate(chatId);
        if (session.getState() == State.THINKING) {
            telegram.sendMessage(chatId, "⏳ Подожди, я ещё думаю...");
            return;
        }

        session.setState(State.THINKING);
        session.addUserMessage(userText);
        session.trimHistory(20);

        telegram.sendTyping(chatId);

        // Send placeholder message for streaming
        long placeholderMsgId = telegram.sendMessage(chatId, "⌛ Думаю...");
        AtomicLong lastEditTime = new AtomicLong(0);
        AtomicReference<String> lastSent = new AtomicReference<>("");

        String fullResponse = claude.streamResponse(
                session.getHistory(),
                Prompts.CHAT_SYSTEM,
                chunk -> {
                    // Throttle edits to ~1/sec to avoid Telegram rate limits
                    long now = System.currentTimeMillis();
                    if (now - lastEditTime.get() > 1000 && !chunk.equals(lastSent.get())) {
                        telegram.editMessage(chatId, placeholderMsgId, chunk + " ✍️");
                        lastEditTime.set(now);
                        lastSent.set(chunk);
                    }
                }
        );

        // Final edit with clean response (no cursor)
        telegram.editMessage(chatId, placeholderMsgId, fullResponse);
        session.addAssistantMessage(fullResponse);
        session.setState(State.IDLE);
    }

    // ─── Push workflow ────────────────────────────────────────────────────────

    /**
     * Triggered by /push command.
     * Reads repo structure, asks Claude for a commit plan, shows diff to user.
     */
    @Async
    public void handlePushRequest(long chatId) {
        var session = sessions.getOrCreate(chatId);
        if (session.getHistory().isEmpty()) {
            telegram.sendMessage(chatId, "💬 Сначала опиши что нужно сделать!");
            return;
        }

        telegram.sendMessage(chatId, "🔍 Анализирую репозитории и строю план изменений...");
        telegram.sendTyping(chatId);

        // Load repo trees
        String backendTree = String.join("\n", github.getFileTree(config.getBackendRepo()));
        String frontendTree = String.join("\n", github.getFileTree(config.getFrontendRepo()));

        // Read potentially relevant files (simple heuristic — last 3 user messages)
        var recentContext = getRecentUserMessages(session, 3);
        var backendFilesToRead = guessRelevantFiles(backendTree, recentContext);
        var frontendFilesToRead = guessRelevantFiles(frontendTree, recentContext);

        var backendContents = github.readFiles(config.getBackendRepo(), backendFilesToRead);
        var frontendContents = github.readFiles(config.getFrontendRepo(), frontendFilesToRead);

        String backendFilesStr = formatFileContents(backendContents);
        String frontendFilesStr = formatFileContents(frontendContents);

        // Build augmented history with commit planning prompt
        var planningHistory = new ArrayList<>(session.getHistory());
        planningHistory.add(Map.of("role", "user",
                "content", "Составь план изменений для последней задачи. Верни только JSON."));

        String systemPrompt = Prompts.buildCommitPlanPrompt(
                backendTree, frontendTree, backendFilesStr, frontendFilesStr);

        JsonNode plan = claude.analyzeTask(systemPrompt, planningHistory);
        if (plan == null) {
            telegram.sendMessage(chatId, "❌ Не удалось составить план изменений. Попробуй ещё раз.");
            return;
        }

        // Parse the plan
        PendingCommit commit = parsePlan(plan);
        if (commit == null) {
            telegram.sendMessage(chatId, "❌ Claude вернул некорректный план. Уточни задачу.");
            return;
        }

        session.setPendingCommit(commit);
        session.setState(State.AWAITING_CONFIRM);

        // Show diff preview to user
        String preview = buildPreviewMessage(commit);
        telegram.sendMessage(chatId, preview, telegram.confirmKeyboard(), null);
    }

    /**
     * Called when user confirms push via inline button.
     */
    @Async
    public void handleConfirmPush(long chatId) {
        var session = sessions.getOrCreate(chatId);
        var commit = session.getPendingCommit();

        if (commit == null) {
            telegram.sendMessage(chatId, "❌ Нет ожидающих изменений.");
            return;
        }

        session.setState(State.THINKING);
        telegram.sendMessage(chatId, "🚀 Пушу изменения...");

        var results = new StringBuilder();
        boolean anySuccess = false;

        // Push backend
        if ((commit.getTarget() == PendingCommit.Target.BACKEND ||
             commit.getTarget() == PendingCommit.Target.BOTH) &&
            !commit.getBackendChanges().isEmpty()) {

            var result = github.commitChanges(config.getBackendRepo(),
                    commit.getBackendChanges(), commit.getCommitMessage());
            if (result.success()) {
                results.append("✅ *Backend* запушен: [").append(result.shortSha())
                       .append("](").append(result.url()).append(")\n");
                anySuccess = true;
            } else {
                results.append("❌ Backend: ошибка при пуше\n");
            }
        }

        // Push frontend
        if ((commit.getTarget() == PendingCommit.Target.FRONTEND ||
             commit.getTarget() == PendingCommit.Target.BOTH) &&
            !commit.getFrontendChanges().isEmpty()) {

            var result = github.commitChanges(config.getFrontendRepo(),
                    commit.getFrontendChanges(), commit.getCommitMessage());
            if (result.success()) {
                results.append("✅ *Frontend* запушен: [").append(result.shortSha())
                       .append("](").append(result.url()).append(")\n");
                anySuccess = true;
            } else {
                results.append("❌ Frontend: ошибка при пуше\n");
            }
        }

        results.append("\n");
        if (anySuccess) {
            results.append("⚙️ GitHub Actions / Railway деплоят изменения автоматически.");
        }

        session.setPendingCommit(null);
        session.setState(State.IDLE);
        telegram.sendMessage(chatId, results.toString());
    }

    /**
     * Called when user cancels push via inline button.
     */
    public void handleCancelPush(long chatId) {
        var session = sessions.getOrCreate(chatId);
        session.setPendingCommit(null);
        session.setState(State.IDLE);
        telegram.sendMessage(chatId, "🚫 Пуш отменён. Продолжаем разработку.");
    }

    // ─── Helpers ──────────────────────────────────────────────────────────────

    private PendingCommit parsePlan(JsonNode node) {
        try {
            var targetStr = node.path("target").asText("BOTH");
            var target = PendingCommit.Target.valueOf(targetStr);

            var backendChanges = parseFileChanges(node.path("backend_changes"));
            var frontendChanges = parseFileChanges(node.path("frontend_changes"));

            return PendingCommit.builder()
                    .target(target)
                    .commitMessage(node.path("commit_message").asText("chore: update"))
                    .summary(node.path("summary").asText(""))
                    .backendChanges(backendChanges)
                    .frontendChanges(frontendChanges)
                    .build();
        } catch (Exception e) {
            log.error("parsePlan failed: {}", e.getMessage());
            return null;
        }
    }

    private List<PendingCommit.FileChange> parseFileChanges(JsonNode arr) {
        var list = new ArrayList<PendingCommit.FileChange>();
        if (arr == null || !arr.isArray()) return list;
        for (var item : arr) {
            list.add(PendingCommit.FileChange.builder()
                    .path(item.path("path").asText())
                    .content(item.path("content").asText())
                    .description(item.path("description").asText())
                    .isNew(item.path("is_new").asBoolean(false))
                    .build());
        }
        return list;
    }

    private String buildPreviewMessage(PendingCommit commit) {
        var sb = new StringBuilder();
        sb.append("📋 *План изменений*\n\n");
        sb.append("📝 ").append(commit.getSummary()).append("\n\n");
        sb.append("🔖 Коммит: `").append(commit.getCommitMessage()).append("`\n\n");

        if (!commit.getBackendChanges().isEmpty()) {
            sb.append("🖥 *Backend* (`").append(config.getBackendRepo()).append("`):\n");
            for (var f : commit.getBackendChanges()) {
                sb.append(f.isNew() ? "  ➕ " : "  ✏️ ")
                  .append("`").append(f.getPath()).append("`")
                  .append(" — ").append(f.getDescription()).append("\n");
            }
            sb.append("\n");
        }

        if (!commit.getFrontendChanges().isEmpty()) {
            sb.append("🌐 *Frontend* (`").append(config.getFrontendRepo()).append("`):\n");
            for (var f : commit.getFrontendChanges()) {
                sb.append(f.isNew() ? "  ➕ " : "  ✏️ ")
                  .append("`").append(f.getPath()).append("`")
                  .append(" — ").append(f.getDescription()).append("\n");
            }
            sb.append("\n");
        }

        sb.append("Подтвердить?");
        return sb.toString();
    }

    private List<String> getRecentUserMessages(Session session, int n) {
        var result = new ArrayList<String>();
        var history = session.getHistory();
        for (int i = history.size() - 1; i >= 0 && result.size() < n; i--) {
            if ("user".equals(history.get(i).get("role"))) {
                result.add(history.get(i).get("content"));
            }
        }
        return result;
    }

    /** Very simple heuristic: find files whose name appears in the user messages */
    private List<String> guessRelevantFiles(String fileTree, List<String> userMessages) {
        var combined = String.join(" ", userMessages).toLowerCase();
        var result = new ArrayList<String>();
        for (String path : fileTree.split("\n")) {
            var filename = path.contains("/") ? path.substring(path.lastIndexOf('/') + 1) : path;
            var baseName = filename.contains(".") ?
                    filename.substring(0, filename.lastIndexOf('.')).toLowerCase() : filename;
            if (!baseName.isEmpty() && combined.contains(baseName)) {
                result.add(path);
            }
        }
        // Limit to 10 files
        return result.subList(0, Math.min(result.size(), 10));
    }

    private String formatFileContents(Map<String, String> files) {
        if (files.isEmpty()) return "";
        var sb = new StringBuilder();
        for (var entry : files.entrySet()) {
            sb.append("### ").append(entry.getKey()).append("\n```\n")
              .append(entry.getValue()).append("\n```\n\n");
        }
        return sb.toString();
    }
}
