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
    }
}
