package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FactoryAnalyticsTest {
    private final ObjectMapper json = new ObjectMapper();
    private final FactoryAnalytics analytics = new FactoryAnalytics(new Store(null, null, json), null);

    @Test
    void firstPassRateKeepsWeightedDenominatorAndRejectsInvalidInspectionQuantities() throws Exception {
        var spec = FactoryAnalytics.parse(json.readTree("""
                {"metric":"first_pass_rate","dimensions":["equipment","month"],"start":"2026-10",
                 "end":"2026-11","sort":"desc","filters":{}}
                """));
        var source = json.readTree("""
                {"orders":[
                    {"woNo":"WO-A","workshop":"W03","partNo":"P1"},
                    {"woNo":"WO-B","workshop":"W01","partNo":"P2"}],
                 "operations":[{"woNo":"WO-A","opSeq":10,"equipmentCode":"EQ-A"}],
                 "inspections":[
                    {"inspectNo":"I1","woNo":"WO-A","opSeq":10,"inspectTime":"2026-10-01T08:00:00","inspectedQty":100,"ngQty":20},
                    {"inspectNo":"I2","woNo":"WO-A","opSeq":10,"inspectTime":"2026-10-01T09:00:00","inspectedQty":5,"ngQty":0},
                    {"inspectNo":"I3","woNo":"WO-A","opSeq":10,"inspectTime":"2026-10-01T10:00:00","inspectedQty":20,"ngQty":0,"reinspection":true},
                    {"inspectNo":"I4","woNo":"WO-A","opSeq":10,"inspectTime":"2026-11-01T08:00:00","ngQty":0},
                    {"inspectNo":"I5","woNo":"WO-B","opSeq":10,"inspectTime":"2026-11-01T08:00:00","inspectedQty":70,"ngQty":0}
                 ]}
                """);
        var result = analytics.aggregate(spec, FactoryAnalytics.production(spec, source, "W03"));
        assertEquals(85, result.path("total").path("numerator").asInt());
        assertEquals(105, result.path("total").path("denominator").asInt());
        assertEquals(80.95, result.path("total").path("value").asDouble());
        assertEquals(1, result.path("total").path("excluded").asInt());
        assertTrue(result.path("periods").get(1).path("value").isNull());
        assertEquals("WO-A", result.path("groups").get(0).path("orders").get(0).path("woNo").asText());
    }

    @Test
    void refusesInconsistentDeliverySourceAndEquipmentDeliveryGrouping() throws Exception {
        var input = json.readTree("""
                {"metric":"otd","dimensions":["workshop"],"start":"2026-10","end":"2026-11","sort":"declined","filters":{}}
                """);
        var spec = FactoryAnalytics.parse(input);
        var source = json.readTree("""
                {"dueCount":2,"onTimeCount":1,"orders":[
                    {"woNo":"WO-A","workshop":"W03","partNo":"P1","planEndDate":"2026-10-10","actualEndDate":"2026-10-10","status":"已完工"}]}
                """);
        assertThrows(ApiFailure.class, () -> FactoryAnalytics.delivery(spec, source, "W03"));
        ((com.fasterxml.jackson.databind.node.ArrayNode) input.path("dimensions")).set(0, "equipment");
        assertThrows(ApiFailure.class, () -> FactoryAnalytics.parse(input));
    }
}
