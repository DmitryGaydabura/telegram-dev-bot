package com.devbot.claude;

import com.devbot.config.BotConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@Slf4j
@Service
@RequiredArgsConstructor
public class ClaudeService {

    private final BotConfig config;
    private final ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(30))
            .build();

    /**
     * Stream a response from Claude.
     * @param history Full conversation history (alternating user/assistant)
     * @param systemPrompt System context
     * @param onChunk Called with incremental text as it streams in
     * @return Complete accumulated response text
     */
    public String streamResponse(List<Map<String, String>> history,
                                 String systemPrompt,
                                 Consumer<String> onChunk) {
        try {
            var requestBody = objectMapper.writeValueAsString(Map.of(
                    "model", config.getClaudeModel(),
                    "max_tokens", 8192,
                    "system", systemPrompt,
                    "messages", history,
                    "stream", true
            ));

            var request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.anthropic.com/v1/messages"))
                    .header("Content-Type", "application/json")
                    .header("x-api-key", config.getClaudeApiKey())
                    .header("anthropic-version", "2023-06-01")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .timeout(Duration.ofMinutes(5))
                    .build();

            var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());

            if (response.statusCode() != 200) {
                var body = new String(response.body().readAllBytes());
                log.error("Claude API error {}: {}", response.statusCode(), body);
                return "❌ Ошибка Claude API: " + response.statusCode();
            }

            var sb = new StringBuilder();
            try (var reader = new BufferedReader(new InputStreamReader(response.body()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data: ")) continue;
                    var data = line.substring(6).trim();
                    if ("[DONE]".equals(data)) break;

                    try {
                        var node = objectMapper.readTree(data);
                        if ("content_block_delta".equals(node.path("type").asText())) {
                            var text = node.path("delta").path("text").asText();
                            if (!text.isEmpty()) {
                                sb.append(text);
                                onChunk.accept(sb.toString());
                            }
                        }
                    } catch (Exception ignored) {}
                }
            }

            return sb.toString();

        } catch (Exception e) {
            log.error("Claude streaming error: {}", e.getMessage());
            return "❌ Ошибка связи с Claude: " + e.getMessage();
        }
    }

    /**
     * Ask Claude to analyze a task and produce a structured JSON with file changes.
     * No streaming — returns the full JSON response.
     */
    public JsonNode analyzeTask(String systemPrompt, List<Map<String, String>> history) {
        try {
            var requestBody = objectMapper.writeValueAsString(Map.of(
                    "model", config.getClaudeModel(),
                    "max_tokens", 8192,
                    "system", systemPrompt,
                    "messages", history
            ));

            var request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.anthropic.com/v1/messages"))
                    .header("Content-Type", "application/json")
                    .header("x-api-key", config.getClaudeApiKey())
                    .header("anthropic-version", "2023-06-01")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .timeout(Duration.ofMinutes(5))
                    .build();

            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            var root = objectMapper.readTree(response.body());
            var text = root.path("content").get(0).path("text").asText();

            // Strip markdown fences if present
            text = text.replaceAll("(?s)```json\\s*", "").replaceAll("```", "").trim();
            return objectMapper.readTree(text);

        } catch (Exception e) {
            log.error("Claude analyzeTask error: {}", e.getMessage());
            return null;
        }
    }
}
