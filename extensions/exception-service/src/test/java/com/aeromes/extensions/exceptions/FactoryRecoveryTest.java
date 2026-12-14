package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FactoryRecoveryTest {
    private static final String ORDER = "WO-TEST-01";
    private static final String WORKSHOP = "W03 机加车间";
    private static final DateTimeFormatter SQL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Test
    void comparesBothTimelinesUsingTheOrderAssignmentAndLiveResourceChecks() {
        ObjectMapper json = new ObjectMapper().findAndRegisterModules()
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        var store = new Store(null, null, json);
        var day = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).toLocalDate().plusDays(1);
        var start = day.atTime(8, 0);
        var course = new CourseClient("http://127.0.0.1:8080/api", json) {
            @Override
            JsonNode call(Actor actor, String method, String path, JsonNode payload) {
                assertEquals("GET", method);
                if (path.equals("/order/work-order/" + ORDER)) return json.valueToTree(Map.of(
                        "woNo", ORDER, "workshop", WORKSHOP, "status", "已下达", "planEndDate", day.toString()));
                if (path.equals("/material/feeding/" + ORDER)) return json.valueToTree(List.of(
                        Map.of("materialCode", "MAT-01", "issuedQty", 5, "quotaQty", 5)));
                if (path.equals("/process/operation?woNo=" + ORDER)) return json.valueToTree(List.of(
                        Map.of("woNo", ORDER, "opSeq", 10, "opName", "加工", "status", "待开工",
                                "equipmentType", "数控铣床", "equipmentCode", "EQ-01", "planQty", 5, "doneQty", 0,
                                "stdHours", "0.2", "hourUnit", "h/件")));
                if (path.startsWith("/labor/assignment/page?woNo=" + ORDER)) return json.valueToTree(Map.of(
                        "total", 1, "records", List.of(Map.of("woNo", ORDER, "workshop", WORKSHOP,
                                "opSeq", 10, "status", "已派工", "assignQty", 5,
                                "planStart", start.toString(), "planEnd", start.plusHours(6).toString()))));
                if (path.equals("/process/equipment/options")) return json.valueToTree(List.of(
                        equipment("EQ-01"), equipment("EQ-02")));
                if (path.startsWith("/process/occupancy/check-conflict?")) {
                    if (path.contains("resourceCode=EQ-01") && path.contains("startTime=" + q(start.format(SQL_TIME)))) {
                        return json.valueToTree(Map.of("conflict", true, "occupancyNo", "OCC-01",
                                "startTime", start.format(SQL_TIME), "endTime", start.plusHours(3).format(SQL_TIME)));
                    }
                    return json.valueToTree(Map.of("conflict", false));
                }
                if (path.startsWith("/process/occupancy/page?")) return json.valueToTree(Map.of("records", List.of()));
                throw new AssertionError("Unexpected source " + path);
            }
        };
        var supply = new SupplyReadClient(store, "http://127.0.0.1:8094") {
            @Override
            JsonNode portfolio(Actor actor, String warehouse, List<UUID> ids, String woNo) {
                assertEquals(ORDER, woNo);
                return json.valueToTree(Map.of("records", List.of()));
            }
        };
        var recovery = new FactoryRecovery(store, course, supply, null);
        var input = new FactoryRecovery.Input(ORDER, start, start.plusHours(2), start.plusHours(8),
                30, null, null, null, null, null, 10, "EQ-02", null);
        var result = recovery.compare(new Actor(1, "EMP-01", List.of("TEAM_LEADER"), WORKSHOP, ""), input);
        assertEquals(start.plusMinutes(270), LocalDateTime.parse(result.path("baseline").path("finish").asText()));
        assertEquals(start.plusMinutes(150), LocalDateTime.parse(result.path("scenario").path("finish").asText()));
        assertEquals(120, result.path("minutesRecovered").asLong());
        assertTrue(result.path("scenario").path("meetsDueDate").asBoolean());
        assertEquals("EQ-02", result.path("operations").get(0).path("alternativeEquipment").get(0).asText());
    }

    private Map<String, String> equipment(String code) {
        return Map.of("equipmentCode", code, "equipmentType", "数控铣床", "workshop", WORKSHOP, "availStatus", "可用");
    }
}
