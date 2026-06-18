package com.devbot.telegram;

import com.devbot.github.PendingCommit;
import lombok.Data;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Holds in-memory state per chat:
 * - conversation history sent to Claude
 * - a pending commit waiting for user confirmation
 */
@Component
public class SessionManager {

    private final Map<Long, Session> sessions = new ConcurrentHashMap<>();

    public Session getOrCreate(long chatId) {
        return sessions.computeIfAbsent(chatId, id -> new Session());
    }

    public void clear(long chatId) {
        sessions.put(chatId, new Session());
    }

    @Data
    public static class Session {
        /** Claude conversation turns: alternating user/assistant */
        private final List<Map<String, String>> history = new ArrayList<>();

        /** Uncommitted diff waiting for /yes or /no */
        private PendingCommit pendingCommit = null;

        /** What the user is currently doing (idle / thinking / awaiting_confirm) */
        private State state = State.IDLE;

        public void addUserMessage(String text) {
            history.add(Map.of("role", "user", "content", text));
        }

        public void addAssistantMessage(String text) {
            history.add(Map.of("role", "assistant", "content", text));
        }

        /** Keep history bounded to avoid huge context windows */
        public void trimHistory(int maxTurns) {
            while (history.size() > maxTurns * 2) {
                history.remove(0);
            }
        }
    }

    public enum State {
        IDLE,
        THINKING,
        AWAITING_CONFIRM
    }
}
