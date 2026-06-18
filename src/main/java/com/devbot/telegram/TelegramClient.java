package com.devbot.telegram;

import com.devbot.config.BotConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Thin wrapper around Telegram Bot API.
 * Uses plain HTTP (no third-party Telegram lib) to stay up to date with Bot API 10.x.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TelegramClient {

    private final BotConfig config;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate = new RestTemplate();

    private String apiUrl() {
        return "https://api.telegram.org/bot" + config.getTelegramToken();
    }

    // ─── Send & Edit ──────────────────────────────────────────────────────────

    /** Send a plain text message, returns message_id */
    public long sendMessage(long chatId, String text) {
        return sendMessage(chatId, text, null, null);
    }

    /** Send a message with optional reply keyboard or inline keyboard */
    public long sendMessage(long chatId, String text, Object replyMarkup, Integer replyToMessageId) {
        Map<String, Object> body = new HashMap<>();
        body.put("chat_id", chatId);
        body.put("text", text);
        body.put("parse_mode", "Markdown");
        body.put("disable_web_page_preview", true);
        if (replyMarkup != null) body.put("reply_markup", replyMarkup);
        if (replyToMessageId != null) body.put("reply_to_message_id", replyToMessageId);

        try {
            var result = restTemplate.postForObject(apiUrl() + "/sendMessage", body, Map.class);
            var ok = result != null && Boolean.TRUE.equals(result.get("ok"));
            if (ok) {
                var msg = (Map<?, ?>) result.get("result");
                return ((Number) msg.get("message_id")).longValue();
            }
        } catch (Exception e) {
            log.error("sendMessage failed: {}", e.getMessage());
        }
        return -1;
    }

    /** Edit an existing message — used for streaming effect */
    public void editMessage(long chatId, long messageId, String text) {
        Map<String, Object> body = new HashMap<>();
        body.put("chat_id", chatId);
        body.put("message_id", messageId);
        body.put("text", text);
        body.put("parse_mode", "Markdown");
        body.put("disable_web_page_preview", true);

        try {
            restTemplate.postForObject(apiUrl() + "/editMessageText", body, Map.class);
        } catch (Exception e) {
            // Telegram throws 400 if text unchanged — safe to ignore
            log.debug("editMessage: {}", e.getMessage());
        }
    }

    /** Show "Bot is typing…" indicator */
    public void sendTyping(long chatId) {
        try {
            restTemplate.postForObject(apiUrl() + "/sendChatAction",
                    Map.of("chat_id", chatId, "action", "typing"), Map.class);
        } catch (Exception ignored) {}
    }

    /** Delete a message */
    public void deleteMessage(long chatId, long messageId) {
        try {
            restTemplate.postForObject(apiUrl() + "/deleteMessage",
                    Map.of("chat_id", chatId, "message_id", messageId), Map.class);
        } catch (Exception ignored) {}
    }

    // ─── Keyboards ────────────────────────────────────────────────────────────

    /** Confirm/Cancel inline keyboard */
    public Map<String, Object> confirmKeyboard() {
        return Map.of("inline_keyboard", List.of(
                List.of(
                        Map.of("text", "✅ Подтвердить и запушить", "callback_data", "confirm_push"),
                        Map.of("text", "❌ Отменить", "callback_data", "cancel_push")
                )
        ));
    }

    /** Repo selection keyboard */
    public Map<String, Object> repoKeyboard() {
        return Map.of("inline_keyboard", List.of(
                List.of(
                        Map.of("text", "🖥 Backend", "callback_data", "repo_backend"),
                        Map.of("text", "🌐 Frontend", "callback_data", "repo_frontend"),
                        Map.of("text", "🔀 Оба", "callback_data", "repo_both")
                )
        ));
    }

    // ─── Webhook ─────────────────────────────────────────────────────────────

    public void setWebhook(String url) {
        try {
            var result = restTemplate.postForObject(
                    apiUrl() + "/setWebhook",
                    Map.of("url", url, "allowed_updates",
                            List.of("message", "callback_query")),
                    Map.class);
            log.info("setWebhook result: {}", result);
        } catch (Exception e) {
            log.error("setWebhook failed: {}", e.getMessage());
        }
    }

    public void deleteWebhook() {
        try {
            restTemplate.postForObject(apiUrl() + "/deleteWebhook",
                    Map.of("drop_pending_updates", true), Map.class);
        } catch (Exception ignored) {}
    }

    /** Long-polling: get updates since offset */
    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> getUpdates(long offset) {
        try {
            var result = restTemplate.postForObject(apiUrl() + "/getUpdates",
                    Map.of("offset", offset, "timeout", 30, "allowed_updates",
                            List.of("message", "callback_query")),
                    Map.class);
            if (result != null && Boolean.TRUE.equals(result.get("ok"))) {
                return (List<Map<String, Object>>) result.get("result");
            }
        } catch (Exception e) {
            log.warn("getUpdates: {}", e.getMessage());
        }
        return List.of();
    }
}
