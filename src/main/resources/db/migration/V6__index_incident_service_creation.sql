-- Supports case-insensitive service equality followed by a creation time range.
-- Nonunique: different incidents and differently cased service names remain valid.
CREATE INDEX idx_incidents_service_created
    ON incidents (lower(affected_service), created_at);
