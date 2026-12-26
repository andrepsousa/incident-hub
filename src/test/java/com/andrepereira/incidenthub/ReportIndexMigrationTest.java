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
class ReportIndexMigrationTest {
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;

    @Test
    void upgradesVersionFiveWithoutChangingRowsOrEnforcingServiceUniqueness() {
        // Fresh schema only inside the disposable TEST_DB; no clean/drop.
        String schema = "report_index_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                .target("5").load().migrate();
        insert(schema, "INDEX-1", "QueueHandler");
        insert(schema, "INDEX-2", "queuehandler");
        var before = jdbc.queryForList("select * from " + schema + ".incidents order by code");

        var migrated = Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema)
                .target("6").load().migrate();
        assertEquals(1, migrated.migrationsExecuted);
        assertEquals(before, jdbc.queryForList("select * from " + schema + ".incidents order by code"));
        var index = jdbc.queryForMap("""
                select i.indisvalid, i.indisunique,
                       pg_get_indexdef(i.indexrelid, 1, true) as first_key,
                       pg_get_indexdef(i.indexrelid, 2, true) as second_key
                from pg_index i join pg_class c on c.oid=i.indexrelid
                join pg_namespace n on n.oid=c.relnamespace
                where n.nspname=? and c.relname='idx_incidents_service_created'
                """, schema);
        assertEquals(true, index.get("indisvalid"));
        assertEquals(false, index.get("indisunique"));
        String firstKey = (String) index.get("first_key");
        assertTrue(firstKey.startsWith("lower("), firstKey);
        assertTrue(firstKey.contains("affected_service"), firstKey);
        assertEquals("created_at", index.get("second_key"));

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
