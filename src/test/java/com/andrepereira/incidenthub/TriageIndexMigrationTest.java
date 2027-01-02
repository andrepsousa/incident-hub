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
class TriageIndexMigrationTest {
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    @Test
    void upgradesVersionSixPreservingRowsAndBacklogIndexDefinition() {
        // Fresh schema only inside the disposable TEST_DB; no clean/drop.
        String schema = "triage_index_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                .target("6").load().migrate();
        insert(schema, "INDEX-1", "QueueHandler");
        insert(schema, "INDEX-2", "queuehandler");
        var before = jdbc.queryForList("select * from " + schema + ".incidents order by code");

        var migrated = Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                .target("7").load().migrate();
        assertEquals(1, migrated.migrationsExecuted);
        assertEquals(before, jdbc.queryForList("select * from " + schema + ".incidents order by code"));
        var index = jdbc.queryForMap("""
                select i.indisvalid, i.indisunique,
                       pg_get_indexdef(i.indexrelid, 1, true) as first_key,
                       pg_get_indexdef(i.indexrelid, 2, true) as second_key,
                       pg_get_expr(i.indpred,i.indrelid) as predicate
                from pg_index i join pg_class c on c.oid=i.indexrelid
                join pg_namespace n on n.oid=c.relnamespace
                where n.nspname=? and c.relname='idx_incidents_backlog_created_id'
                """, schema);
        assertEquals(true, index.get("indisvalid"));
        assertEquals(false, index.get("indisunique"));
        assertEquals("created_at", index.get("first_key"));
        assertEquals("id", index.get("second_key"));
        String predicate = (String) index.get("predicate");
        for (String status : java.util.List.of("OPEN","INVESTIGATING","IDENTIFIED","MONITORING")) {
            assertTrue(predicate.contains("'"+status+"'"),predicate);
        }
        assertFalse(predicate.contains("RESOLVED"),predicate);
        assertFalse(predicate.contains("CLOSED"),predicate);

        insert(schema, "INDEX-3", "QUEUEHANDLER");
        assertEquals(3L, jdbc.queryForObject("select count(*) from " + schema
                + ".incidents where lower(affected_service)=lower(?) and created_at >= ?::timestamp "
                + "and created_at < ?::timestamp", Long.class,
                "QueueHandler", "2026-12-26 09:00:00", "2026-12-26 10:00:00"));
    }

    private void insert(String schema, String code, String service) {
        jdbc.update("insert into " + schema + ".incidents "
                        + "(id, code, title, description, severity, status, affected_service, created_at, updated_at) "
                        + "values (?, ?, 'Queue stopped', 'Failure', 'P2_HIGH', 'OPEN', ?, "
                        + "timestamp '2026-12-26 09:00:00', timestamp '2026-12-26 09:00:00')",
                UUID.randomUUID(), code, service);
    }
}
