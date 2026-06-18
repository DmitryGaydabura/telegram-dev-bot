package com.devbot.telegram;

import com.devbot.config.BotConfig;
import com.devbot.workflow.TaskOrchestrator;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Processes a single Telegram Update.
 * Routes to the appropriate handler based on update type and content.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BotHandler {

    private final TelegramClient telegram;
    private final TaskOrchestrator orchestrator;
    private final SessionManager sessions;
    private final BotConfig config;

    public void handleUpdate(JsonNode update) {
        // ── Callback query (inline button press) ──────────────────────────────
        if (update.has("callback_query")) {
            var cq = update.get("callback_query");
            long chatId = cq.path("message").path("chat").path("id").asLong();
            String data = cq.path("data").asText();
            long cqId = cq.path("id").asLong();

            if (!isAllowed(chatId)) return;
            answerCallbackQuery(cqId); // acknowledge immediately

            switch (data) {
                case "confirm_push" -> orchestrator.handleConfirmPush(chatId);
                case "cancel_push"  -> orchestrator.handleCancelPush(chatId);
                default -> log.warn("Unknown callback: {}", data);
            }
            return;
        }

        // ── Regular message ───────────────────────────────────────────────────
        if (!update.has("message")) return;
        var message = update.get("message");

        long chatId = message.path("chat").path("id").asLong();
        if (!isAllowed(chatId)) {
            telegram.sendMessage(chatId, "⛔ Нет доступа.");
            return;
        }

        String text = message.path("text").asText("").trim();
        if (text.isEmpty()) return;

        // ── Commands ─────────────────────────────────────────────────────────
        if (text.startsWith("/")) {
            handleCommand(chatId, text);
            return;
        }

        // ── Regular chat message → Claude ─────────────────────────────────────
        orchestrator.handleChat(chatId, text);
    }

    private void handleCommand(long chatId, String text) {
        String cmd = text.split("\\s+")[0].toLowerCase();
        String args = text.contains(" ") ? text.substring(text.indexOf(' ') + 1).trim() : "";

        switch (cmd) {
            case "/start" -> sendHelp(chatId);
            case "/help"  -> sendHelp(chatId);

            case "/push" -> orchestrator.handlePushRequest(chatId);

            case "/clear" -> {
                sessions.clear(chatId);
                telegram.sendMessage(chatId, "🗑 История очищена. Начнём с чистого листа!");
            }

            case "/status" -> {
                var session = sessions.getOrCreate(chatId);
                int turns = session.getHistory().size() / 2;
                var state = session.getState();
                telegram.sendMessage(chatId,
                        "📊 *Статус*\nТёрнов в истории: " + turns + "\nСостояние: " + state);
            }

            default -> telegram.sendMessage(chatId,
                    "❓ Неизвестная команда. Напиши /help");
        }
    }

    private void sendHelp(long chatId) {
        String help = """
                👋 *Dev Bot* — твой AI-помощник по разработке
                
                Просто пиши мне задачи на естественном языке:
                _"добавь эндпоинт /users в бекенд"_
                _"поправь стили хедера на фронте"_
                _"создай новый компонент LoginForm"_
                
                📌 *Команды:*
                /push — составить план изменений и запушить
                /clear — очистить историю разговора
                /status — текущее состояние сессии
                /help — эта справка
                
                💡 *Флоу:*
                1. Описываешь задачу (можно в несколько сообщений)
                2. Отправляешь /push
                3. Я показываю какие файлы изменятся
                4. Ты подтверждаешь — я пушу и деплой идёт автоматически
                """;
        telegram.sendMessage(chatId, help);
    }

    private boolean isAllowed(long chatId) {
        return config.getAllowedChatId() != null &&
               config.getAllowedChatId().equals(chatId);
    }

    private void answerCallbackQuery(long cqId) {
        try {
            var body = java.util.Map.of("callback_query_id", String.valueOf(cqId));
            new org.springframework.web.client.RestTemplate()
                    .postForObject("https://api.telegram.org/bot" + config.getTelegramToken()
                            + "/answerCallbackQuery", body, java.util.Map.class);
        } catch (Exception ignored) {}
    }
}
