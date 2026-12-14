package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.function.Predicate;

import static com.aeromes.extensions.exceptions.ApiFailure.require;

/** Object-scoped tool gateway. Paths, roles and output fields are owned by the server. */
@Service
class FactoryReads {
    private static final int LIMIT = 12;
    private static final String REPORT_FIELDS = "reportNo woNo opSeq reportQty okQty ngQty reportTime workDate reporter revoked status updatedAt";
    private static final String CODE = "[A-Za-z0-9_-]{1,60}";
    private static final Set<String> ORDER_TOOLS = Set.of("order", "operations", "progress", "reports", "terminal",
            "feeding", "supply_risk", "order_lots", "inspection", "labor", "assignments", "snapshot");
    private static final String ORDER_FIELDS = "woNo partNo workshop routeCode status planQty doneQty unit planStartDate planEndDate actualEndDate currentOpSeq actualProgress riskLevel expediteFlag updatedAt";
    private static final String OP_FIELDS = "woNo opSeq opName status revision planQty doneQty okQty ngQty holdReason equipmentCode toolingCode startTime endTime planHours stdHours hourUnit reworkPending updatedAt";
    private static final String RISK_FIELDS = "id woNo workshop warehouseCode materialCode unit quantity issuedQty readyQty blockedQty heldQty frozenLotId uncoveredQty freeQty poolGapQty poolOrderCount inboundQty lateInboundQty nextExpectedOn quotedDueOn priority version";
    private final Store store;
    private final CourseClient course;
    private final SupplyReadClient supply;
    private final Knowledge knowledge;
    private final FactoryAnalytics analytics;

    FactoryReads(Store store, CourseClient course, SupplyReadClient supply, Knowledge knowledge, FactoryAnalytics analytics) {
        this.store = store;
        this.course = course;
        this.supply = supply;
        this.knowledge = knowledge;
        this.analytics = analytics;
    }

    void validate(String tool, JsonNode args) {
        if (tool.equals("reports") || tool.equals("sync_check")) {
            value(args, "wo", CODE);
            var allowed = tool.equals("reports") ? Set.of("wo", "opSeq", "date", "shift", "page") : Set.of("wo", "opSeq");
            args.fieldNames().forEachRemaining(key -> require(allowed.contains(key),400,"TOOL_INPUT","不支持的查询条件"));
            if (args.has("opSeq") || tool.equals("sync_check")) integer(args, "opSeq", 1, 9999);
            if (args.has("page")) integer(args, "page", 1, 400);
            if (args.has("shift")) value(args, "shift", "白班|夜班|中班|早班|晚班");
            if (args.has("date")) {
                value(args, "date", "[0-9]{4}-[0-9]{2}-[0-9]{2}");
                try { LocalDate.parse(args.path("date").asText()); }
                catch (DateTimeException e) { throw new ApiFailure(400,"TOOL_INPUT","报工日期无效"); }
            }
            return;
        }
        if (ORDER_TOOLS.contains(tool)) {
            keys(args, "wo");
            value(args, "wo", CODE);
            return;
        }
        switch (tool) {
            case "analytics" -> FactoryAnalytics.parse(args);
            case "find_order", "part", "bom", "route" -> {
                keys(args, "code");
                value(args, "code", CODE);
            }
            case "find_lot" -> {
                keys(args, "code");
                value(args, "code", "[\\p{L}\\p{N}_. /-]{1,100}");
            }
            case "lot", "lot_impact" -> {
                if (tool.equals("lot_impact") && args.has("page")) {
                    keys(args, "id", "page");
                    integer(args, "page", 1, 50);
                } else keys(args, "id");
                value(args, "id", "[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}");
            }
            case "resource" -> {
                if (args.has("wo")) {
                    keys(args, "code", "kind", "start", "end", "wo");
                    value(args, "wo", CODE);
                } else keys(args, "code", "kind", "start", "end");
                value(args, "code", CODE);
                value(args, "kind", "设备|工装");
                var start = timestamp(args, "start");
                var end = timestamp(args, "end");
                require(end.isAfter(start) && !end.isAfter(start.plusDays(7)), 400, "TIME_RANGE", "资源时段必须有序且不超过七天");
            }
            case "otd", "quality", "exports", "alerts" -> {
                keys(args, "month");
                value(args, "month", "[0-9]{4}-(0[1-9]|1[0-2])");
            }
            case "portfolio" -> keys(args);
            case "knowledge" -> {
                keys(args, "query", "model", "embedding", "terms");
                require(args.path("query").isTextual() && args.path("query").asText().length() <= 500,
                        400, "TOOL_INPUT", "规程查询无效");
            }
            default -> throw new ApiFailure(400, "TOOL_UNKNOWN", "不支持该业务查询");
        }
    }

    private void integer(JsonNode args, String field, int low, int high) {
        var value = args.path(field);
        require(value.isIntegralNumber() && value.canConvertToInt() && value.asInt() >= low && value.asInt() <= high,
                400, "TOOL_INPUT", "查询数字超出范围");
    }

    ObjectNode read(Actor actor, String tool, JsonNode args) {
        var evidence = store.json.createObjectNode();
        evidence.put("tool", tool);
        evidence.put("status", "ok");
        evidence.set("arguments", tool.equals("knowledge")
                ? store.json.createObjectNode() : args);
        try {
            evidence.set("data", execute(actor, tool, args, evidence));
        } catch (CourseClient.CourseFailure failure) {
            evidence.put("status", failure.code == 1002 || failure.code == 1003 ? "restricted" : failure.code == 1004 ? "missing" : "unavailable");
        } catch (ApiFailure failure) {
            if (tool.equals("analytics") && failure.code.startsWith("METRIC_"))
                evidence.put("message", failure.getMessage());
            evidence.put("status", switch (failure.status) {
                case 401,403 -> "restricted";
                case 404 -> "missing";
                default -> "unavailable";
            });
        }
        evidence.put("readAt", Instant.now().toString());
        return evidence;
    }

    private JsonNode execute(Actor a, String tool, JsonNode args, ObjectNode e) {
        String wo = args.path("wo").asText();
        String code = args.path("code").asText();
        String month = args.path("month").asText();
        String filter = "?woNo=" + course.q(wo) + "&page=1&size=" + LIMIT;
        if (ORDER_TOOLS.contains(tool) && !Set.of("order", "terminal").contains(tool)) requireOrderScope(a, wo, tool);
        return switch (tool) {
            case "analytics" -> analytics.read(a, args);
            case "find_order" -> {
                nonPersonal(a);
                yield page(get(a, "/order/work-order/page?size=15&page=1&keyword=" + course.q(code) + workshopQuery(a)),
                        r -> inWorkshop(a, r), "woNo partNo workshop status", 8);
            }
            case "order" -> pick(requireOrderScope(a, wo, tool), ORDER_FIELDS);
            // The course endpoint can initialize its execution projection on first access.
            case "operations" -> list(course.operations(a, wo), OP_FIELDS, LIMIT);
            case "progress" -> list(get(a, "/order/work-order/" + course.q(wo) + "/operation"), OP_FIELDS, LIMIT);
            case "reports" -> reports(a, wo, args, filter);
            case "sync_check" -> syncCheck(a, wo, args.path("opSeq").asInt());
            case "terminal" -> terminal(a, wo);
            case "feeding" -> feeding(a, wo);
            case "supply_risk", "portfolio" ->
                portfolio(a, tool.equals("portfolio") ? null : wo, e);
            case "order_lots" -> orderLots(a, wo, e);
            case "find_lot" -> {
                nonPersonal(a);
                var matches = supply.findFactoryLots(a, code);
                markWarehouses(e, matches.path("records"));
                yield page(matches, r -> true, "id supplierLot warehouseCode materialCode frozen", 8);
            }
            case "lot" -> lot(a, UUID.fromString(args.path("id").asText()), e);
            case "lot_impact" -> lotImpact(a, args, e);
            case "labor" -> page(get(a, "/labor/record/page" + filter), r -> inWorkshop(a, r)
                    && (!personal(a) || a.empNo().equals(r.path("empNo").asText())),
                    "laborNo sourceReport woNo opSeq workDate validHours status updatedAt", LIMIT);
            case "assignments" -> page(get(a, "/labor/assignment/page" + filter), r -> inWorkshop(a, r)
                    && (!personal(a) || a.empNo().equals(r.path("empNo").asText())),
                    "woNo opSeq planStart planEnd assignQty plannedHours shift status", LIMIT);
            case "inspection" -> page(get(a, "/process/inspection/page" + filter), r -> inWorkshop(a, r),
                    "inspectNo woNo opSeq reportNo inspectType result inspectedQty ngQty reinspection inspectTime disposition", LIMIT);
            case "snapshot" -> pick(get(a, "/order/work-order/" + course.q(wo) + "/snapshot"),
                    "part_version route_version created_at partVersion routeVersion createdAt");
            case "part" -> {
                nonPersonal(a);
                yield pick(get(a, "/order/part/" + course.q(code)),
                        "partNo partName categoryCode drawingNo versionNo material quotaKg routeCode effectiveDate status");
            }
            case "bom" -> {
                nonPersonal(a);
                var result = list(get(a, "/order/part/" + course.q(code) + "/bom"),
                        "partNo materialCode materialName perQty unit lossRate materialType", LIMIT);
                result.put("basis", "CURRENT_MASTER");
                yield result;
            }
            case "route" -> {
                nonPersonal(a);
                var route = pick(get(a, "/order/route/" + course.q(code)), "routeCode routeName revision versionNo status effectiveDate");
                route.set("operations", list(get(a, "/order/route/" + course.q(code) + "/operation"),
                        "opSeq opCode opName workCenter equipmentType stdHours hourUnit keyOp", LIMIT));
                yield route;
            }
            case "resource" -> resource(a, args);
            case "otd" -> {
                nonPersonal(a);
                var upstream = get(a, "/board/quality/otd?period=" + month + workshopQuery(a));
                var result = pick(upstream, "dueCount onTimeCount otdRate target");
                var orders = upstream.path("orders");
                require(orders.isArray(), 502, "EVIDENCE_FORMAT", "准时交付工单列表不可用");
                var groups = new TreeMap<String, int[]>();
                for (var order : orders) {
                    require(inWorkshop(a, order), 403, "OTD_SCOPE", "统计范围超出授权车间");
                    var counts = groups.computeIfAbsent(order.path("workshop").asText("未分配"), key -> new int[2]);
                    counts[0]++;
                    String end = order.path("actualEndDate").asText("");
                    String due = order.path("planEndDate").asText("");
                    if (!end.isBlank() && !due.isBlank() && end.compareTo(due) <= 0 &&
                            Set.of("已完工", "已关闭").contains(order.path("status").asText())) counts[1]++;
                }
                require(orders.size() == upstream.path("dueCount").asInt(-1) &&
                        groups.values().stream().mapToInt(counts -> counts[1]).sum() == upstream.path("onTimeCount").asInt(-1),
                        502, "OTD_SCOPE", "指标与工单口径无法核对");
                var byWorkshop = result.putArray("byWorkshop");
                for (var entry : groups.entrySet()) {
                    int[] counts = entry.getValue();
                    var group = byWorkshop.addObject();
                    group.put("workshop", entry.getKey()).put("dueCount", counts[0]).put("onTimeCount", counts[1]);
                    group.put("otdRate", BigDecimal.valueOf(100L * counts[1])
                            .divide(BigDecimal.valueOf(counts[0]), 2, java.math.RoundingMode.HALF_UP));
                }
                result.set("orders", list(orders, "woNo workshop planEndDate actualEndDate status", LIMIT));
                result.put("period", month);
                yield result;
            }
            case "quality" -> {
                nonPersonal(a);
                yield page(get(a, "/board/quality/page?size=12&page=1&statPeriod=" + month + workshopQuery(a)),
                        r -> inWorkshop(a, r), "statNo statPeriod workshop inQty okQty firstInputQty firstOkQty passRate firstPassRate status updatedAt", LIMIT);
            }
            case "exports" -> boardList(a, "/board/report/instance/page?size=30&page=1", month,
                    "genTime", "instanceNo tplCode workshop statRange genTime status fileFormat");
            case "alerts" -> boardList(a, "/board/alert/page?size=30&page=1", month,
                    "scanTime", "alertNo woNo workshop alertLevel status scanTime planEnd forecastEnd delayDays forecastBasis causeCategory");
            case "knowledge" -> {
                var upstream = store.json.valueToTree(knowledge.search(a, null, args));
                var result = pick(upstream, "catalogRevision retrievedAt");
                var snippets = list(upstream.path("results"),
                        "citationId revisionId code title label section content effectiveFrom effectiveUntil", 4);
                result.set("records", snippets.path("records"));
                result.set("truncated", snippets.path("truncated"));
                yield result;
            }
            default -> throw new IllegalArgumentException("Unknown tool");
        };
    }

    private ObjectNode reports(Actor actor, String wo, JsonNode args, String defaultFilter) {
        String path = "/process/report/page";
        Predicate<JsonNode> visible = row -> inWorkshop(actor, row)
                && (!personal(actor) || actor.empNo().equals(row.path("empNo").asText()));
        if (args.size() == 1) return page(get(actor, path + defaultFilter), visible, REPORT_FIELDS, LIMIT);
        var source = course.page(actor, path + "?woNo=" + course.q(wo));
        String shift = args.path("shift").asText();
        Map<String, Set<String>> shifts = new HashMap<>();
        if (!shift.isEmpty()) {
            for (var row : course.labor(actor, wo)) {
                if (!visible.test(row) || !row.hasNonNull("sourceReport") || row.path("shift").asText().isBlank()
                        || "已作废".equals(row.path("status").asText()) || "已驳回".equals(row.path("status").asText())) continue;
                shifts.computeIfAbsent(row.path("sourceReport").asText(), key -> new HashSet<>()).add(row.path("shift").asText());
            }
        }
        var matches = new ArrayList<JsonNode>();
        int unknownShift = 0;
        for (var row : source) {
            if (!visible.test(row)) continue;
            if (args.has("opSeq") && row.path("opSeq").asInt() != args.path("opSeq").asInt()) continue;
            if (args.has("date")) {
                String day = row.path("workDate").asText("");
                if (day.isEmpty()) day = row.path("reportTime").asText("");
                if (!day.startsWith(args.path("date").asText())) continue;
            }
            var recordedShifts = shifts.getOrDefault(row.path("reportNo").asText(), Set.of());
            if (!shift.isEmpty() && recordedShifts.size() != 1) { unknownShift++; continue; }
            if (!shift.isEmpty() && !recordedShifts.contains(shift)) continue;
            var result = pick(row, REPORT_FIELDS);
            if (!shift.isEmpty()) result.put("shift", shift);
            matches.add(result);
        }
        return paged(matches, args.path("page").asInt(1)).put("unknownShift", unknownShift);
    }

    private ObjectNode syncCheck(Actor actor, String wo, int sequence) {
        requireOrderScope(actor, wo, "sync_check");
        var current = course.operations(actor, wo);
        var projected = get(actor, "/order/work-order/" + course.q(wo) + "/operation");
        var result = store.json.createObjectNode().put("woNo", wo).put("opSeq", sequence);
        for (var row : current) if (row.path("opSeq").asInt() == sequence && row.path("revision").isIntegralNumber())
            result.set("executionRevision", row.path("revision"));
        for (var row : projected) if (row.path("opSeq").asInt() == sequence && row.path("revision").isIntegralNumber())
            result.set("projectionRevision", row.path("revision"));
        var latest = store.db.query("""
                select status,progress_state,linkage_checked_at from terminal_command
                where wo_no=? and op_seq=? and (? or workshop=?)
                order by received_at desc,id desc limit 1
                """, store::row, wo, sequence, actor.allWorkshops(), actor.workshop());
        if (!latest.isEmpty()) result.set("terminal", store.json.valueToTree(store.camel(latest.get(0))));
        return result;
    }

    private ObjectNode lotImpact(Actor actor, JsonNode args, ObjectNode evidence) {
        nonPersonal(actor);
        var impact = supply.factoryLotImpact(actor, UUID.fromString(args.path("id").asText()));
        evidence.putArray("warehouses").add(impact.path("warehouseCode").asText());
        var matches = new LinkedHashMap<String, ObjectNode>();
        var linked = impact.path("records");
        require(linked.isArray(),502,"EVIDENCE_FORMAT","批次影响明细不可用");
        Map<String, JsonNode> orders = new HashMap<>();
        Set<String> startedOperations = new HashSet<>();
        if (!linked.isEmpty()) {
            var snapshot = course.factorySource(actor, actor.allWorkshops() ? "" : "workshop=" + course.q(scopedWorkshop(actor)));
            require(snapshot.path("orders").isArray() && snapshot.path("operations").isArray(),
                    502,"EVIDENCE_FORMAT","工单与工序快照不可用");
            for (var row : snapshot.path("orders")) if (inWorkshop(actor, row)) orders.put(row.path("woNo").asText(), row);
            for (var row : snapshot.path("operations")) if (row.hasNonNull("startTime") || row.path("doneQty").asInt() > 0)
                startedOperations.add(row.path("woNo").asText());
        }
        for (var row : linked) {
            if (!inWorkshop(actor, row)) continue;
            var no = row.path("woNo").asText();
            var item = matches.computeIfAbsent(no, key -> store.json.createObjectNode().put("woNo", key));
            for (String field : List.of("issuedQty", "remainingQty"))
                item.put(field, item.path(field).decimalValue().add(new BigDecimal(row.path(field).asText())));
            var order = orders.get(no);
            if (order != null && row.path("workshop").asText().equals(order.path("workshop").asText()))
                item.set("status", order.path("status"));
        }
        int started = 0, notStarted = 0, unknown = 0;
        for (var item : matches.values()) {
            String status = item.path("status").asText();
            if ((!status.isEmpty() && startedOperations.contains(item.path("woNo").asText())) || Set.of("投产中","已完工").contains(status)) {
                started++; item.put("startState", "STARTED");
            } else if (Set.of("已下达","草稿","待审核","已审核").contains(status)) {
                notStarted++; item.put("startState", "NOT_STARTED");
            } else {
                unknown++; item.put("startState", "UNKNOWN");
            }
        }
        return paged(new ArrayList<>(matches.values()), args.path("page").asInt(1)).put("started", started)
                .put("notStarted", notStarted).put("unknown", unknown).put("supplierLot", impact.path("supplierLot").asText())
                .put("frozen", impact.path("frozen").asBoolean());
    }

    private ObjectNode paged(List<JsonNode> rows, int page) {
        int offset = Math.min(rows.size(), (page - 1) * LIMIT);
        int end = Math.min(rows.size(), offset + LIMIT);
        var result = store.json.createObjectNode().put("page", page).put("total", rows.size())
                .put("truncated", offset > 0 || end < rows.size());
        if (end < rows.size()) result.put("nextPage", page + 1);
        result.set("records", store.json.valueToTree(rows.subList(offset, end)));
        return result;
    }

    private ObjectNode terminal(Actor a, String wo) {
        require(a.manager() || a.has("OPERATOR"), 403, "ROLE_DENIED", "当前角色无法查询报工异常");
        var params = new ArrayList<Object>();
        params.add(wo);
        String scope = "true";
        if (!a.manager()) {
            scope = "c.owner_id=?";
            params.add(a.id());
        } else if (!a.allWorkshops()) {
            scope = "c.workshop=?";
            params.add(scopedWorkshop(a));
        }
        var rows = store.db.query("""
                select c.id,c.wo_no,c.op_seq,c.status,c.uncertain,c.labor_state,c.progress_state,
                c.receipt->>'reportNo' as report_no,c.linkage_checked_at,c.updated_at,c.version,
                e.kind as exception_kind,e.status as exception_status
                from terminal_command c left join exception_case e on e.command_id=c.id
                where c.wo_no=? and
                """ + scope + " order by c.received_at desc limit 13", store::row, params.toArray());
        return list(store.json.valueToTree(rows.stream().map(store::camel).toList()),
                "id woNo opSeq status uncertain reportNo laborState progressState linkageCheckedAt updatedAt version exceptionKind exceptionStatus", LIMIT);
    }

    private ObjectNode feeding(Actor a, String wo) {
        var all = get(a, "/material/feeding/" + course.q(wo));
        var result = list(all, "woNo materialCode quotaQty issuedQty", LIMIT);
        var records = (ArrayNode) result.path("records");
        for (var record : records) {
            if (record.path("quotaQty").isNumber() && record.path("issuedQty").isNumber()) {
                ((ObjectNode) record).put("remainingQty", record.path("quotaQty").decimalValue()
                        .subtract(record.path("issuedQty").decimalValue()).max(BigDecimal.ZERO));
            }
        }
        result.put("inventoryAuthority", "COURSE");
        return result;
    }

    private ObjectNode portfolio(Actor a, String wo, ObjectNode evidence) {
        nonPersonal(a);
        var result = supply.portfolio(a, null, List.of(), wo);
        var rows = result.path("records");
        markWarehouses(evidence, rows);
        var view = list(rows, RISK_FIELDS, LIMIT);
        view.put("truncated", view.path("truncated").asBoolean() || result.path("truncated").asBoolean());
        view.put("inventoryAuthority", "EXTENSION_ONLY");
        view.set("asOf", result.path("asOf"));
        view.set("ruleVersion", result.path("ruleVersion"));
        return view;
    }

    private ObjectNode orderLots(Actor a, String wo, ObjectNode evidence) {
        nonPersonal(a);
        var rows = supply.factoryOrderLots(a, wo);
        markWarehouses(evidence, rows);
        var result = list(rows, "woNo materialCode warehouseCode reservationId status quantity issuedQty releasedQty lotId supplierLot frozen expiresOn unit", LIMIT);
        result.put("inventoryAuthority", "EXTENSION_ONLY");
        return result;
    }

    private ObjectNode lot(Actor a, UUID id, ObjectNode evidence) {
        nonPersonal(a);
        var trace = supply.factoryLot(a, id);
        evidence.putArray("warehouses").add(trace.path("warehouseCode").asText());
        var result = pick(trace, "id warehouseCode supplierLot materialCode unit frozen expiresOn inspectedAt receivedAt version");
        result.set("balances", list(trace.path("balances"), "qualityState onHandQty reservedQty version", 6));
        var reservations = trace.path("affectedReservations");
        var issues = trace.path("issues");
        result.set("reservations", scopedLotRows(a, reservations, "reservationId woNo status materialCode quantity issuedQty releasedQty remainingQty"));
        result.set("issues", scopedLotRows(a, issues, "issueId woNo quantity createdAt"));
        result.put("inventoryAuthority", "EXTENSION_ONLY");
        return result;
    }

    private ObjectNode scopedLotRows(Actor a, JsonNode rows, String fields) {
        var visible = store.json.createArrayNode();
        rows.forEach(row -> { if (inWorkshop(a, row)) visible.add(row); });
        var data = list(visible, fields, LIMIT);
        data.put("truncated", data.path("truncated").asBoolean() || rows.size() > LIMIT);
        return data;
    }

    private ObjectNode resource(Actor a, JsonNode args) {
        require(a.manager(), 403, "ROLE_DENIED", "当前角色无法查询设备与工装");
        String code = args.path("code").asText();
        String kind = args.path("kind").asText();
        if (kind.equals("设备")) {
            var equipment = get(a, "/process/equipment/options");
            boolean visible = false;
            for (var row : equipment) {
                if (code.equals(row.path("equipmentCode").asText()) && inWorkshop(a, row)) visible = true;
            }
            require(visible, 404, "RESOURCE_UNAVAILABLE", "未找到范围内设备");
        } else if (args.has("wo")) {
            String wo = args.path("wo").asText();
            requireOrderScope(a, wo, "operations");
            var operations = course.operations(a, wo);
            boolean linked = false;
            for (var row : operations) if (code.equals(row.path("toolingCode").asText())) linked = true;
            require(linked, 403, "RESOURCE_SCOPE", "工装须从本车间工单定位");
        } else {
            require(a.allWorkshops(), 403, "RESOURCE_SCOPE", "工装须从本车间工单定位");
            boolean found = false;
            for (var row : get(a, "/process/tooling/options")) if (code.equals(row.path("toolingCode").asText())) found = true;
            require(found, 404, "RESOURCE_UNAVAILABLE", "未找到工装");
        }
        // Course conflict responses can refer to another workshop. Return only the conflict flag.
        var result = pick(get(a, "/process/occupancy/check-conflict?resourceType=" + course.q(kind)
                + "&resourceCode=" + course.q(code) + "&startTime=" + course.q(args.path("start").asText())
                + "&endTime=" + course.q(args.path("end").asText())), "conflict");
        result.put("resourceCode", code);
        result.put("resourceType", kind);
        result.set("start", args.path("start"));
        result.set("end", args.path("end"));
        return result;
    }

    private ObjectNode boardList(Actor a, String path, String month, String date, String fields) {
        nonPersonal(a);
        return page(get(a, path), r -> inWorkshop(a, r) && r.path(date).asText().startsWith(month), fields, LIMIT);
    }

    private JsonNode requireOrderScope(Actor a, String wo, String tool) {
        var order = course.order(a, wo);
        require(order != null && wo.equals(order.path("woNo").asText()), 404, "ORDER_MISSING", "未找到工单");
        require(inWorkshop(a, order), 403, "SCOPE_DENIED", "工单不在授权车间");
        if (personal(a) && !Set.of("reports", "labor", "assignments").contains(tool)) {
            throw new ApiFailure(403, "PERSONAL_ONLY", "操作工可查看本人的报工、派工和工时记录");
        }
        return order;
    }

    private boolean personal(Actor a) {
        return !a.manager() && a.has("OPERATOR");
    }

    private void nonPersonal(Actor a) {
        require(!personal(a), 403, "PERSONAL_ONLY", "操作工可查看本人的报工、派工和工时记录");
    }

    private String scopedWorkshop(Actor a) {
        require(a.workshop() != null && !a.workshop().isBlank() && !"全厂".equals(a.workshop()), 403, "WORKSHOP_REQUIRED", "未授权具体车间");
        return a.workshop();
    }

    private boolean inWorkshop(Actor a, JsonNode row) {
        return a.allWorkshops() || scopedWorkshop(a).equals(row.path("workshop").asText());
    }

    private String workshopQuery(Actor a) {
        return a.allWorkshops() ? "" : "&workshop=" + course.q(scopedWorkshop(a));
    }

    private void markWarehouses(ObjectNode out, JsonNode rows) {
        var codes = new TreeSet<String>();
        rows.forEach(r -> { if (r.hasNonNull("warehouseCode")) codes.add(r.path("warehouseCode").asText()); });
        if (!codes.isEmpty()) out.set("warehouses", store.json.valueToTree(codes));
    }

    private JsonNode get(Actor a, String path) { return course.call(a, "GET", path, null); }

    private ObjectNode pick(JsonNode from, String fields) {
        require(from != null && from.isObject(), 502, "EVIDENCE_FORMAT", "业务凭证格式无效");
        var result = store.json.createObjectNode();
        for (String field : fields.split(" ")) if (from.has(field)) result.set(field, from.get(field));
        return result;
    }

    private ObjectNode list(JsonNode source, String fields, int limit) {
        require(source.isArray(), 502, "EVIDENCE_FORMAT", "业务明细格式无效");
        var result = store.json.createObjectNode();
        var records = result.putArray("records");
        for (int i=0; i<Math.min(limit, source.size()); i++) records.add(pick(source.get(i), fields));
        result.put("truncated", source.size() > limit);
        return result;
    }

    private ObjectNode page(JsonNode upstream, Predicate<JsonNode> visible, String fields, int limit) {
        require(upstream != null && upstream.path("records").isArray(), 502, "EVIDENCE_FORMAT", "分页凭证格式无效");
        var raw = upstream.path("records");
        var allowed = store.json.createArrayNode();
        raw.forEach(row -> { if (visible.test(row)) allowed.add(row); });
        var result = list(allowed, fields, limit);
        result.put("truncated", result.path("truncated").asBoolean() || upstream.path("total").asLong() > raw.size()
                || upstream.path("truncated").asBoolean());
        return result;
    }

    private void keys(JsonNode args, String... names) {
        require(args.isObject() && args.size() == names.length && Arrays.stream(names).allMatch(args::has),
                400, "TOOL_INPUT", "工具参数无效");
    }

    private String value(JsonNode args, String name, String pattern) {
        var value = args.path(name);
        require(value.isTextual() && value.asText().matches(pattern), 400, "TOOL_INPUT", "工具参数格式无效");
        return value.asText();
    }

    private LocalDateTime timestamp(JsonNode args, String name) {
        try { return LocalDateTime.parse(value(args, name, "[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}").replace(' ', 'T')); }
        catch (java.time.DateTimeException ex) { throw new ApiFailure(400, "TIME_RANGE", "时间无效"); }
    }
}
