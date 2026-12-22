package org.example.taskeventconsumer.notification;

import org.example.taskeventconsumer.kafka.dto.TaskEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import java.util.Map;

@Service
@ConditionalOnProperty(name = "app.telegram.enabled", havingValue = "true")
public class TelegramAssignmentListener {
    private final JdbcTemplate db;
    private final RestClient client;
    private final org.springframework.core.env.Environment environment;

    public TelegramAssignmentListener(JdbcTemplate db,
            @Value("${app.telegram.token}") String token,
            org.springframework.core.env.Environment environment) {
        this.db = db;
        this.environment = environment;
        var factory = new org.springframework.http.client.SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);
        this.client = RestClient.builder().requestFactory(factory)
                .baseUrl("https://api.telegram.org/bot" + token).build();
    }

    @KafkaListener(topics = "${app.kafka.events.topic:task-events}",
            groupId = "${app.telegram.group:task-telegram-notifications}")
    @Transactional
    public void consume(TaskEvent event) {
        if (!event.assignmentChanged() || event.userId() == null) return;
        String chat = environment.getProperty("app.telegram.chats." + event.userId());
        if (chat == null || chat.isBlank()) return;
        if (db.update("INSERT INTO telegram_delivery(event_id) VALUES (?) ON CONFLICT DO NOTHING",
                event.eventId()) == 0) return;
        try {
            client.post().uri("/sendMessage").body(Map.of(
                    "chat_id", chat, "text", "Вам назначена задача #" + event.taskId() + ": " + event.title()))
                    .retrieve().toBodilessEntity();
        } catch (RuntimeException failure) {
            // Do not expose the bot token from the HTTP exception URL.
            throw new IllegalStateException("Telegram delivery failed");
        }
    }
}
