package com.andrepereira.incidenthub.service;

import com.andrepereira.incidenthub.domain.*;
import com.andrepereira.incidenthub.dto.IncidentSummaryResponse;
import com.andrepereira.incidenthub.dto.IncidentBacklogAgeResponse;
import com.andrepereira.incidenthub.dto.IncidentBacklogItem;
import com.andrepereira.incidenthub.dto.IncidentBacklogOldestResponse;
import com.andrepereira.incidenthub.dto.IncidentResolutionResponse;
import com.andrepereira.incidenthub.exception.InvalidIncidentQueryException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.EnumMap;
import com.andrepereira.incidenthub.dto.IncidentServiceReportResponse;
import com.andrepereira.incidenthub.dto.IncidentServiceReportPage;
import org.springframework.transaction.annotation.Isolation;
import java.util.ArrayList;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

@Service
public class IncidentReportService {
    private static final String BACKLOG = "status in ('OPEN','INVESTIGATING','IDENTIFIED','MONITORING')";
    private final JdbcTemplate jdbc;
    public IncidentReportService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(readOnly = true)
    public IncidentSummaryResponse summary(String affectedService) {
        return summary(affectedService, null, null);
    }

    @Transactional(readOnly = true)
    public IncidentSummaryResponse summary(String affectedService, String createdFrom, String createdBefore) {
        return counts("1=1", filter(affectedService, createdFrom, createdBefore));
    }

    @Transactional(readOnly = true)
    public IncidentSummaryResponse backlog(String affectedService, String createdFrom, String createdBefore) {
        return counts(BACKLOG, filter(affectedService, createdFrom, createdBefore));
    }

    @Transactional(readOnly = true)
    public IncidentBacklogAgeResponse backlogAge(String asOf, String affectedService,
                                                 String createdFrom, String createdBefore) {
        var reference = reference(asOf);
        var filter = filter(affectedService, createdFrom, createdBefore);
        var args = new ArrayList<Object>();
        args.add(reference);
        args.add(reference);
        args.addAll(java.util.Arrays.asList(filter.args()));
        return jdbc.queryForObject("select count(*) as amount, avg(age_seconds) as average_seconds, "
                        + "min(age_seconds) as minimum_seconds, max(age_seconds) as maximum_seconds from ("
                        + "select extract(epoch from (?::timestamp-created_at)) as age_seconds from incidents "
                        + "where " + BACKLOG + " and created_at <= ? " + filter.sql() + ") eligible",
                (rs, index) -> new IncidentBacklogAgeResponse(reference, rs.getLong("amount"),
                        rs.getBigDecimal("average_seconds"), rs.getBigDecimal("minimum_seconds"),
                        rs.getBigDecimal("maximum_seconds")), args.toArray());
    }

    @Transactional(readOnly = true)
    public IncidentBacklogOldestResponse oldestBacklog(String asOf, String affectedService,
                                                       String createdFrom, String createdBefore, int limit) {
        return oldestBacklog(asOf, affectedService, createdFrom, createdBefore, limit, null, 0);
    }

    @Transactional(readOnly = true)
    public IncidentBacklogOldestResponse oldestBacklog(String asOf, String affectedService,
                                                       String createdFrom, String createdBefore, int limit,
                                                       String severity, long minAgeSeconds) {
        return oldestBacklog(asOf, affectedService, createdFrom, createdBefore, limit, severity, minAgeSeconds, null, null);
    }

    @Transactional(readOnly = true)
    public IncidentBacklogOldestResponse oldestBacklog(String asOf, String affectedService,
                                                       String createdFrom, String createdBefore, int limit,
                                                       String severity, long minAgeSeconds,
                                                       String afterCreatedAt, String afterId) {
        var reference = reference(asOf);
        var position = backlogPosition(afterCreatedAt, afterId);
        if (minAgeSeconds < 0) {
            throw new InvalidIncidentQueryException("minAgeSeconds must be nonnegative");
        }
        IncidentSeverity severityFilter = null;
        if (severity != null) {
            try { severityFilter = IncidentSeverity.valueOf(severity); }
            catch (IllegalArgumentException invalid) {
                throw new InvalidIncidentQueryException("Invalid incident severity");
            }
        }
        if (limit < 1 || limit > 100) {
            throw new InvalidIncidentQueryException("Invalid backlog limit (1-100)");
        }
        var filter = filter(affectedService, createdFrom, createdBefore);
        var cutoff = ageCutoff(reference, minAgeSeconds);
        var args = new ArrayList<Object>();
        args.add(reference);
        args.add(cutoff != null ? cutoff : reference);
        args.addAll(java.util.Arrays.asList(filter.args()));
        String severitySql = "";
        if (severityFilter != null) {
            severitySql = " and severity=? ";
            args.add(severityFilter.name());
        }
        String ageSql = "";
        if (cutoff == null) {
            // Preserve numeric semantics when the cutoff cannot be represented safely.
            ageSql = " and extract(epoch from (?::timestamp-created_at)) >= ? ";
            args.add(reference);
            args.add(minAgeSeconds);
        }
        String positionSql = "";
        if (position != null) {
            positionSql = " and (created_at,id) > (?,?) ";
            args.add(position.createdAt());
            args.add(position.id());
        }
        args.add(limit + 1);
        var content = jdbc.query("select id,code,title,severity,status,affected_service,created_at, "
                        + "extract(epoch from (?::timestamp-created_at)) as age_seconds from incidents "
                        + "where " + BACKLOG + " and created_at <= ? " + filter.sql() + severitySql
                        + ageSql + positionSql + " order by created_at asc, id asc limit ?",
                (rs, index) -> new IncidentBacklogItem(rs.getObject("id", java.util.UUID.class),
                        rs.getString("code"), rs.getString("title"), IncidentSeverity.valueOf(rs.getString("severity")),
                        IncidentStatus.valueOf(rs.getString("status")), rs.getString("affected_service"),
                        rs.getObject("created_at", LocalDateTime.class), rs.getBigDecimal("age_seconds")), args.toArray());
        boolean hasMore = content.size() > limit;
        var items = java.util.List.copyOf(hasMore ? content.subList(0, limit) : content);
        var next = hasMore ? items.getLast() : null;
        return new IncidentBacklogOldestResponse(reference, limit, items, hasMore,
                next != null ? next.createdAt() : null, next != null ? next.id() : null);
    }

    private LocalDateTime ageCutoff(LocalDateTime reference, long seconds) {
        try {
            var cutoff = reference.minusSeconds(seconds);
            return cutoff.getYear() >= 1 ? cutoff : null;
        } catch (java.time.DateTimeException | ArithmeticException outsideRange) {
            return null;
        }
    }

    private record BacklogPosition(LocalDateTime createdAt, java.util.UUID id) {}

    private BacklogPosition backlogPosition(String createdAt, String id) {
        if ((createdAt == null) != (id == null)) {
            throw new InvalidIncidentQueryException("afterCreatedAt and afterId must be supplied together");
        }
        if (createdAt == null) return null;
        var timestamp = reference(createdAt, "afterCreatedAt");
        try {
            var uuid = java.util.UUID.fromString(id);
            if (!uuid.toString().equalsIgnoreCase(id)) throw new IllegalArgumentException();
            return new BacklogPosition(timestamp, uuid);
        } catch (IllegalArgumentException invalid) {
            throw new InvalidIncidentQueryException("afterId must be a canonical UUID");
        }
    }

    private LocalDateTime reference(String value) {
        return reference(value, "asOf");
    }

    private LocalDateTime reference(String value, String name) {
        var reference = parseDate(value);
        if (reference == null || reference.getYear() < 1 || reference.getYear() > 9999
                || reference.getNano() % 1000 != 0) {
            throw new InvalidIncidentQueryException(name + " is required with year 0001-9999 and microsecond precision");
        }
        return reference;
    }

    private IncidentSummaryResponse counts(String predicate, Filter filter) {
        var statuses = new EnumMap<IncidentStatus, Long>(IncidentStatus.class);
        var severities = new EnumMap<IncidentSeverity, Long>(IncidentSeverity.class);
        for (var value : IncidentStatus.values()) statuses.put(value, 0L);
        for (var value : IncidentSeverity.values()) severities.put(value, 0L);
        var rows = jdbc.query("select status, severity, count(*) as amount from incidents "
                        + "where " + predicate + " " + filter.sql() + " "
                        + "group by status, severity", (rs, index) -> new Object[]{
                        IncidentStatus.valueOf(rs.getString("status")), IncidentSeverity.valueOf(rs.getString("severity")), rs.getLong("amount")},
                filter.args());
        long total = 0;
        for (var row : rows) {
            long amount = (Long) row[2];
            statuses.merge((IncidentStatus) row[0], amount, Long::sum);
            severities.merge((IncidentSeverity) row[1], amount, Long::sum);
            total += amount;
        }
        return new IncidentSummaryResponse(total, statuses, severities);
    }

    @Transactional(readOnly = true)
    public IncidentResolutionResponse resolution(String affectedService) {
        return resolution(affectedService, null, null);
    }

    @Transactional(readOnly = true)
    public IncidentResolutionResponse resolution(String affectedService, String createdFrom, String createdBefore) {
        var filter = filter(affectedService, createdFrom, createdBefore);
        return jdbc.queryForObject("select count(*) as amount, avg(extract(epoch from (resolved_at-created_at))) as average_seconds, "
                        + "min(extract(epoch from (resolved_at-created_at))) as minimum_seconds, "
                        + "max(extract(epoch from (resolved_at-created_at))) as maximum_seconds from incidents "
                        + "where status in ('RESOLVED', 'CLOSED') and resolved_at >= created_at "
                        + filter.sql(),
                (rs, index) -> new IncidentResolutionResponse(rs.getLong("amount"), rs.getBigDecimal("average_seconds"),
                        rs.getBigDecimal("minimum_seconds"), rs.getBigDecimal("maximum_seconds")),
                filter.args());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public IncidentServiceReportPage services(String affectedService, String createdFrom, String createdBefore, int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > Integer.MAX_VALUE) {
            throw new InvalidIncidentQueryException("Invalid report page or size (maximum size 100)");
        }
        var filter = filter(affectedService, createdFrom, createdBefore);
        long total = jdbc.queryForObject("select count(distinct affected_service) from incidents where 1=1 " + filter.sql(), Long.class, filter.args());
        var args = new ArrayList<Object>(java.util.Arrays.asList(filter.args()));
        args.add(size);
        args.add((long) page * size);
        var content = jdbc.query("select affected_service, count(*) as total, "
                + "count(*) filter (where status in ('RESOLVED','CLOSED') and resolved_at >= created_at) as resolved_count, "
                + "avg(case when status in ('RESOLVED','CLOSED') and resolved_at >= created_at then extract(epoch from (resolved_at-created_at)) end) as average_seconds "
                + "from incidents where 1=1 " + filter.sql()
                + " group by affected_service order by total desc, affected_service collate \"C\" asc limit ? offset ?",
                (rs, index) -> new IncidentServiceReportResponse(rs.getString("affected_service"), rs.getLong("total"),
                        rs.getLong("resolved_count"), rs.getBigDecimal("average_seconds")), args.toArray());
        return new IncidentServiceReportPage(content, page, size, total, (total + size - 1) / size);
    }

    private record Filter(String sql, Object[] args) {}

    private Filter filter(String affectedService, String createdFrom, String createdBefore) {
        String service = normalize(affectedService);
        var from = parseDate(createdFrom);
        var before = parseDate(createdBefore);
        if (from != null && before != null && !from.isBefore(before)) {
            throw new InvalidIncidentQueryException("createdFrom must be earlier than createdBefore");
        }
        var sql = new StringBuilder();
        var args = new ArrayList<Object>();
        if (service != null) { sql.append(" and lower(affected_service)=lower(?)"); args.add(service); }
        if (from != null) { sql.append(" and created_at >= ?"); args.add(from); }
        if (before != null) { sql.append(" and created_at < ?"); args.add(before); }
        return new Filter(sql.toString(), args.toArray());
    }

    private LocalDateTime parseDate(String value) {
        if (value == null) return null;
        try {
            var date = LocalDateTime.parse(value, java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            if (date.getYear() < 1 || date.getYear() > 9999) {
                throw new InvalidIncidentQueryException("Dates must use years 0001-9999");
            }
            return date;
        }
        catch (DateTimeParseException invalid) {
            throw new InvalidIncidentQueryException("Dates must use ISO local date-time without offset");
        }
    }

    private String normalize(String service) {
        if (service == null) return null;
        service = service.strip();
        if (service.isEmpty() || service.length() > 100) {
            throw new InvalidIncidentQueryException("affectedService must contain between 1 and 100 characters");
        }
        return service;
    }
}
