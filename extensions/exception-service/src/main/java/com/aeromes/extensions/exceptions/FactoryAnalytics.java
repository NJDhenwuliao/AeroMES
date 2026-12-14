package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.*;
import java.util.*;

import static com.aeromes.extensions.exceptions.ApiFailure.require;

/** A bounded metric catalog over the caller's course data. Model output never becomes a query string. */
@Service
class FactoryAnalytics {
    private static final int MAX_ROWS = 100_000;
    private static final int GROUP_LIMIT = 20;
    private static final int DETAIL_LIMIT = 8;
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");
    private static final String CODE = "[A-Za-z0-9_-]{1,60}";
    private static final String MONTH = "[0-9]{4}-(0[1-9]|1[0-2])";
    private static final Set<String> DIMENSIONS = Set.of("workshop", "part", "equipment", "month");
    private static final Set<String> METRICS = Set.of("otd", "late_orders", "pass_rate", "first_pass_rate", "reported_qty");
    private static final Set<String> SORTS = Set.of("desc", "asc", "improved", "declined");

    private final Store store;
    private final CourseClient course;

    FactoryAnalytics(Store store, CourseClient course) {
        this.store = store;
        this.course = course;
    }

    record Spec(String metric, List<String> dimensions, YearMonth start, YearMonth end, String sort,
                Map<String, String> filters) {
        boolean delivery() { return metric.equals("otd") || metric.equals("late_orders"); }
        boolean rate() { return !metric.equals("late_orders") && !metric.equals("reported_qty"); }
        boolean compare() { return sort.equals("improved") || sort.equals("declined"); }
    }

    record Work(String number, String workshop, String part) {}
    record Operation(String order, int sequence) {}
    record Key(List<String> values) {}
    record Sample(Work order, String equipment, YearMonth month, long numerator, long denominator, boolean excluded) {}

    static final class Tally {
        long numerator;
        long denominator;
        long excluded;
        final Map<String, Tally> orders = new HashMap<>();

        void add(Sample sample) {
            numerator += sample.numerator();
            denominator += sample.denominator();
            if (sample.excluded()) excluded++;
        }

        void merge(Tally other) {
            numerator += other.numerator;
            denominator += other.denominator;
            excluded += other.excluded;
        }
    }

    static Spec parse(JsonNode input) {
        require(input.isObject() && input.size() == 6, 400, "METRIC_SPEC", "分析参数无效");
        String metric = field(input, "metric", "[a-z_]+");
        String sort = field(input, "sort", "[a-z]+");
        require(METRICS.contains(metric) && SORTS.contains(sort), 400, "METRIC_SPEC", "指标或排序未登记");
        YearMonth start = YearMonth.parse(field(input, "start", MONTH));
        YearMonth end = YearMonth.parse(field(input, "end", MONTH));
        require(!end.isBefore(start) && end.isBefore(start.plusMonths(12)), 400, "METRIC_PERIOD", "请选择十二个月以内的区间");
        var dimensions = new ArrayList<String>();
        JsonNode group = input.path("dimensions");
        require(group.isArray() && group.size() <= 2, 400, "METRIC_DIMENSIONS", "一次最多按两个维度归组");
        for (var dimension : group) {
            String value = dimension.asText();
            require(dimension.isTextual() && DIMENSIONS.contains(value) && !dimensions.contains(value),
                    400, "METRIC_DIMENSIONS", "分组维度无效");
            dimensions.add(value);
        }
        JsonNode filter = input.path("filters");
        require(filter.isObject() && filter.size() <= 3, 400, "METRIC_FILTER", "筛选条件无效");
        Map<String, String> filters = new LinkedHashMap<>();
        filter.fields().forEachRemaining(entry -> {
            String key = entry.getKey();
            require(Set.of("workshop", "part", "equipment").contains(key), 400, "METRIC_FILTER", "筛选维度无效");
            filters.put(key, field(filter, key, key.equals("workshop") ? "[\\p{L}\\p{N} _-]{1,60}" : CODE));
        });
        var spec = new Spec(metric, List.copyOf(dimensions), start, end, sort, Map.copyOf(filters));
        require(!spec.delivery() || !dimensions.contains("equipment") && !filters.containsKey("equipment"),
                400, "METRIC_GRAIN", "交付指标按工单归属，可按月份、车间或零件分析");
        require(!spec.compare() || !start.equals(end) && !dimensions.contains("month"), 400, "METRIC_COMPARE",
                "变化排行需要两个不同月份，月份应作为对照期");
        return spec;
    }

    ObjectNode read(Actor actor, JsonNode input) {
        Spec spec = parse(input);
        require(actor.manager() || actor.has("PLANNER") || actor.has("QC"),
                403, "METRIC_ROLE", "当前岗位没有经营分析权限");
        String workshop = authorizedWorkshop(actor, spec.filters().get("workshop"));
        String scope = workshop == null ? "" : "workshop=" + course.q(workshop);
        LocalDate date = LocalDate.now(BUSINESS_ZONE);
        List<Sample> samples;
        String source;
        if (spec.delivery()) {
            String period = spec.start().atDay(1) + "~" + spec.end().atEndOfMonth();
            var data = course.factoryDelivery(actor, "period=" + course.q(period) + (scope.isEmpty() ? "" : "&" + scope));
            samples = delivery(spec, data, workshop);
            source = "COURSE_OTD";
        } else {
            var data = course.factorySource(actor, scope);
            samples = production(spec, data, workshop);
            source = "COURSE_LIVE";
        }
        var result = aggregate(spec, samples);
        result.put("source", source).put("businessDate", date.toString());
        result.set("spec", input.deepCopy());
        if (workshop != null) result.put("scopeWorkshop", workshop);
        return result;
    }

    private String authorizedWorkshop(Actor actor, String requested) {
        if (!actor.allWorkshops()) {
            String workshop = actor.workshop();
            require(workshop != null && !workshop.isBlank() && !"全厂".equals(workshop), 403,
                    "METRIC_WORKSHOP", "当前账号未绑定车间");
            require(requested == null || workshopMatches(workshop, requested), 403,
                    "METRIC_WORKSHOP", "只能分析授权车间");
            return workshop;
        }
        if (requested == null) return null;
        var names = bounded(course.call(actor, "GET", "/order/work-order/workshop/options", null));
        var matches = new TreeSet<String>();
        for (var row : names) if (row.isTextual() && workshopMatches(row.asText(), requested)) matches.add(row.asText());
        require(matches.size() == 1, 404, "METRIC_WORKSHOP", "未找到唯一车间，请使用完整车间名或编码");
        return matches.first();
    }

    private static boolean workshopMatches(String name, String filter) {
        return name.equalsIgnoreCase(filter) || name.split("\\s+", 2)[0].equalsIgnoreCase(filter);
    }

    static List<Sample> delivery(Spec spec, JsonNode data, String workshop) {
        var orders = bounded(data.path("orders"));
        List<Sample> samples = new ArrayList<>();
        Set<String> encountered = new HashSet<>();
        long onTime = 0;
        for (var row : orders) {
            Work order = work(row);
            require(visible(order, workshop) && encountered.add(order.number()), 502,
                    "METRIC_SOURCE", "交付统计来源范围或工单编号无法核对");
            LocalDate due = LocalDate.parse(row.path("planEndDate").asText());
            String finished = row.path("actualEndDate").asText("");
            boolean onSchedule = !finished.isBlank() && Set.of("已完工", "已关闭").contains(row.path("status").asText())
                    && !LocalDate.parse(finished).isAfter(due);
            if (onSchedule) onTime++;
            if (matches(spec, order, null, YearMonth.from(due))) {
                samples.add(new Sample(order, null, YearMonth.from(due),
                        (spec.metric().equals("otd") == onSchedule) ? 1 : 0, 1, false));
            }
        }
        require(orders.size() == data.path("dueCount").asLong(-1) && onTime == data.path("onTimeCount").asLong(-1),
                502, "METRIC_SOURCE", "交付统计汇总与工单明细无法核对");
        return samples;
    }

    static List<Sample> production(Spec spec, JsonNode source, String workshop) {
        Map<String, Work> orders = new HashMap<>();
        for (var row : bounded(source.path("orders"))) {
            Work order = work(row);
            if (visible(order, workshop)) orders.put(order.number(), order);
        }
        boolean useEquipment = spec.dimensions().contains("equipment") || spec.filters().containsKey("equipment");
        Map<Operation, String> equipment = new HashMap<>();
        if (useEquipment) {
            for (var row : bounded(source.path("operations"))) {
                String wo = row.path("woNo").asText();
                String code = row.path("equipmentCode").asText("");
                if (orders.containsKey(wo) && !code.isBlank()) {
                    equipment.put(new Operation(wo, row.path("opSeq").asInt()), code);
                }
            }
        }
        boolean reports = spec.metric().equals("reported_qty");
        boolean first = spec.metric().equals("first_pass_rate");
        Set<String> seen = new HashSet<>();
        List<Sample> samples = new ArrayList<>();
        for (var row : bounded(source.path(reports ? "reports" : "inspections"))) {
            Work order = orders.get(row.path("woNo").asText());
            if (order == null || (reports && row.path("revoked").asBoolean()) || (first && row.path("reinspection").asBoolean())) continue;
            String date = row.path(reports ? "reportTime" : "inspectTime").asText("");
            if (date.length() < 10) continue;
            YearMonth month = YearMonth.from(LocalDate.parse(date.substring(0, 10)));
            String machine = equipment.get(new Operation(order.number(), row.path("opSeq").asInt()));
            if (!matches(spec, order, machine, month)) continue;
            String id = row.path(reports ? "reportNo" : "inspectNo").asText();
            require(!id.isBlank() && seen.add(id), 502, "METRIC_SOURCE", "报工或检验编号缺失或重复");
            if (reports) {
                long quantity = row.path("reportQty").asLong(-1);
                samples.add(new Sample(order, machine, month, Math.max(0, quantity), quantity < 0 ? 0 : 1, quantity < 0));
            } else {
                long quantity = row.path("inspectedQty").asLong(-1);
                long rejected = row.path("ngQty").asLong(-1);
                boolean valid = quantity > 0 && rejected >= 0 && rejected <= quantity;
                samples.add(new Sample(order, machine, month, valid ? quantity - rejected : 0,
                        valid ? quantity : 0, !valid));
            }
        }
        return samples;
    }

    ObjectNode aggregate(Spec spec, List<Sample> samples) {
        Map<Key, NavigableMap<YearMonth, Tally>> groups = new HashMap<>();
        NavigableMap<YearMonth, Tally> totals = new TreeMap<>();
        for (Sample sample : samples) {
            totals.computeIfAbsent(sample.month(), ignored -> new Tally()).add(sample);
            Key key = new Key(spec.dimensions().stream().map(dimension -> dimension(dimension, sample)).toList());
            Tally group = groups.computeIfAbsent(key, ignored -> new TreeMap<>())
                    .computeIfAbsent(sample.month(), ignored -> new Tally());
            group.add(sample);
            group.orders.computeIfAbsent(sample.order().number(), ignored -> new Tally()).add(sample);
        }
        Comparator<BigDecimal> order = spec.sort().equals("asc") || spec.sort().equals("declined")
                ? Comparator.naturalOrder() : Comparator.reverseOrder();
        Comparator<Map.Entry<Key, NavigableMap<YearMonth, Tally>>> rank =
                Comparator.comparing(entry -> rankValue(spec, entry.getValue()), Comparator.nullsLast(order));
        var ordered = groups.entrySet().stream().sorted(rank.thenComparing(entry -> entry.getKey().values().toString())).toList();
        var result = store.json.createObjectNode();
        result.put("groupCount", groups.size()).put("truncated", groups.size() > GROUP_LIMIT);
        var records = result.putArray("groups");
        for (var entry : ordered.stream().limit(GROUP_LIMIT).toList()) {
            var row = records.addObject();
            var dimensions = row.putObject("dimensions");
            for (int i = 0; i < spec.dimensions().size(); i++) dimensions.put(spec.dimensions().get(i), entry.getKey().values().get(i));
            row.set("total", measure(spec, combine(entry.getValue().values())));
            row.set("periods", spec.dimensions().contains("month")
                    ? periods(spec, entry.getValue(), true) : periods(spec, entry.getValue(), false));
            var change = spec.dimensions().contains("month") ? null : delta(spec, entry.getValue());
            if (change != null) row.put("delta", change);
            var contributors = new HashMap<String, Tally>();
            for (var bucket : entry.getValue().values()) {
                bucket.orders.forEach((wo, tally) -> contributors.computeIfAbsent(wo, ignored -> new Tally()).merge(tally));
            }
            var details = row.putArray("orders");
            row.put("orderCount", contributors.size()).put("ordersTruncated", contributors.size() > DETAIL_LIMIT);
            contributors.entrySet().stream().sorted(Comparator.<Map.Entry<String, Tally>>comparingLong(
                    e -> spec.metric().equals("reported_qty") || spec.metric().equals("late_orders")
                            ? -e.getValue().numerator : -(e.getValue().denominator - e.getValue().numerator))
                    .thenComparing(Map.Entry::getKey)).limit(DETAIL_LIMIT).forEach(entryDetail -> {
                var detail = measure(spec, entryDetail.getValue());
                detail.put("woNo", entryDetail.getKey());
                if (!spec.start().equals(spec.end()) && !spec.dimensions().contains("month")) {
                    var breakdown = detail.putArray("periods");
                    entry.getValue().forEach((month, bucket) -> {
                        var contribution = bucket.orders.get(entryDetail.getKey());
                        if (contribution != null) breakdown.add(measure(spec, contribution).put("month", month.toString()));
                    });
                }
                details.add(detail);
            });
        }
        result.set("total", measure(spec, combine(totals.values())));
        result.set("periods", periods(spec, totals, false));
        var change = delta(spec, totals);
        if (change != null) result.put("delta", change);
        return result;
    }

    private JsonNode periods(Spec spec, Map<YearMonth, Tally> values, boolean onlyObserved) {
        var rows = store.json.createArrayNode();
        for (var month = spec.start(); !month.isAfter(spec.end()); month = month.plusMonths(1)) {
            if (!onlyObserved || values.containsKey(month))
                rows.add(measure(spec, values.getOrDefault(month, new Tally())).put("month", month.toString()));
        }
        return rows;
    }

    private ObjectNode measure(Spec spec, Tally tally) {
        var result = store.json.createObjectNode();
        result.put("numerator", tally.numerator).put("denominator", tally.denominator).put("excluded", tally.excluded);
        var value = value(spec, tally);
        if (value == null) result.putNull("value");
        else result.put("value", value);
        return result;
    }

    private static Tally combine(Collection<Tally> values) {
        var tally = new Tally();
        values.forEach(tally::merge);
        return tally;
    }

    static BigDecimal value(Spec spec, Tally tally) {
        if (!spec.rate()) return BigDecimal.valueOf(tally.numerator);
        if (tally.denominator == 0) return null;
        return BigDecimal.valueOf(tally.numerator).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(tally.denominator), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal rankValue(Spec spec, NavigableMap<YearMonth, Tally> values) {
        return spec.compare() ? delta(spec, values) : value(spec, combine(values.values()));
    }

    private static BigDecimal delta(Spec spec, Map<YearMonth, Tally> values) {
        if (spec.end().equals(spec.start())) return null;
        var baseline = value(spec, values.getOrDefault(spec.start(), new Tally()));
        var current = value(spec, values.getOrDefault(spec.end(), new Tally()));
        return baseline == null || current == null ? null : current.subtract(baseline);
    }

    private static String dimension(String name, Sample sample) {
        return switch (name) {
            case "workshop" -> sample.order().workshop();
            case "part" -> sample.order().part();
            case "equipment" -> Objects.requireNonNullElse(sample.equipment(), "未登记");
            case "month" -> sample.month().toString();
            default -> throw new IllegalArgumentException("Invalid dimension");
        };
    }

    private static boolean matches(Spec spec, Work order, String equipment, YearMonth month) {
        return !month.isBefore(spec.start()) && !month.isAfter(spec.end()) &&
                (spec.filters().get("part") == null || spec.filters().get("part").equalsIgnoreCase(order.part())) &&
                (spec.filters().get("equipment") == null || spec.filters().get("equipment").equalsIgnoreCase(equipment));
    }

    private static Work work(JsonNode row) {
        String number = row.path("woNo").asText("");
        require(number.matches(CODE), 502, "METRIC_SOURCE", "工单编号无法核对");
        return new Work(number, row.path("workshop").asText("未分配"), row.path("partNo").asText("未登记"));
    }

    private static boolean visible(Work order, String workshop) {
        return workshop == null || workshop.equals(order.workshop());
    }

    private static JsonNode bounded(JsonNode rows) {
        require(rows.isArray() && rows.size() <= MAX_ROWS, 502, "METRIC_SOURCE", "数据来源缺失或超出单轮上限");
        return rows;
    }

    private static String field(JsonNode input, String key, String syntax) {
        JsonNode node = input.path(key);
        require(node.isTextual() && node.asText().matches(syntax), 400, "METRIC_SPEC", "分析参数格式无效");
        return node.asText();
    }
}
