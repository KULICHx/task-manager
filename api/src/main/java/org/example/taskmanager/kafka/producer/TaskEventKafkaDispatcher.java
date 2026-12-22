package org.example.taskmanager.kafka.producer;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.example.taskmanager.kafka.dto.TaskEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import java.util.concurrent.TimeUnit;

@EnableScheduling
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.kafka.events.enabled", havingValue = "true", matchIfMissing = true)
public class TaskEventKafkaDispatcher {

    private final KafkaTemplate<String, TaskEvent> kafkaTemplate;

    @Value("${app.kafka.events.topic:task-events}")
    private String topic;

    private final JdbcTemplate db;
    private final JsonMapper mapper;

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void enqueue(TaskEvent event) {
        db.update("INSERT INTO task_outbox(event_id, payload) VALUES (?, ?)",
                event.eventId(), mapper.writeValueAsString(event));
    }

    // One ordered queue for this small application. No network call in the task transaction.
    @Scheduled(cron = "${app.kafka.events.cron:*/2 * * * * *}")
    @Transactional
    public void dispatchPending() {
        var rows = db.queryForList(
                "SELECT payload FROM task_outbox ORDER BY seq LIMIT 20 FOR UPDATE", String.class);
        for (String row : rows) {
            TaskEvent event = mapper.readValue(row, TaskEvent.class);
            try {
                kafkaTemplate.send(topic, event.taskId().toString(), event).get(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception failure) {
                log.warn("Retry on next poll: eventId={}", event.eventId(), failure);
                return;
            }
            db.update("DELETE FROM task_outbox WHERE event_id = ?", event.eventId());
        }
    }
}
