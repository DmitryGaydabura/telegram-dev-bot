package com.devbot.telegram;

import com.devbot.config.BotConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Supports two modes:
 * - Webhook (production on Railway): Telegram POSTs updates to /webhook/{token}
 * - Long polling (local dev): polls getUpdates in a background thread
 */
@Slf4j
@RestController
@RequiredArgsConstructor
public class BotController {

    private final BotHandler handler;
    private final TelegramClient telegram;
    private final BotConfig config;
    private final ObjectMapper objectMapper;

    private final AtomicBoolean polling = new AtomicBoolean(false);

    @PostConstruct
    public void init() {
        if (config.getWebhookUrl() != null && !config.getWebhookUrl().isBlank()) {
            // Webhook mode
            String webhookUrl = config.getWebhookUrl() + "/webhook/" + config.getTelegramToken();
            telegram.setWebhook(webhookUrl);
            log.info("Webhook set to: {}", webhookUrl);
        } else {
            // Long polling mode
            telegram.deleteWebhook();
            log.info("Starting long polling...");
            startPolling();
        }
    }

    // ─── Webhook endpoint ─────────────────────────────────────────────────────

    @PostMapping("/webhook/{token}")
    public Map<String, String> webhook(@PathVariable String token,
                                        @RequestBody JsonNode update) {
        if (!config.getTelegramToken().equals(token)) {
            return Map.of("error", "forbidden");
        }
        try {
            handler.handleUpdate(update);
        } catch (Exception e) {
            log.error("Webhook handler error: {}", e.getMessage(), e);
        }
        return Map.of("ok", "true");
    }

    // ─── Health check ─────────────────────────────────────────────────────────

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok", "mode",
                config.getWebhookUrl() != null ? "webhook" : "polling");
    }

    // ─── Long polling ─────────────────────────────────────────────────────────

    @Async
    public void startPolling() {
        polling.set(true);
        long offset = 0;

        while (polling.get()) {
            try {
                List<Map<String, Object>> updates = telegram.getUpdates(offset);
                for (var update : updates) {
                    var updateNode = objectMapper.convertValue(update, JsonNode.class);
                    long updateId = updateNode.path("update_id").asLong();
                    offset = Math.max(offset, updateId + 1);
                    try {
                        handler.handleUpdate(updateNode);
                    } catch (Exception e) {
                        log.error("Error handling update {}: {}", updateId, e.getMessage(), e);
                    }
                }
            } catch (Exception e) {
                log.warn("Polling error: {}", e.getMessage());
                try { Thread.sleep(5000); } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }
}
