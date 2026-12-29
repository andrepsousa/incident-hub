package com.andrepereira.incidenthub.contract;

import com.andrepereira.incidenthub.controller.IncidentController;
import com.andrepereira.incidenthub.controller.IncidentReportController;
import com.andrepereira.incidenthub.controller.CsrfController;
import com.andrepereira.incidenthub.controller.CurrentUserController;
import com.andrepereira.incidenthub.controller.IncidentNoteController;
import com.andrepereira.incidenthub.domain.IncidentSeverity;
import com.andrepereira.incidenthub.domain.IncidentStatus;
import com.andrepereira.incidenthub.dto.*;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

class OpenApiContractTest {
    private final JsonNode contract;

    OpenApiContractTest() throws Exception {
        try (var input = new ClassPathResource("static/openapi.json").getInputStream()) {
            contract = JsonMapper.builder().build().readTree(input);
        }
    }

    @Test
    void documentsExactlyTheImplementedOperations() {
        var mvc = MockMvcBuilders.standaloneSetup(new IncidentController(null), new IncidentNoteController(null), new CsrfController(), new CurrentUserController(), new IncidentReportController(null)).build();
        var mappings = mvc.getDispatcherServlet().getWebApplicationContext()
                .getBean(RequestMappingHandlerMapping.class);
        var actual = new TreeSet<String>();
        mappings.getHandlerMethods().forEach((mapping, method) -> {
            for (var path : mapping.getPatternValues()) {
                for (var verb : mapping.getMethodsCondition().getMethods()) {
                    actual.add(verb.name().toLowerCase(Locale.ROOT) + " " + path);
                }
            }
        });
        var documented = new TreeSet<String>();
        var operationIds = new HashSet<String>();
        for (var path : contract.path("paths").properties()) {
            for (var operation : path.getValue().properties()) {
                if (!Set.of("get", "post", "patch", "put", "delete").contains(operation.getKey())) continue;
                documented.add(operation.getKey() + " " + path.getKey());
                assertTrue(operationIds.add(operation.getValue().path("operationId").asString()));
                assertFalse(operation.getValue().path("responses").isEmpty());
            }
        }
        assertEquals(actual, documented);
    }

    @Test
    void enumValuesAndResponsePropertiesFollowJavaTypes() {
        assertEquals(Arrays.stream(IncidentStatus.values()).map(Enum::name).toList(),
                strings(contract.at("/components/schemas/IncidentStatus/enum")));
        assertEquals(Arrays.stream(IncidentSeverity.values()).map(Enum::name).toList(),
                strings(contract.at("/components/schemas/IncidentSeverity/enum")));
        for (var type : List.of(IncidentResponse.class, IncidentNoteResponse.class,
                IncidentPageResponse.class, IncidentNotePageResponse.class, IncidentStatusHistoryResponse.class,
                CreateIncidentRequest.class, CreateIncidentNoteRequest.class, UpdateIncidentStatusRequest.class, CsrfResponse.class, CurrentUserResponse.class, IncidentSummaryResponse.class, IncidentBacklogAgeResponse.class, IncidentBacklogItem.class, IncidentBacklogOldestResponse.class, IncidentResolutionResponse.class, IncidentServiceReportResponse.class, IncidentServiceReportPage.class)) {
            var expected = Arrays.stream(type.getRecordComponents()).map(c -> c.getName()).collect(Collectors.toSet());
            var schema = contract.at("/components/schemas/" + type.getSimpleName());
            var properties = schema.path("properties").properties().stream().map(Map.Entry::getKey).collect(Collectors.toSet());
            assertEquals(expected, properties, type.getSimpleName());
            assertEquals(expected, new HashSet<>(strings(schema.path("required"))), type.getSimpleName());
        }
        assertTrue(contract.at("/components/schemas/IncidentResponse/properties/resolvedAt/nullable").asBoolean());
    }

    @Test
    void allReferencesResolveAndLocalDatesDoNotClaimTimezone() {
        checkReferences(contract);
        assertEquals("3.0.3", contract.path("openapi").asString());
        assertEquals("#/components/securitySchemes/basicAuth", "#/components/securitySchemes/"
                + contract.path("security").get(0).properties().iterator().next().getKey());
        assertFalse(contract.at("/components/schemas/LocalTimestamp").has("format"));
    }

    private void checkReferences(JsonNode node) {
        if (node.has("$ref")) {
            String reference = node.path("$ref").asString();
            assertTrue(reference.startsWith("#/components/"), reference);
            assertFalse(contract.at(reference.substring(1)).isMissingNode(), reference);
        }
        for (var child : node) checkReferences(child);
    }

    private List<String> strings(JsonNode array) {
        var result = new ArrayList<String>();
        array.forEach(item -> result.add(item.asString()));
        return result;
    }
}
