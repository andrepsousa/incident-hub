package com.andrepereira.incidenthub.service;

import com.andrepereira.incidenthub.domain.*;
import com.andrepereira.incidenthub.dto.IncidentSummaryResponse;
import com.andrepereira.incidenthub.dto.IncidentResolutionResponse;
import com.andrepereira.incidenthub.exception.InvalidIncidentQueryException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.EnumMap;
import java.util.ArrayList;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;

@Service
public class IncidentReportService {
    private final JdbcTemplate jdbc;
    public IncidentReportService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Transactional(readOnly = true)
    public IncidentSummaryResponse summary(String affectedService) {
        return summary(affectedService, null, null);
    }

    @Transactional(readOnly = true)
    public IncidentSummaryResponse summary(String affectedService, String createdFrom, String createdBefore) {
        var filter = filter(affectedService, createdFrom, createdBefore);
        var statuses = new EnumMap<IncidentStatus, Long>(IncidentStatus.class);
        var severities = new EnumMap<IncidentSeverity, Long>(IncidentSeverity.class);
        for (var value : IncidentStatus.values()) statuses.put(value, 0L);
        for (var value : IncidentSeverity.values()) severities.put(value, 0L);
        var rows = jdbc.query("select status, severity, count(*) as amount from incidents "
                        + "where 1=1 " + filter.sql() + " "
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
        try { return LocalDateTime.parse(value, java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME); }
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
