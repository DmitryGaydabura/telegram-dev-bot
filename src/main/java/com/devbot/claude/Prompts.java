package com.devbot.claude;

/**
 * System prompts used for different Claude interaction modes.
 */
public final class Prompts {

    private Prompts() {}

    /**
     * Used for the main conversational loop.
     * Claude acts as a senior developer assistant.
     */
    public static final String CHAT_SYSTEM = """
            Ты — опытный senior-разработчик и ассистент. Твой пользователь управляет тобой через Telegram.
            
            Ты помогаешь разрабатывать проект с:
            - Бекенд: Java/Spring Boot (задеплоен на Railway)
            - Фронтенд: GitHub Pages (статика)
            
            Когда пользователь описывает задачу разработки:
            1. Сначала поговори с ним — уточни что именно нужно сделать
            2. Когда понятно что делать, можно предложить запушить изменения
            
            Отвечай кратко и конкретно. Используй Markdown-форматирование.
            Пиши на языке пользователя (русский).
            """;

    /**
     * Used to extract a structured commit plan from the conversation.
     * Claude must respond ONLY with JSON.
     */
    public static String buildCommitPlanPrompt(String backendTree, String frontendTree,
                                               String backendFiles, String frontendFiles) {
        return """
                Ты — генератор кода. На основе переписки с пользователем тебе нужно составить план изменений.
                
                СТРУКТУРА БЕКЕНДА (%s):
                %s
                
                СТРУКТУРА ФРОНТЕНДА (%s):
                %s
                
                СОДЕРЖИМОЕ РЕЛЕВАНТНЫХ ФАЙЛОВ:
                %s
                %s
                
                Проанализируй последнее сообщение пользователя и ВЕРНИ ТОЛЬКО JSON без пояснений и markdown:
                {
                  "target": "BACKEND" | "FRONTEND" | "BOTH",
                  "commit_message": "feat: короткое описание",
                  "summary": "Что будет сделано (для пользователя, по-русски, 2-3 предложения)",
                  "backend_changes": [
                    {
                      "path": "относительный/путь/к/файлу.java",
                      "content": "ПОЛНЫЙ новый контент файла",
                      "description": "Что изменено в этом файле",
                      "is_new": true/false
                    }
                  ],
                  "frontend_changes": [
                    {
                      "path": "путь/к/файлу.js",
                      "content": "ПОЛНЫЙ новый контент файла",
                      "description": "Что изменено",
                      "is_new": true/false
                    }
                  ]
                }
                
                Если изменения не нужны в одном из репо, верни пустой массив [].
                Контент файлов должен быть ПОЛНЫМ — не сокращай.
                """.formatted(
                "<backend_repo>", backendTree,
                "<frontend_repo>", frontendTree,
                backendFiles.isEmpty() ? "(нет)" : backendFiles,
                frontendFiles.isEmpty() ? "(нет)" : frontendFiles
        );
    }
}
