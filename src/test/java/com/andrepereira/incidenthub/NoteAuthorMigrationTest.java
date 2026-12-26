package com.andrepereira.incidenthub;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import javax.sql.DataSource;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
class NoteAuthorMigrationTest {
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    @Test
    void upgradesVersionFourWithoutInventingLegacyAuthorshipOrChangingNoteData() {
        // A fresh schema inside the isolated TEST_DB only; no clean/drop or shared tables.
        String schema = "author_migration_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                .target("4").load().migrate();
        UUID incident = UUID.randomUUID();
        jdbc.update("insert into " + schema + ".incidents "
                        + "(id, code, title, description, severity, status, affected_service, created_at, updated_at) "
                        + "values (?, 'LEGACY-0001', 'Queue stopped', 'Failure', 'P2_HIGH', 'OPEN', 'QueueHandler', "
                        + "timestamp '2026-12-20 09:00:00', timestamp '2026-12-20 09:00:00')", incident);
        jdbc.update("insert into " + schema + ".incident_notes (incident_id, content, created_at) "
                + "values (?, 'Legacy observation', timestamp '2026-12-20 09:01:00.123456')", incident);
        var before = jdbc.queryForMap("select id, incident_id, content, created_at from " + schema + ".incident_notes");

        var migrated = Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                .target("5").load().migrate();
        assertEquals(1, migrated.migrationsExecuted);
        assertEquals(before, jdbc.queryForMap("select id, incident_id, content, created_at from " + schema + ".incident_notes"));
        assertNull(jdbc.queryForObject("select author from " + schema + ".incident_notes", String.class));
        jdbc.update("insert into " + schema + ".incident_notes (incident_id, content, created_at, author) "
                + "values (?, 'New observation', timestamp '2026-12-21 09:00:00', 'Andre')", incident);
        assertEquals("Andre", jdbc.queryForObject("select author from " + schema + ".incident_notes where content = 'New observation'", String.class));
    }
}
