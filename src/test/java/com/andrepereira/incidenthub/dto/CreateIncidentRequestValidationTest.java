package com.andrepereira.incidenthub.dto;

import com.andrepereira.incidenthub.domain.IncidentSeverity;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class CreateIncidentRequestValidationTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t", "\n", " \t\n "})
    void rejectsMissingOrBlankAffectedService(String service) {
        var violations = validator.validate(request(service));
        assertEquals(1, violations.size());
        assertEquals("affectedService", violations.iterator().next().getPropertyPath().toString());
    }

    @Test
    void acceptsAffectedServiceAtMaximumLength() {
        assertTrue(validator.validate(request("a".repeat(100))).isEmpty());
    }

    @Test
    void rejectsAffectedServiceOverMaximumLength() {
        var violations = validator.validate(request("a".repeat(101)));
        assertEquals(1, violations.size());
        assertEquals("affectedService", violations.iterator().next().getPropertyPath().toString());
    }

    private CreateIncidentRequest request(String service) {
        return new CreateIncidentRequest("Queue stopped", "Messages are not consumed",
                IncidentSeverity.P2_HIGH, service);
    }
}
