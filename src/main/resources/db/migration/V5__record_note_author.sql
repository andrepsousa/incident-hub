-- Snapshot of the authenticated account at creation. Existing notes keep NULL:
-- their original author is unknown and must not be inferred from current accounts.
ALTER TABLE incident_notes ADD COLUMN author VARCHAR(100);
ALTER TABLE incident_notes ADD CONSTRAINT chk_note_author_not_blank
    CHECK (author IS NULL OR author ~ '[^[:space:]]');
