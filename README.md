# 🤖 Telegram Dev Bot

Telegram-бот для разработки через Claude AI — пишешь задачи в Telegram, бот генерирует код и пушит в GitHub.

## Флоу использования

```
Ты (Telegram) → описываешь задачу
                → /push
                → бот показывает план (какие файлы изменятся)
                → ✅ Подтвердить → коммит в GitHub → автодеплой
```

## Быстрый старт

### 1. Создай бота в Telegram
Напиши [@BotFather](https://t.me/BotFather):
```
/newbot
```
Сохрани `TELEGRAM_TOKEN`.

### 2. Узнай свой chat_id
Напиши [@userinfobot](https://t.me/userinfobot) — он пришлёт твой ID.
Это будет `ALLOWED_CHAT_ID`.

### 3. GitHub Token
[Создай PAT](https://github.com/settings/tokens/new) с правами:
- `repo` (полный доступ к репозиториям)

### 4. Деплой на Railway

[![Deploy on Railway](https://railway.app/button.svg)](https://railway.app)

Создай новый проект из этого репо и задай переменные окружения:

| Переменная | Описание | Пример |
|---|---|---|
| `TELEGRAM_TOKEN` | Токен бота от BotFather | `123456:ABC...` |
| `ALLOWED_CHAT_ID` | Твой Telegram ID | `123456789` |
| `CLAUDE_API_KEY` | Anthropic API ключ | `sk-ant-...` |
| `GITHUB_TOKEN` | GitHub PAT | `ghp_...` |
| `BACKEND_REPO` | Репо бекенда | `myuser/my-backend` |
| `FRONTEND_REPO` | Репо фронтенда | `myuser/my-frontend` |
| `WEBHOOK_URL` | Railway публичный URL | `https://my-bot.railway.app` |
| `DEFAULT_BRANCH` | Ветка для коммитов | `main` |

После деплоя Railway автоматически выставит `PORT`.

### 5. Проверь

Напиши боту `/start` — должна появиться справка.

## Команды

| Команда | Что делает |
|---|---|
| `/push` | Составить план изменений и предложить запушить |
| `/clear` | Очистить историю разговора |
| `/status` | Показать текущее состояние сессии |
| `/help` | Справка |

## Локальная разработка

```bash
# Скопируй и заполни переменные
cp .env.example .env

# Запуск (long polling — без webhook)
mvn spring-boot:run
```

При локальном запуске `WEBHOOK_URL` оставь пустым — бот будет использовать long polling.

## Архитектура

```
TelegramClient      — HTTP-обёртка над Bot API
BotController       — webhook endpoint + long polling
BotHandler          — роутинг команд и сообщений
SessionManager      — история разговора + pending commit
ClaudeService       — стриминг ответов от Claude
GitHubService       — чтение репо + коммиты через GitHub API
TaskOrchestrator    — основная бизнес-логика
```
