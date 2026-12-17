package com.andrepereira.incidenthub;

import com.andrepereira.incidenthub.domain.IncidentSeverity;
import com.andrepereira.incidenthub.domain.IncidentStatus;
import com.andrepereira.incidenthub.dto.CreateIncidentRequest;
import com.andrepereira.incidenthub.dto.UpdateIncidentStatusRequest;
import com.andrepereira.incidenthub.exception.IncidentNotFoundException;
import com.andrepereira.incidenthub.exception.InvalidIncidentStatusTransitionException;
import com.andrepereira.incidenthub.service.IncidentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Year;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
// Transactions belong to the service/TransactionTemplate, not the test listener.
@TestExecutionListeners(DependencyInjectionTestExecutionListener.class)
class IncidentPersistenceTest {
    @Autowired IncidentService service;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;
    @Autowired com.andrepereira.incidenthub.repository.IncidentStatusHistoryRepository historyRepository;

    @Test
    void readsOnlyTheRequestedIncidentHistoryAndHandlesMissingCodes() {
        var first = service.create(request());
        var other = service.create(request());
        assertTrue(service.findStatusHistory(first.code()).isEmpty());
        service.updateStatus(first.code(), new UpdateIncidentStatusRequest(IncidentStatus.INVESTIGATING));
        service.updateStatus(other.code(), new UpdateIncidentStatusRequest(IncidentStatus.INVESTIGATING));
        service.updateStatus(first.code(), new UpdateIncidentStatusRequest(IncidentStatus.IDENTIFIED));
        var history = service.findStatusHistory(first.code());
        assertEquals(2, history.size());
        assertEquals(IncidentStatus.OPEN, history.getFirst().fromStatus());
        assertEquals(IncidentStatus.INVESTIGATING, history.getFirst().toStatus());
        assertEquals(IncidentStatus.INVESTIGATING, history.getLast().fromStatus());
        assertEquals(IncidentStatus.IDENTIFIED, history.getLast().toStatus());
        assertTrue(history.getFirst().id() < history.getLast().id());
        assertEquals(service.findByCode(first.code()).updatedAt(), history.getLast().changedAt());
        assertEquals(1, service.findStatusHistory(other.code()).size());
        assertThrows(IncidentNotFoundException.class,
                () -> service.findStatusHistory("missing-" + UUID.randomUUID()));
    }

    @Test
    void rollsBackStatusAndHistoryTogether() {
        var created = service.create(request());
        var before = service.findByCode(created.code());
        var transaction = new TransactionTemplate(transactionManager);
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            service.updateStatus(created.code(), new UpdateIncidentStatusRequest(IncidentStatus.INVESTIGATING));
            assertEquals(1, historyRepository.findByIncidentIdOrderByIdAsc(created.id()).size());
            throw new IllegalStateException("Simulated failure after history insert");
        }));
        assertEquals(before, service.findByCode(created.code()));
        assertTrue(historyRepository.findByIncidentIdOrderByIdAsc(created.id()).isEmpty());
    }

    @Test
    void paginatesWithStableOrderingWhenCreationTimesMatch() {
        var created = java.util.stream.IntStream.range(0, 3)
                .mapToObj(i -> service.create(request())).toList();
        for (var incident : created) {
            jdbc.update("update incidents set created_at = timestamp '2999-01-01 00:00:00' where id = ?",
                    incident.id());
        }
        var expected = created.stream().map(i -> i.id().toString())
                .sorted(java.util.Comparator.reverseOrder()).toList();
        var first = service.findAll(0, 2, null, null, null);
        var second = service.findAll(1, 2, null, null, null);
        assertEquals(expected.subList(0, 2), first.content().stream().map(i -> i.id().toString()).toList());
        assertEquals(expected.get(2), second.content().getFirst().id().toString());
        assertTrue(first.totalElements() >= 3);
        assertEquals((first.totalElements() + 1) / 2, first.totalPages());
        assertTrue(service.findAll(100000, 2, null, null, null).content().isEmpty());
    }

    @Test
    void combinesFiltersBeforePaginationAndCount() {
        String serviceName = "Filter-" + UUID.randomUUID();
        var first = service.create(new CreateIncidentRequest("First", "Failure",
                IncidentSeverity.P1_CRITICAL, serviceName));
        var second = service.create(new CreateIncidentRequest("Second", "Failure",
                IncidentSeverity.P1_CRITICAL, serviceName));
        service.updateStatus(second.code(), new UpdateIncidentStatusRequest(IncidentStatus.INVESTIGATING));
        service.create(new CreateIncidentRequest("Third", "Failure", IncidentSeverity.P2_HIGH, serviceName));
        service.create(new CreateIncidentRequest("Other service", "Failure",
                IncidentSeverity.P1_CRITICAL, serviceName + "-extra"));

        var combined = service.findAll(0, 1, IncidentStatus.OPEN, IncidentSeverity.P1_CRITICAL,
                "  " + serviceName.toUpperCase(java.util.Locale.ROOT) + "  ");
        assertEquals(1, combined.totalElements());
        assertEquals(1, combined.totalPages());
        assertEquals(first.code(), combined.content().getFirst().code());
        var byService = service.findAll(0, 2, null, null, serviceName);
        assertEquals(3, byService.totalElements());
        assertEquals(2, byService.totalPages());
        assertEquals(2, byService.content().size());
        assertEquals(1, service.findAll(1, 2, null, null, serviceName).content().size());
        assertEquals(2, service.findAll(0, 20, null, IncidentSeverity.P1_CRITICAL, serviceName).totalElements());
        assertEquals(1, service.findAll(0, 20, IncidentStatus.INVESTIGATING, null, serviceName).totalElements());

        var byStatus = service.findAll(0, 100, IncidentStatus.INVESTIGATING, null, null);
        assertTrue(byStatus.content().stream().anyMatch(i -> i.code().equals(second.code())));
        assertTrue(byStatus.content().stream().allMatch(i -> i.status() == IncidentStatus.INVESTIGATING));
        var bySeverity = service.findAll(0, 100, null, IncidentSeverity.P1_CRITICAL, null);
        assertTrue(bySeverity.content().stream().anyMatch(i -> i.code().equals(first.code())));
        assertTrue(bySeverity.content().stream().allMatch(i -> i.severity() == IncidentSeverity.P1_CRITICAL));
        assertTrue(service.findAll(0, 20, IncidentStatus.CLOSED, null, serviceName).content().isEmpty());
        assertEquals(0, service.findAll(0, 20, null, null, "missing-" + UUID.randomUUID()).totalElements());
    }

    private CreateIncidentRequest request() {
        return new CreateIncidentRequest("Queue stopped " + UUID.randomUUID(),
                "Messages are not consumed", IncidentSeverity.P2_HIGH, "QueueHandler");
    }

    @Test
    void persistsIncidentsWithUniqueSequentialCodes() {
        var first = service.create(request());
        var second = service.create(request());
        assertNotNull(first.id());
        assertNotEquals(first.id(), second.id());
        assertTrue(first.code().matches("INC-" + Year.now().getValue() + "-\\d{5,}"));
        long firstSequence = Long.parseLong(first.code().substring(first.code().lastIndexOf('-') + 1));
        long secondSequence = Long.parseLong(second.code().substring(second.code().lastIndexOf('-') + 1));
        assertTrue(secondSequence > firstSequence);
        var reloaded = service.findByCode(first.code());
        assertEquals(first.id(), reloaded.id());
        assertEquals(first.code(), reloaded.code());
        assertEquals(first.title(), reloaded.title());
        assertEquals(first.description(), reloaded.description());
        assertEquals(first.severity(), reloaded.severity());
        assertEquals(first.affectedService(), reloaded.affectedService());
        assertEquals(IncidentStatus.OPEN, reloaded.status());
        assertNotNull(reloaded.createdAt());
        assertNotNull(reloaded.updatedAt());
        assertEquals(IncidentStatus.OPEN, first.status());
        assertNull(first.resolvedAt());
    }

    @Test
    void commitsLifecycleAndPreservesResolutionTimeAfterClosing() {
        var created = service.create(request());
        assertTrue(historyRepository.findByIncidentIdOrderByIdAsc(created.id()).isEmpty());
        for (var status : new IncidentStatus[]{IncidentStatus.INVESTIGATING,
                IncidentStatus.IDENTIFIED, IncidentStatus.MONITORING, IncidentStatus.RESOLVED}) {
            service.updateStatus(created.code(), new UpdateIncidentStatusRequest(status));
            assertEquals(status, service.findByCode(created.code()).status());
        }
        var resolved = service.findByCode(created.code());
        assertNotNull(resolved.resolvedAt());
        service.updateStatus(created.code(), new UpdateIncidentStatusRequest(IncidentStatus.CLOSED));
        var closed = service.findByCode(created.code());
        assertEquals(IncidentStatus.CLOSED, closed.status());
        assertEquals(resolved.resolvedAt(), closed.resolvedAt());
        assertFalse(closed.updatedAt().isBefore(created.updatedAt()));
        assertThrows(InvalidIncidentStatusTransitionException.class,
                () -> service.updateStatus(created.code(), new UpdateIncidentStatusRequest(IncidentStatus.OPEN)));
        assertEquals(closed, service.findByCode(created.code()));
        var history = historyRepository.findByIncidentIdOrderByIdAsc(created.id());
        assertEquals(5, history.size());
        var statuses = IncidentStatus.values();
        for (int index = 0; index < history.size(); index++) {
            assertEquals(statuses[index], history.get(index).getFromStatus());
            assertEquals(statuses[index + 1], history.get(index).getToStatus());
            assertNotNull(history.get(index).getId());
            if (index > 0) assertTrue(history.get(index).getId() > history.get(index - 1).getId());
        }
        assertEquals(closed.updatedAt(), history.getLast().getChangedAt());
    }

    @Test
    void rollsBackCreationWhenOuterTransactionFails() {
        var code = new AtomicReference<String>();
        var transaction = new TransactionTemplate(transactionManager);
        assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
            code.set(service.create(request()).code());
            throw new IllegalStateException("Simulated failure before commit");
        }));
        assertNotNull(code.get());
        assertThrows(IncidentNotFoundException.class, () -> service.findByCode(code.get()));
    }

    @Test
    void serializesCompetingStatusUpdates() throws Exception {
        var created = service.create(request());
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<Boolean> update = () -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Start timeout");
                try {
                    service.updateStatus(created.code(), new UpdateIncidentStatusRequest(IncidentStatus.INVESTIGATING));
                    return true;
                } catch (InvalidIncidentStatusTransitionException expected) {
                    return false;
                }
            };
            var first = executor.submit(update);
            var second = executor.submit(update);
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            assertNotEquals(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
        }
        assertEquals(IncidentStatus.INVESTIGATING, service.findByCode(created.code()).status());
        var history = historyRepository.findByIncidentIdOrderByIdAsc(created.id());
        assertEquals(1, history.size());
        assertEquals(IncidentStatus.OPEN, history.getFirst().getFromStatus());
        assertEquals(IncidentStatus.INVESTIGATING, history.getFirst().getToStatus());
    }
}
