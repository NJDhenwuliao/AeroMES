package com.aeromes.extensions.exceptions;

import org.junit.jupiter.api.Test;
import java.time.LocalDateTime;
import java.util.List;
import static com.aeromes.extensions.exceptions.RecoverySchedule.*;
import static org.junit.jupiter.api.Assertions.*;

class RecoveryScheduleTest {
    private final LocalDateTime morning = LocalDateTime.parse("2026-11-23T08:00");
    private final Window inspection = window(120, 480);

    @Test
    void skipsAnOccupiedResourceAndComparesTwoSchedulesUsingTheSameEvidence() {
        var standard = new Stage(10, "加工", 60, "EQ-01", null, null, false, false, List.of(window(0, 420)));
        var alternative = new Stage(10, "加工", 60, "EQ-02", null, null, false, false, standard.staff());
        ResourceCheck probe = (stage, slot) -> stage.equipment().equals("EQ-01") && slot.start().isBefore(morning.plusMinutes(180))
                ? new Check(false, morning.plusMinutes(180), "设备占用")
                : new Check(true, null, null);
        var before = calculate(List.of(standard), morning, morning, null, inspection, 30, probe);
        var after = calculate(List.of(alternative), morning, morning, null, inspection, 30, probe);
        assertEquals(morning.plusMinutes(270), before.finish());
        assertEquals(morning.plusMinutes(150), after.finish());
        assertEquals(morning.plusMinutes(120), after.steps().get(1).start());
    }

    @Test
    void distinguishesMaterialBlockFromInsufficientInspectionTime() {
        var stage = new Stage(10, "加工", 60, null, null, null, false, false, List.of(window(0, 90)));
        ResourceCheck probe = (op, slot) -> new Check(true, null, null);
        var material = calculate(List.of(stage), morning, morning, "课程领料未齐套", inspection, 30, probe);
        assertEquals("课程领料未齐套", material.reason());
        assertTrue(material.steps().isEmpty());
        var quality = calculate(List.of(stage), morning, morning, null, window(60, 61), 30, probe);
        assertNull(quality.finish());
        assertEquals(10, quality.blockedAt());
        assertEquals(List.of("加工"), quality.steps().stream().map(Step::phase).toList());
    }

    @Test
    void letsAnAlreadyProcessedBatchBeInspectedWhileWaitingForMaterial() {
        var waitingInspection = new Stage(10, "前序待检", 0, null, null, null, false, false, List.of());
        var nextOperation = new Stage(20, "后序加工", 60, null, null, null, false, false, List.of(window(0, 420)));
        var ready = morning.plusMinutes(120);
        var result = calculate(List.of(waitingInspection, nextOperation), morning, ready,
                null, window(0, 420), 15, (op, slot) -> new Check(true, null, null));
        assertEquals(morning, result.steps().get(0).start());
        assertEquals(ready, result.steps().get(1).start());
        assertEquals(ready.plusMinutes(75), result.finish());
    }

    private Window window(int start, int end) {
        return new Window(morning.plusMinutes(start), morning.plusMinutes(end));
    }
}
