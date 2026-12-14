package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.validation.constraints.*;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.Semaphore;

import static com.aeromes.extensions.exceptions.ApiFailure.require;
import static com.aeromes.extensions.exceptions.RecoverySchedule.*;

@Service
class FactoryRecovery {
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter COURSE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private final Semaphore slots = new Semaphore(2);
    private final Store store;
    private final CourseClient course;
    private final SupplyReadClient supply;
    private final AgentRuns runs;

    record Input(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,60}") String workOrder,
                 @NotNull LocalDateTime start, LocalDateTime inspectionStart, LocalDateTime inspectionEnd,
                 @Min(1) @Max(480) Integer inspectionMinutes, LocalDateTime materialReadyAt, LocalDateTime extensionReadyAt,
                 @Positive Integer extraOperation, LocalDateTime extraStart, LocalDateTime extraEnd,
                 @Positive Integer equipmentOperation, @Pattern(regexp="[A-Za-z0-9_-]{1,60}") String alternativeEquipment,
                 UUID supplyRun) {}
    record Source(String state, List<ObjectNode> records) {}

    FactoryRecovery(Store store, CourseClient course, SupplyReadClient supply, AgentRuns runs) {
        this.store = store;
        this.course = course;
        this.supply = supply;
        this.runs = runs;
    }

    ObjectNode compare(Actor actor, Input input) {
        require(actor.manager(), 403, "RECOVERY_ROLE", "班组长、主管或管理员可以进行交付试算");
        require(slots.tryAcquire(), 429, "RECOVERY_BUSY", "正在处理其他试算，请稍后再试");
        try {
            return readAndCompare(actor, input);
        } finally {
            slots.release();
        }
    }

    private ObjectNode readAndCompare(Actor actor, Input input) {
        var now = LocalDateTime.now(ZONE);
        require(!input.start().isBefore(now.toLocalDate().atStartOfDay()) && !input.start().isAfter(now.plusDays(14)),
                400, "RECOVERY_TIME", "请选择今天起十四天内的试算起点");
        var start = input.start().isBefore(now) ? now.withSecond(0).withNano(0).plusMinutes(1) : input.start();
        var inspection = window(input.inspectionStart(), input.inspectionEnd(), start);
        var extra = window(input.extraStart(), input.extraEnd(), start);
        require((inspection == null) == (input.inspectionMinutes() == null) && (extra == null) == (input.extraOperation() == null),
                400, "RECOVERY_INPUT", "请完整填写检验窗口或追加派工信息");
        require((input.equipmentOperation() == null) == (input.alternativeEquipment() == null),
                400, "RECOVERY_INPUT", "请完整填写替代设备及对应工序");
        require((input.materialReadyAt() == null || !input.materialReadyAt().isAfter(start.plusDays(14)))
                        && (input.extensionReadyAt() == null || !input.extensionReadyAt().isAfter(start.plusDays(14))),
                400, "RECOVERY_TIME", "领料齐套假设超出试算范围");

        String wo = input.workOrder();
        JsonNode order = course.order(actor, wo);
        require(order != null && wo.equals(order.path("woNo").asText()), 404, "ORDER_MISSING", "未找到工单");
        String workshop = order.path("workshop").asText();
        require(!workshop.isBlank(), 409, "RECOVERY_SOURCE", "工单缺少车间信息");
        actor.workshop(workshop);
        if (order.hasNonNull("planStartDate")) {
            var plannedStart = LocalDate.parse(order.path("planStartDate").asText()).atStartOfDay();
            if (plannedStart.isAfter(start)) start = plannedStart;
        }
        require(!start.isAfter(now.plusDays(14)), 400, "RECOVERY_TIME", "计划开工日超出本次试算范围");

        ObjectNode data = store.json.createObjectNode();
        data.put("workOrder", wo).put("workshop", workshop).put("orderStatus", order.path("status").asText());
        data.put("collectedAt", now.toString()).put("start", start.toString()).put("zone", ZONE.getId());
        data.set("dueDate", order.path("planEndDate"));
        data.set("orderUpdatedAt", order.path("updatedAt"));
        data.set("assumptions", store.json.valueToTree(input));

        var courseMaterial = course.call(actor, "GET", "/material/feeding/" + course.q(wo), null);
        require(courseMaterial != null && courseMaterial.isArray(), 502, "RECOVERY_SOURCE", "课程领料响应不完整");
        boolean ready = !courseMaterial.isEmpty();
        var shortages = data.putArray("courseShortages");
        for (var row : courseMaterial) {
            BigDecimal quota = decimal(row, "quotaQty");
            BigDecimal issued = row.path("issuedQty").isNull() ? BigDecimal.ZERO : decimal(row, "issuedQty");
            if (quota == null || issued == null || quota.signum() < 0 || issued.signum() < 0) {
                ready = false;
                continue;
            }
            if (quota.compareTo(issued) > 0) {
                ready = false;
                shortages.addObject().put("material", row.path("materialCode").asText())
                        .put("remaining", quota.subtract(issued));
            }
        }
        data.put("courseMaterial", ready ? "READY" : courseMaterial.isEmpty() ? "NO_RECORD" : "NOT_READY");

        var extension = extensionSupply(actor, wo);
        data.put("extensionMaterial", extension.state());
        data.set("extensionRisks", store.json.valueToTree(extension.records()));
        if (input.supplyRun() != null) data.set("receipt", receipt(actor, wo, input.supplyRun()));

        var operations = course.operations(actor, wo);
        require(operations != null && operations.isArray() && operations.size() <= 24,
                502, "RECOVERY_SOURCE", "工序数据缺失或超过试算上限");
        List<JsonNode> route = new ArrayList<>();
        operations.forEach(route::add);
        route.sort(Comparator.comparingInt(row -> row.path("opSeq").asInt()));
        Set<Integer> sequences = new HashSet<>();
        for (var row : route) {
            int sequence = row.path("opSeq").asInt();
            require(wo.equals(row.path("woNo").asText()) && sequence > 0 && sequences.add(sequence),
                    502, "RECOVERY_SOURCE", "工序与工单无法核对");
        }
        if (extra != null) require(route.stream().anyMatch(row -> row.path("opSeq").asInt() == input.extraOperation()
                        && Set.of("待开工","加工中").contains(row.path("status").asText())
                        && row.path("doneQty").asInt(-1) < row.path("planQty").asInt(-1)),
                400, "RECOVERY_INPUT", "追加派工仅适用于仍需加工的工序");

        boolean eligible = Set.of("已下达", "投产中").contains(order.path("status").asText());
        if (!eligible || route.isEmpty()) {
            var reason = !eligible ? "当前工单状态不适用继续加工试算。" : "没有可用于试算的工序快照。";
            var blocked = new Result("BLOCKED", null, null, reason, List.of());
            data.set("baseline", store.json.valueToTree(blocked));
            data.set("scenario", store.json.valueToTree(blocked));
            return data;
        }
        String query = "?woNo=" + course.q(wo);
        var assignmentPage = course.call(actor, "GET", "/labor/assignment/page" + query + "&page=1&size=200", null);
        require(assignmentPage != null && assignmentPage.path("records").isArray() &&
                assignmentPage.path("total").asLong(-1) == assignmentPage.path("records").size(),
                502, "RECOVERY_SOURCE", "派工明细超出单轮核验上限或响应不完整");
        Map<String, JsonNode> machines = indexed(course.call(actor, "GET", "/process/equipment/options", null),
                "equipmentCode", workshop);
        if (input.alternativeEquipment() != null) {
            var alternative = machines.get(input.alternativeEquipment());
            require(alternative != null, 400, "RECOVERY_RESOURCE", "替代设备必须属于工单车间");
            require(route.stream().anyMatch(row -> row.path("opSeq").asInt() == input.equipmentOperation()
                            && "待开工".equals(row.path("status").asText())
                            && !row.path("equipmentType").asText("").isBlank()
                            && row.path("equipmentType").asText().equals(alternative.path("equipmentType").asText())),
                    400, "RECOVERY_RESOURCE", "仅待开工工序可试用匹配工序要求的替代设备");
        }
        Map<String, JsonNode> tools = route.stream().anyMatch(row -> row.hasNonNull("toolingCode") && !row.path("toolingCode").asText().isBlank())
                ? indexed(course.call(actor, "GET", "/process/tooling/options", null), "toolingCode", null)
                : Map.of();

        List<Stage> baseline = new ArrayList<>();
        List<Stage> scenario = new ArrayList<>();
        var operationEvidence = data.putArray("operations");
        for (int i = 0; i < route.size(); i++) {
            var row = route.get(i);
            int sequence = row.path("opSeq").asInt();
            int remaining = row.path("planQty").asInt(-1) - row.path("doneQty").asInt(-1);
            boolean predecessorChangesQuantity = i > 0 && "已完工".equals(route.get(i - 1).path("status").asText())
                    && route.get(i - 1).path("okQty").asInt(-1) != row.path("planQty").asInt(-1);
            var reserved = staff(assignmentPage.path("records"), wo, workshop, sequence, remaining, start);
            var stage = stage(row, i == route.size() - 1, reserved, machines, tools);
            if (predecessorChangesQuantity && !stage.finished()) {
                stage = new Stage(stage.sequence(), stage.name(), stage.minutes(), stage.equipment(), stage.tooling(),
                        "前道合格数量与本工序计划不一致，请先核对转序数量。", false, false, stage.staff());
            }
            baseline.add(stage);
            var windows = new ArrayList<>(reserved);
            if (extra != null && input.extraOperation() == sequence) windows.add(extra);
            var scenarioOperation = row;
            if (input.equipmentOperation() != null && input.equipmentOperation() == sequence) {
                scenarioOperation = row.deepCopy();
                ((ObjectNode) scenarioOperation).put("equipmentCode", input.alternativeEquipment());
            }
            scenario.add(predecessorChangesQuantity && !stage.finished() ? stage
                    : stage(scenarioOperation, i == route.size() - 1, List.copyOf(windows), machines, tools));
            var fact = operationEvidence.addObject().put("sequence", sequence).put("name", stage.name())
                    .put("status", row.path("status").asText()).put("remaining", remaining)
                    .put("minutes", stage.minutes());
            fact.set("revision", row.path("revision"));
            fact.set("staff", store.json.valueToTree(reserved));
            String equipmentType = row.path("equipmentType").asText("");
            if ("待开工".equals(row.path("status").asText()) && !equipmentType.isBlank() && remaining > 0) {
                var alternatives = fact.putArray("alternativeEquipment");
                machines.values().stream()
                        .filter(machine -> equipmentType.equals(machine.path("equipmentType").asText()) && machineUsable(machine))
                        .map(machine -> machine.path("equipmentCode").asText())
                        .filter(code -> !code.isBlank() && !code.equals(row.path("equipmentCode").asText()))
                        .sorted().limit(12).forEach(alternatives::add);
            }
            if (stage.equipment() != null) fact.put("equipment", stage.equipment());
            if (stage.tooling() != null) fact.put("tooling", stage.tooling());
        }

        var probes = data.putArray("resourceChecks");
        Map<List<String>, Check> checked = new HashMap<>();
        Map<String, JsonNode> reservations = new HashMap<>();
        int[] count = {0};
        var deadline = System.nanoTime() + Duration.ofSeconds(16).toNanos();
        ResourceCheck probe = (stage, window) -> checkResources(actor, wo, stage, window, tools, checked, reservations, count, deadline, probes);
        int inspectionMinutes = Objects.requireNonNullElse(input.inspectionMinutes(), 0);
        boolean extensionKnownReady = "NO_VISIBLE_RISK".equals(extension.state());
        String extensionBlock = "UNAVAILABLE".equals(extension.state()) ? "当前无法核对扩展供料。"
                : "扩展仓仍有待覆盖需求，请核对换批、补料及发放窗口。";
        Result before = calculate(baseline, start, start, materialBlock(ready, extensionKnownReady, extensionBlock),
                inspection, inspectionMinutes, probe);
        LocalDateTime scenarioStart = !ready && input.materialReadyAt() != null && input.materialReadyAt().isAfter(start)
                ? input.materialReadyAt() : start;
        if (!extensionKnownReady && input.extensionReadyAt() != null && input.extensionReadyAt().isAfter(scenarioStart)) {
            scenarioStart = input.extensionReadyAt();
        }
        String scenarioBlock = materialBlock(ready || input.materialReadyAt() != null,
                extensionKnownReady || input.extensionReadyAt() != null, extensionBlock);
        Result after = extra == null && input.materialReadyAt() == null && input.extensionReadyAt() == null
                && input.alternativeEquipment() == null ? before
                : calculate(scenario, start, scenarioStart, scenarioBlock, inspection, inspectionMinutes, probe);
        data.set("baseline", render(before, order));
        data.set("scenario", render(after, order));
        if (before.finish() != null && after.finish() != null) {
            data.put("minutesRecovered", Duration.between(after.finish(), before.finish()).toMinutes());
        }
        return data;
    }

    private String materialBlock(boolean courseReady, boolean extensionReady, String extensionBlock) {
        if (!courseReady) return "课程领料条件尚未核实齐套。";
        return extensionReady ? null : extensionBlock;
    }

    private Source extensionSupply(Actor actor, String wo) {
        try {
            var response = supply.portfolio(actor, null, List.of(), wo);
            require(response.path("records").isArray(), 502, "RECOVERY_SOURCE", "扩展供料响应不完整");
            var risks = new ArrayList<ObjectNode>();
            for (var row : response.path("records")) {
                var item = store.json.createObjectNode();
                for (String field : List.of("warehouseCode","materialCode","uncoveredQty","blockedQty","unit","frozenLotId","version")) {
                    if (row.has(field)) item.set(field, row.get(field));
                }
                risks.add(item);
            }
            return new Source(risks.isEmpty() ? "NO_VISIBLE_RISK" : "VISIBLE_RISK", risks);
        } catch (ApiFailure ex) {
            return new Source("UNAVAILABLE", List.of());
        }
    }

    private ObjectNode receipt(Actor actor, String wo, UUID runId) {
        // Read the existing command receipt under its original owner and current warehouse grant.
        var run = runs.row(runId, false);
        runs.access(actor, run);
        var execution = ((JsonNode) Objects.requireNonNullElse(run.get("report"), store.json.nullNode())).path("execution");
        require("APPLIED".equals(execution.path("status").asText()) && execution.hasNonNull("targetReservationId"),
                409, "RECOVERY_RECEIPT", "等待保障任务确认换批回执");
        var targetId = UUID.fromString(execution.path("targetReservationId").asText());
        var reservation = supply.reservation(actor, targetId);
        require(wo.equals(reservation.path("requirement").path("woNo").asText()),
                409, "RECOVERY_RECEIPT", "换批回执与所选工单不一致");
        return store.json.createObjectNode().put("runId", runId.toString()).put("reservation", targetId.toString())
                .put("status", reservation.path("status").asText()).put("quantity", execution.path("quantity").asText())
                .put("material", reservation.path("requirement").path("materialCode").asText());
    }

    private Stage stage(JsonNode op, boolean last, List<Window> staff, Map<String, JsonNode> machines, Map<String, JsonNode> tools) {
        int sequence = op.path("opSeq").asInt();
        String name = op.path("opName").asText("工序 " + sequence);
        String status = op.path("status").asText();
        String equipment = code(op, "equipmentCode");
        String tooling = code(op, "toolingCode");
        String blocker = null;
        boolean finished = "已完工".equals(status);
        boolean transfer = finished && !last && !op.path("transferred").asBoolean();
        long minutes = 0;

        if (!finished) {
            int planned = op.path("planQty").asInt(-1);
            int done = op.path("doneQty").asInt(-1);
            if (!Set.of("待开工","加工中","待检验").contains(status)) blocker = "工序处于「" + status + "」，请先完成现场处置。";
            else if (op.path("reworkPending").asInt() > 0 || op.path("ngQty").asInt() > 0) blocker = "存在待处置的不良或返工，需先核实剩余数量。";
            else if (planned <= 0 || done < 0 || done > planned) blocker = "工序计划或报工数量不完整。";
            else if ("待检验".equals(status) && done != planned) blocker = "待检验数量与当前工序计划需人工核对。";
            else if (planned > done) {
                minutes = minutes(op, planned - done);
                if (minutes <= 0) blocker = "缺少可用的标准工时或炉次容量。";
                else if (!op.path("equipmentType").asText("").isBlank() && equipment == null) blocker = "工序尚未登记需要的设备。";
                else if (equipment != null && !machineUsable(machines.get(equipment))) blocker = "当前工序设备不可用。";
                else if (tooling != null && !tools.containsKey(tooling)) blocker = "当前工序工装未登记。";
            }
        }
        return new Stage(sequence, name, minutes, equipment, tooling, blocker, finished, transfer, staff);
    }

    private static boolean machineUsable(JsonNode machine) {
        return machine != null && !Set.of("停用","维修","维护").contains(machine.path("availStatus").asText())
                && !Set.of("校准停用","维修中","维护中").contains(machine.path("runState").asText());
    }

    private long minutes(JsonNode op, int remaining) {
        var standard = decimal(op, "stdHours");
        if (standard == null || standard.signum() <= 0) return -1;
        var unit = op.path("hourUnit").asText();
        if (!Set.of("h/件", "h/批").contains(unit)) return -1;
        var total = standard.multiply(BigDecimal.valueOf("h/件".equals(unit) ? remaining : 1))
                .multiply(BigDecimal.valueOf(60)).setScale(0, RoundingMode.CEILING);
        return total.compareTo(BigDecimal.valueOf(14 * 24 * 60L)) > 0 ? -1 : total.longValueExact();
    }

    private List<Window> staff(JsonNode assignments, String wo, String workshop, int sequence, int remaining, LocalDateTime start) {
        List<Window> windows = new ArrayList<>();
        for (var row : assignments) {
            if (sequence != row.path("opSeq").asInt() || !"已派工".equals(row.path("status").asText())
                    || !wo.equals(row.path("woNo").asText()) || !workshop.equals(row.path("workshop").asText())
                    || row.path("assignQty").asInt(-1) < remaining) continue;
            var from = time(row.path("planStart").asText());
            var to = time(row.path("planEnd").asText());
            if (from != null && to != null && to.isAfter(from) && to.isAfter(start) && !to.isAfter(start.plusDays(14)))
                windows.add(new Window(from, to));
        }
        return List.copyOf(windows);
    }

    private Check checkResources(Actor actor, String wo, Stage stage, Window window, Map<String, JsonNode> tools,
                                 Map<List<String>, Check> checked, Map<String, JsonNode> reservations, int[] count, long deadline,
                                 com.fasterxml.jackson.databind.node.ArrayNode evidence) {
        if (stage.tooling() != null) {
            var tool = tools.get(stage.tooling());
            String valid = tool.path("calValidUntil").asText("");
            if (Set.of("检定中","停用").contains(tool.path("status").asText())
                    || valid.isBlank() || LocalDate.parse(valid).isBefore(window.end().toLocalDate())) {
                return new Check(false, null, "工装状态或检定日期无法覆盖加工区间。");
            }
        }
        Check machine = check(actor, wo, stage.sequence(), "设备", stage.equipment(), window, checked, reservations, count, deadline, evidence);
        return machine.free() ? check(actor, wo, stage.sequence(), "工装", stage.tooling(), window, checked, reservations, count, deadline, evidence) : machine;
    }

    private Check check(Actor actor, String wo, int sequence, String kind, String code, Window window,
                        Map<List<String>, Check> checked, Map<String, JsonNode> reservations,
                        int[] count, long deadline, com.fasterxml.jackson.databind.node.ArrayNode evidence) {
        if (code == null) return new Check(true, null, null);
        var key = List.of(Integer.toString(sequence), kind, code, window.start().toString(), window.end().toString());
        var old = checked.get(key);
        if (old != null) return old;
        if (count[0] >= 24 || System.nanoTime() > deadline)
            return new Check(false, null, "资源核验已达到单次试算上限。");
        count[0]++;
        Check result;
        try {
            var response = course.call(actor, "GET", "/process/occupancy/check-conflict?resourceType=" + course.q(kind)
                    + "&resourceCode=" + course.q(code) + "&startTime=" + course.q(window.start().format(COURSE_TIME))
                    + "&endTime=" + course.q(window.end().format(COURSE_TIME)), null);
            if (response == null || !response.path("conflict").isBoolean())
                result = new Check(false, null, "资源占用记录暂不可核实。");
            else if (response.path("conflict").asBoolean()) {
                var retryAt = time(response.path("endTime").asText());
                var occupiedSince = time(response.path("startTime").asText());
                boolean covers = retryAt != null && occupiedSince != null && !retryAt.isBefore(window.end())
                        && !occupiedSince.isAfter(window.start());
                var source = covers ? reservations.computeIfAbsent("page", k -> {
                    if (System.nanoTime() > deadline) return store.json.nullNode();
                    return Objects.requireNonNullElse(course.call(actor, "GET", "/process/occupancy/page?size=200&page=1", null),
                            store.json.nullNode());
                }) : store.json.nullNode();
                boolean own = false;
                String occupancyNo = response.path("occupancyNo").asText("");
                for (var row : source.path("records")) {
                    if (!occupancyNo.isBlank() && occupancyNo.equals(row.path("occupancyNo").asText())
                            && wo.equals(row.path("woNo").asText()) && sequence == row.path("opSeq").asInt()
                            && code.equals(row.path("resourceCode").asText())
                            && List.of("已登记","使用中").contains(row.path("status").asText())) own = true;
                }
                result = own ? new Check(true, null, "使用本工序已登记的占用窗口。")
                        : new Check(false, retryAt, kind + " " + code + " 有已登记的占用冲突。");
            }
            else result = new Check(true, null, null);
        } catch (CourseClient.CourseFailure ex) {
            result = new Check(false, null, "资源占用记录暂不可核实。");
        }
        evidence.addObject().put("kind", kind).put("code", code).put("start", window.start().toString())
                .put("end", window.end().toString()).put("free", result.free()).put("reason", result.reason());
        checked.put(key, result);
        return result;
    }

    private ObjectNode render(Result result, JsonNode order) {
        ObjectNode row = store.json.valueToTree(result);
        if (result.finish() != null && order.hasNonNull("planEndDate")) {
            var due = LocalDate.parse(order.path("planEndDate").asText());
            row.put("meetsDueDate", !result.finish().toLocalDate().isAfter(due));
        }
        return row;
    }

    private Window window(LocalDateTime from, LocalDateTime to, LocalDateTime start) {
        if (from == null && to == null) return null;
        require(from != null && to != null && to.isAfter(from) && to.isAfter(start) &&
                !to.isAfter(start.plusDays(14)) && !to.isAfter(from.plusDays(7)),
                400, "RECOVERY_TIME", "请填写有效窗口，单个窗口不超过七天，结束时间须在试算起点后十四天内");
        return new Window(from, to);
    }

    private Map<String, JsonNode> indexed(JsonNode records, String field, String workshop) {
        require(records != null && records.isArray(), 502, "RECOVERY_SOURCE", "资源清单不可用");
        Map<String, JsonNode> result = new HashMap<>();
        for (var record : records) {
            if (workshop == null || workshop.equals(record.path("workshop").asText()))
                result.put(record.path(field).asText(), record);
        }
        return result;
    }

    private static String code(JsonNode node, String field) {
        String value = node.path(field).asText("");
        return value.isBlank() ? null : value;
    }
    private static BigDecimal decimal(JsonNode node, String field) {
        try { return new BigDecimal(node.path(field).asText()); }
        catch (NumberFormatException ex) { return null; }
    }
    private static LocalDateTime time(String value) {
        try { return LocalDateTime.parse(value.replace(' ', 'T')); }
        catch (DateTimeException ex) { return null; }
    }
}
