--liquibase formatted sql
--changeset task-manager:005-task-outbox
CREATE TABLE task_outbox (
    seq BIGSERIAL PRIMARY KEY,
    event_id UUID NOT NULL UNIQUE,
    payload TEXT NOT NULL
);
