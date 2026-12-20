# Hugin arXiv MCP server

FastMCP-сервер для проекта Hugin: поиск и ранжирование свежих препринтов arXiv и скачивание PDF.

## Инструменты

Hugin подключает сервер как удалённый MCP-сервер и добавляет пространство имён `arxiv`:

- `arxiv.fetch_and_rank` — фильтры `categories`, `topics`, `authors`, `exclude_themes`, `exclude_ids`, `limit`, `lookback_days`; исключает уже виденные id и нежелательные темы, ранжирует по совпадению тем (заголовок/абстракт), категориям, авторам и свежести, возвращает топ статей с абстрактами.
- `arxiv.download_pdf` — скачивает PDF в каталог `ARXIV_DOWNLOAD_DIR` (по умолчанию `~/Hugin/arxiv`), проверяет сигнатуру `%PDF`, пишет атомарно через `.part`.

## Запуск

```bash
cd mcp/arxiv
uv sync
uv run arxiv-mcp                              # stdio (для локального MCP-клиента)
uv run arxiv-mcp --transport streamable-http --host 0.0.0.0 --port 8000
uv run arxiv-mcp --transport sse --host 0.0.0.0 --port 8000
```

Переменные окружения:

- `ARXIV_DOWNLOAD_DIR` — папка для PDF (по умолчанию `~/Hugin/arxiv`).
- `ARXIV_API_URL` — URL arXiv API (по умолчанию `https://export.arxiv.org/api/query`).
- `ARXIV_PDF_BASE_URL` — база PDF (по умолчанию `https://arxiv.org/pdf`).
- `ARXIV_REQUEST_TIMEOUT` — таймаут HTTP в секундах (30).
- `ARXIV_MAX_FETCH` — максимум кандидатов, запрашиваемых у arXiv за один вызов (100).
- `ARXIV_MCP_TRANSPORT`, `ARXIV_MCP_HOST`, `ARXIV_MCP_PORT` — транспорт и адрес по умолчанию для `arxiv-mcp`.

## Тесты

```bash
uv run --directory mcp/arxiv pytest
# или
cd mcp/arxiv && uv run pytest
```

Тесты не ходят в сеть: arXiv API и PDF отдаются через `httpx.MockTransport`.

## Развёртывание и доступность

Сервер рассчитан на запуск на домашнем сервере/VPS и подключение по SSE/Streamable HTTP через Tailscale/WireGuard. arXiv API (`export.arxiv.org`) и `arxiv.org/pdf` — публичные HTTPS-эндпоинты без привязки к региону; при недоступности `export.arxiv.org` можно задать зеркало через `ARXIV_API_URL`. Для эксплуатации из Беларуси рекомендуется проверить доступность с целевой сети/через VPN и при необходимости держать сервер на домашнем узле.
