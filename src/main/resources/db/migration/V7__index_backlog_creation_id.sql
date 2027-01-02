-- Supports stable oldest-first traversal of the current unresolved backlog.
-- Normal CREATE INDEX locks writes during construction; plan a maintenance window.
CREATE INDEX idx_incidents_backlog_created_id ON incidents (created_at, id)
    WHERE status IN ('OPEN', 'INVESTIGATING', 'IDENTIFIED', 'MONITORING');
