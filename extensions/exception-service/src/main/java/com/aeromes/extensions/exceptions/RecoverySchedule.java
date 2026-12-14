package com.aeromes.extensions.exceptions;

import java.time.*;
import java.util.*;

/** Earliest serial schedule under explicit windows. A probe may move an interval past a live conflict. */
final class RecoverySchedule {
    record Window(LocalDateTime start, LocalDateTime end) {
        Window {
            if (start == null || end == null || !end.isAfter(start)) throw new IllegalArgumentException("Invalid window");
        }
    }
    record Stage(int sequence, String name, long minutes, String equipment, String tooling,
                 String blocker, boolean finished, boolean transferPending, List<Window> staff) {}
    record Step(int sequence, String name, String phase, LocalDateTime start, LocalDateTime end) {}
    record Result(String status, LocalDateTime finish, Integer blockedAt, String reason, List<Step> steps) {}
    record Check(boolean free, LocalDateTime retryAt, String reason) {}

    interface ResourceCheck {
        Check check(Stage stage, Window window);
    }

    static Result calculate(List<Stage> stages, LocalDateTime start, LocalDateTime materialReadyAt, String materialBlock,
                            Window inspection, int inspectionMinutes, ResourceCheck resourceCheck) {
        List<Step> steps = new ArrayList<>();
        var cursor = start;
        for (var stage : stages) {
            if (stage.blocker() != null) return blocked(stage, stage.blocker(), steps);
            if (stage.finished()) {
                if (stage.transferPending()) return blocked(stage, "前道工序已完工，等待实际转序。", steps);
                continue;
            }
            if (stage.minutes() > 0) {
                if (materialBlock != null) return blocked(stage, materialBlock, steps);
                if (stage.staff().isEmpty()) return blocked(stage, "没有覆盖剩余加工量的人员窗口。", steps);
                Window chosen = null;
                String reason = "派工窗口无法在前序结束后容纳整段加工。";
                for (var staff : stage.staff().stream().sorted(Comparator.comparing(Window::start)).toList()) {
                    var from = later(later(cursor, materialReadyAt), staff.start());
                    while (!from.plusMinutes(stage.minutes()).isAfter(staff.end())) {
                        var attempt = new Window(from, from.plusMinutes(stage.minutes()));
                        if (chosen != null && !attempt.end().isBefore(chosen.end())) break;
                        var check = resourceCheck.check(stage, attempt);
                        if (check.free()) {
                            chosen = attempt;
                            break;
                        }
                        reason = check.reason();
                        if (check.retryAt() == null || !check.retryAt().isAfter(from)) break;
                        from = check.retryAt();
                    }
                }
                if (chosen == null) return blocked(stage, reason, steps);
                steps.add(new Step(stage.sequence(), stage.name(), "加工", chosen.start(), chosen.end()));
                cursor = chosen.end();
            }
            if (inspection == null) return blocked(stage, "需要确认检验窗口和预计检验用时。", steps);
            var inspectionStart = later(cursor, inspection.start());
            var inspectionEnd = inspectionStart.plusMinutes(inspectionMinutes);
            if (inspectionEnd.isAfter(inspection.end())) return blocked(stage, "检验窗口无法容纳该工序的检验。", steps);
            steps.add(new Step(stage.sequence(), stage.name(), "检验", inspectionStart, inspectionEnd));
            cursor = inspectionEnd;
        }
        return new Result("ESTIMATED", cursor, null, null, List.copyOf(steps));
    }

    private static Result blocked(Stage stage, String reason, List<Step> steps) {
        return new Result("BLOCKED", null, stage.sequence(), reason, List.copyOf(steps));
    }

    private static LocalDateTime later(LocalDateTime left, LocalDateTime right) {
        return left.isBefore(right) ? right : left;
    }

    private RecoverySchedule() {}
}
