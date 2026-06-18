package com.devbot.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "bot")
public class BotConfig {

    /** Telegram Bot token from @BotFather */
    private String telegramToken;

    /** Your personal Telegram chat ID — only you can use this bot */
    private Long allowedChatId;

    /** Anthropic API key */
    private String claudeApiKey;

    /** Claude model to use */
    private String claudeModel = "claude-sonnet-4-6";

    /** GitHub personal access token */
    private String githubToken;

    /** Backend repo: "owner/repo" */
    private String backendRepo;

    /** Frontend repo: "owner/repo" */
    private String frontendRepo;

    /** Default branch for commits */
    private String defaultBranch = "main";

    /** Webhook URL (Railway public URL). Empty = use long polling */
    private String webhookUrl;
}
