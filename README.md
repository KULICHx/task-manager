# Task Manager

[![Java build and tests](https://github.com/KULICHx/task-manager/actions/workflows/ci.yml/badge.svg)](https://github.com/KULICHx/task-manager/actions/workflows/ci.yml)
[![Full-stack smoke test](https://github.com/KULICHx/task-manager/actions/workflows/smoke.yml/badge.svg)](https://github.com/KULICHx/task-manager/actions/workflows/smoke.yml)

**Task Manager** — учебный backend-проект на Java 21 / Spring Boot 4 для управления пользователями, категориями и задачами. Включает REST API, кэширование Redis и асинхронную обработку событий через Apache Kafka.

Это два независимых Spring Boot-приложения: API обрабатывает запросы и публикует события, а consumer сохраняет историю изменений задач в отдельной PostgreSQL.

## Возможности

- CRUD для пользователей, категорий и задач; валидация DTO и единый формат типовых ошибок API.
- Поиск задач по названию, фильтрация по статусу, категории, типу и дате создания; постраничная выдача.
- Обработка типов задач с помощью Strategy: в частности, отдельные правила для `WORK`, `STUDY` и `URGENT`.
- Redis-кэш для получения задачи по ID с TTL 10 минут, инвалидацией при изменениях и синхронизацией операций кэша с транзакциями БД.
- Kafka-события `TASK_CREATED`, `TASK_UPDATED` и `TASK_DELETED`; отдельный consumer записывает их в PostgreSQL-аудит. Повторные события с одинаковым `eventId` не дублируют записи.
- Swagger UI, миграции Liquibase, Docker Compose, автотесты и GitHub Actions.

## Технологии

| Компонент | Технологии |
| --- | --- |
| Backend | Java 21, Spring Boot 4.0.3, Spring MVC, Bean Validation |
| Данные | PostgreSQL 16, Spring Data JPA / Hibernate, Spring JDBC, Liquibase |
| Кэш | Redis 7, Spring Cache |
| События | Apache Kafka, Spring for Apache Kafka |
| Документация API | OpenAPI 3 / Swagger UI |
| Тесты | JUnit 5, Mockito, Spring Boot Test, Testcontainers |
| Инфраструктура | Docker Compose, GitHub Actions |
| Мониторинг | Spring Boot Actuator, Micrometer; конфигурации Prometheus / Logstash находятся в `observability/` и не входят в базовый запуск |

## Архитектура

```mermaid
flowchart LR
    Client[HTTP / Swagger UI] --> API[Task Manager API]
    API --> DB[(PostgreSQL: tasks)]
    API <--> Cache[(Redis)]
    API -->|Одна транзакция с задачей| Outbox[(task_outbox)]
    Outbox -->|Публикация после commit| Kafka[Kafka: task-events]
    Kafka --> Consumer[Task Event Consumer]
    Consumer --> Audit[(PostgreSQL: event audit)]
```

| Каталог | Назначение |
| --- | --- |
| `api/` | Контроллеры, сервисы, DTO, сущности, JPA, Redis, Kafka producer |
| `consumer/` | Kafka listener и запись истории изменений |
| `compose.yaml` | Две PostgreSQL, Kafka и Redis для локального запуска |
| `scripts/smoke-test.sh` | Проверка API → Kafka → Consumer и согласованности Redis |
| `docs/` | Инструкция локального запуска и технический аудит |
| `observability/` | Дополнительные конфигурации наблюдаемости |

Изменение задачи и запись события в Transactional Outbox фиксируются в одной транзакции. Диспетчер повторяет публикацию при сбое Kafka; consumer устраняет дубли по eventId. События создания и смены исполнителя содержат признак assignmentChanged.

## Быстрый запуск на Windows

Понадобятся **JDK 21**, **Docker Desktop** (с Docker Compose v2) и Git. Maven устанавливать отдельно не нужно — используется Maven Wrapper.

```powershell
git clone https://github.com/KULICHx/task-manager.git
cd task-manager
Copy-Item .env.example .env
docker compose up -d
docker compose ps
```

Запустите API в первом PowerShell:

```powershell
cd api
.\mvnw.cmd spring-boot:run
```

Второй PowerShell откройте из корня репозитория и запустите consumer:

```powershell
cd consumer
.\mvnw.cmd spring-boot:run
```

После запуска доступен [Swagger UI](http://localhost:8081/swagger-ui.html), [OpenAPI JSON](http://localhost:8081/v3/api-docs) и [Actuator health](http://localhost:8081/actuator/health). Значения в `.env.example` предназначены только для локальной разработки.

[Подробная инструкция по запуску и проверке Kafka](docs/LOCAL_RUN.md)

## Примеры API

| Метод | Endpoint | Назначение |
| --- | --- | --- |
| `GET` / `POST` | `/api/users` | Список / создание пользователей |
| `GET` / `POST` | `/api/categories` | Список / создание категорий |
| `GET` / `POST` | `/api/tasks` | Список / создание задач |
| `GET` / `PUT` / `DELETE` | `/api/tasks/{id}` | Получение, обновление, удаление задачи |
| `GET` | `/api/tasks/paged?page=0&size=10` | Пагинация |
| `GET` | `/api/tasks/search?title=test` | Поиск по названию |
| `GET` | `/api/tasks/filter/status?completed=false` | Фильтрация по статусу |
| `GET` | `/api/tasks/by-type?type=WORK` | Фильтрация по типу |

Сначала нужно создать пользователя и категорию. Затем отправить `POST /api/tasks` с фактическими ID:

```json
{
  "title": "Подготовить API",
  "description": "Проверить создание задачи и Kafka-событие",
  "completed": false,
  "userId": 1,
  "categoryId": 1,
  "type": "WORK"
}
```

После создания, изменения или удаления задачи consumer записывает соответствующее событие в таблицу `task_event_audit`. Проверить её можно командой:

```powershell
docker compose exec audit-postgres psql -U task_events -d task_events_db -c "SELECT event_type, task_id, title, received_at FROM task_event_audit ORDER BY received_at;"
```

## Тестирование

```powershell
cd api
.\mvnw.cmd clean test
```

```powershell
cd consumer
.\mvnw.cmd clean test
```

Для интеграционных тестов API и Consumer нужен работающий Docker Engine: оба сервиса используют PostgreSQL Testcontainers.

Для проверки запустите тесты обоих модулей и `bash scripts/smoke-test.sh` на чистой локальной инфраструктуре. Тест проверяет историю удалённой задачи. TaskEventTransactionIntegrationTest моделирует отказ Kafka и повторную публикацию.

## Ограничения и развитие

- API пока не реализует аутентификацию: инфраструктура предназначена для **локального запуска**, а не публичного развёртывания.
- Крупные списки частично возвращаются без пагинации; конфигурации наблюдаемости требуют отдельной проверки.
- Для дальнейшего развития: расширение тестов на сбои Kafka, контракт событий, оптимизация запросов и регулярный статический анализ.

[Технический аудит и дальнейшие задачи](docs/AUDIT.md) · [Соглашения о коде и коммитах](CONTRIBUTING.md)

## История задачи после удаления

Запустите оба приложения. В API на порту 8081 создайте задачу, измените её заголовок,
отметьте выполненной и удалите. Подставьте полученный ID вместо 1:

```bash
curl -fsS 'http://127.0.0.1:8082/api/tasks/1/history?limit=10&offset=0'
```

Основной API уже вернёт 404, а consumer покажет сохранённые снимки от нового к старому.
Сравните title и completed у TASK_UPDATED и TASK_CREATED. История не содержит описание задачи.
Чтение работает независимо от основной БД. Kafka позволяет отложить запись истории, пока
consumer недоступен. После его запуска дождитесь обработки накопленных событий.

Пустой массив означает, что на этой странице пока нет записей. По умолчанию limit=50
(1–100), offset=0. Некорректные значения дают 400. При новых событиях страницы могут смещаться.
Порт задаётся AUDIT_HTTP_PORT. HTTP доступен только на loopback, авторизации нет.
Если процесс упадёт между подтверждением Kafka и удалением записи из outbox, одинаковый eventId позволит consumer отфильтровать дубль.
История предназначена для демонстрации и не гарантирует полный аудит.

## Проверка сбоя Kafka

На локальном стенде остановите брокер командой `docker compose stop kafka`. Создайте задачу.
В основной базе запрос `SELECT seq, event_id FROM task_outbox ORDER BY seq;` покажет событие.
Запустите `docker compose start kafka`. После восстановления соединения проверьте, что запись исчезла,
а в истории задачи появился снимок с тем же eventId.

Запись outbox и изменение задачи фиксируются вместе. Каждые две секунды диспетчер выбирает
до 20 строк, блокируя их на время отправки. При ошибке он оставляет неотправленные строки
до следующей попытки. Порядок задаётся seq, а не временем завершения параллельных транзакций.
Ограничение учебной реализации — одна проблемная запись может задержать всю очередь.
При отключённой публикации (KAFKA_EVENTS_ENABLED=false) новые события не сохраняются.

## Telegram-уведомления

Отдельная Kafka consumer group получает события назначения независимо от истории. По умолчанию интеграция отключена. Для локального запуска consumer задайте `TELEGRAM_ENABLED=true`, `TELEGRAM_BOT_TOKEN` и `APP_TELEGRAM_CHATS_1` (chat ID пользователя с ID 1). Пользователь должен предварительно начать диалог с ботом. Токен не храните в Git. Повторные события фильтруются таблицей telegram_delivery; при сбое HTTP транзакция откатывается. При падении между успешной отправкой и commit возможен повтор уведомления: Telegram API не предоставляет ключ идемпотентности. Старые события без assignmentChanged не отправляются.
