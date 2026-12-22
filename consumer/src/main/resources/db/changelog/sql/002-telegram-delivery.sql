--liquibase formatted sql
--changeset taskmanager:002-telegram-delivery
CREATE TABLE telegram_delivery (event_id UUID PRIMARY KEY);
