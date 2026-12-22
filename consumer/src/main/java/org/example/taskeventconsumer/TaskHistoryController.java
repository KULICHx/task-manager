package org.example.taskeventconsumer;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class TaskHistoryController {
    private final JdbcTemplate db;

    public TaskHistoryController(JdbcTemplate db) {
        this.db = db;
    }

    public record Snapshot(UUID eventId, String eventType, String title, boolean completed,
                           String type, long userId, long categoryId, LocalDateTime occurredAt) {}

    @GetMapping("/api/tasks/{id}/history")
    public List<Snapshot> history(@PathVariable("id") long id,
                                  @RequestParam(name = "limit", defaultValue = "50") int limit,
                                  @RequestParam(name = "offset", defaultValue = "0") int offset) {
        if (id < 1 || limit < 1 || limit > 100 || offset < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid task id or page");
        }
        return db.query("""
                SELECT event_id, event_type, title, completed, task_type, user_id, category_id, occurred_at
                FROM task_event_audit WHERE task_id = ?
                ORDER BY occurred_at DESC, received_at DESC, event_id DESC
                LIMIT ? OFFSET ?
                """, (rs, row) -> new Snapshot(
                rs.getObject("event_id", UUID.class), rs.getString("event_type"),
                rs.getString("title"), rs.getBoolean("completed"), rs.getString("task_type"),
                rs.getLong("user_id"), rs.getLong("category_id"),
                rs.getObject("occurred_at", LocalDateTime.class)), id, limit, offset);
    }
}
