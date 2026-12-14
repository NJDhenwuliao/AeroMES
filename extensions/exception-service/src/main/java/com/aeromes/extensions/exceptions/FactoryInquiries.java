package com.aeromes.extensions.exceptions;

import com.auth0.jwt.JWT;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;

import static com.aeromes.extensions.exceptions.ApiFailure.require;

@Service
public class FactoryInquiries {
    private static final int MAX_TOOLS = 16;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> ROLES = Set.of("ADMIN", "SUPERVISOR", "PLANNER", "WAREHOUSE", "TEAM_LEADER", "OPERATOR", "QC");

    record Create(@NotNull UUID requestId, @NotNull UUID conversationId, @NotBlank @Size(max=1000) String question,
                  @Pattern(regexp="[A-Za-z0-9_-]{1,60}") String workOrder, UUID lotId) {}
    private record Grant(Actor actor, String key, Instant deadline) {}

    private final Store store;
    private final FactoryReads reads;
    private final SupplyReadClient supply;
    private final Knowledge knowledge;
    private final Migration migration;
    private final URI orchestrator;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final ConcurrentMap<UUID, Grant> grants = new ConcurrentHashMap<>();
    private final ThreadPoolExecutor workers = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(4), task -> {
                var thread = new Thread(task, "factory-inquiry");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.AbortPolicy());

    public FactoryInquiries(Store store, FactoryReads reads, SupplyReadClient supply, Knowledge knowledge,
                            Migration migration, @Value("${ext.agent-url:http://127.0.0.1:8092}") String base) {
        require(base.matches("http://127\\.0\\.0\\.1:[0-9]+"), 500, "CONFIG", "Agent 地址无效");
        this.store = store;
        this.reads = reads;
        this.supply = supply;
        this.knowledge = knowledge;
        this.migration = migration;
        this.orchestrator = URI.create(base + "/factory/run");
    }

    Object start(Actor actor, Create input) {
        authorize(actor);
        require(migration.ready, 503, "STARTING", "扩展库正在启动");
        UUID id = input.requestId();
        String scope = scope(actor);
        String hash = AnalysisService.sha(store.encode(input));
        boolean inserted = Boolean.TRUE.equals(store.tx.execute(tx -> {
            store.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))", Object.class, "factory:id:" + id);
            var old = row(id);
            if (old != null) {
                own(actor, old);
                require(hash.equals(old.get("input_hash")), 409, "REQUEST_CHANGED", "请求编号已使用，请从历史打开原问题");
                return false;
            }
            store.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))", Object.class, "factory:actor:" + actor.id());
            require(store.db.queryForObject("select count(*) from factory_inquiry where actor_id=? and status in ('QUEUED','RUNNING')",
                    Integer.class, actor.id()) == 0, 429, "INQUIRY_BUSY", "已有调查正在运行");
            var context = store.json.createObjectNode();
            context.put("date", LocalDate.now(ZONE).toString());
            if (actor.workshop() != null && !"全厂".equals(actor.workshop())) context.put("workshop", actor.workshop());
            context.put("personal", !actor.manager() && actor.has("OPERATOR"));
                context.put("manager", actor.manager());
            context.put("allWorkshops", actor.allWorkshops());
            if (input.workOrder() != null) context.put("workOrder", input.workOrder());
            if (input.lotId() != null) context.put("lotId", input.lotId().toString());
            store.db.update("""
                    insert into factory_inquiry(id,conversation_id,actor_id,actor_scope,input_hash,question,context,status)
                    values(?,?,?,?,?,?,?::jsonb,'QUEUED')
                    """, id, input.conversationId(), actor.id(), scope, hash, input.question().strip(), store.encode(context));
            return true;
        }));
        if (inserted) {
            try {
                workers.execute(() -> run(actor, id));
            } catch (RejectedExecutionException ex) {
                stop(id);
            }
        }
        return get(actor, id);
    }

    Object history(Actor actor, UUID conversationId) {
        authorize(actor);
        return store.db.query("""
                select id,question,status,created_at from factory_inquiry where actor_id=? and actor_scope=?
                and conversation_id=? order by created_at desc limit 30
                """, store::row, actor.id(), scope(actor), conversationId).stream().map(store::camel).toList();
    }

    Object get(Actor actor, UUID id) {
        authorize(actor);
        var row = row(id);
        own(actor, row);
        var view = new LinkedHashMap<String, Object>();
        for (String key : List.of("id", "question", "status", "created_at", "finished_at")) view.put(key, row.get(key));
        var snapshots = store.db.query("""
                select evidence from factory_evidence where inquiry_id=? and evidence is not null order by step
                """, store::row, id).stream().map(r -> (JsonNode) r.get("evidence")).toList();
        var hidden = new HashSet<String>();
        List<String> warehouses = null;
        var visible = new ArrayList<JsonNode>();
        for (var snapshot : snapshots) {
            var safe = snapshot;
            if (snapshot.path("warehouses").size() > 0) {
                if (warehouses == null) {
                    try { warehouses = supply.warehouses(actor); }
                    catch (ApiFailure ignored) { warehouses = List.of(); }
                }
                for (var code : snapshot.path("warehouses")) {
                    if (!warehouses.contains(code.asText())) hidden.add(snapshot.path("id").asText());
                }
            }
            if (snapshot.path("tool").asText().equals("knowledge") && snapshot.path("status").asText().equals("ok")) {
                try {
                    safe = knowledge.protect(actor, null, safe);
                    var data = (ObjectNode) safe.path("data");
                    var records = data.path("records");
                    // Normalize the early nested evidence shape so already recorded inquiries remain usable.
                    if (records.isObject()) {
                        data.set("truncated", records.path("truncated"));
                        records = records.path("records");
                        data.set("records", records);
                    }
                    if (!records.isArray()) hidden.add(snapshot.path("id").asText());
                    for (var record : records) {
                        if (!record.has("citationId")) hidden.add(snapshot.path("id").asText());
                    }
                }
                catch (ApiFailure ignored) { hidden.add(snapshot.path("id").asText()); }
            }
            if (!hidden.contains(snapshot.path("id").asText())) visible.add(safe);
        }
        view.put("evidence", visible);
        var result = (JsonNode) row.get("result");
        if (result != null) {
            ObjectNode safe = result.deepCopy();
            var ids = store.json.createArrayNode();
            for (var ref : safe.path("evidenceOrder")) {
                if (!hidden.contains(ref.asText())) ids.add(ref.asText());
            }
            safe.set("evidenceOrder", ids);
            if (!hidden.isEmpty()) {
                // A composed paragraph can combine multiple records, so discard it when any source is revoked.
                safe.remove(List.of("focus", "handoffs", "candidates", "nextCheck", "answer"));
                var findings = store.json.createArrayNode();
                for (var finding : safe.path("findings")) {
                    boolean allowed = true;
                    for (var ref : finding.path("refs")) if (hidden.contains(ref.asText())) allowed = false;
                    if (allowed) findings.add(finding);
                }
                safe.set("findings", findings);
                safe.put("scopeChanged", true);
            }
            view.put("result", safe);
        }
        return store.camel(view);
    }

    Object context(UUID id, String authorization) {
        Actor actor = grant(id, authorization).actor();
        var row = row(id);
        var result = (ObjectNode) ((JsonNode) row.get("context")).deepCopy();
        result.put("question", row.get("question").toString());
        var previous = result.putObject("previous");
        var memory = result.putArray("memory");
        var turns = store.db.query("""
                select id,question from factory_inquiry where actor_id=? and actor_scope=? and conversation_id=?
                and status='COMPLETED' and created_at < (select created_at from factory_inquiry where id=?)
                order by created_at desc limit 4
                """, store::row, actor.id(), scope(actor), row.get("conversation_id"), id);
        for (var turn : turns) {
            var visible = store.json.valueToTree(get(actor, (UUID) turn.get("id"))).path("result");
            if (visible.isMissingNode() || visible.path("scopeChanged").asBoolean()) break;
            visible.path("focus").fields().forEachRemaining(field -> {
                if (!previous.has(field.getKey())) previous.set(field.getKey(), field.getValue());
            });
            var summary = new StringJoiner("\n");
            var paragraphs = visible.path("answer").path("paragraphs");
            if (!paragraphs.isArray()) paragraphs = visible.path("findings");
            for (var paragraph : paragraphs) summary.add(paragraph.path("text").asText());
            String answer = summary.toString();
            var item = store.json.createObjectNode().put("question", turn.get("question").toString())
                    .put("answer", answer.substring(0, Math.min(650, answer.length())));
            item.set("groups", visible.path("groups"));
            item.set("focus", visible.path("focus"));
            memory.insert(0, item);
        }
        return result;
    }

    Object tool(UUID id, String authorization, JsonNode request) {
        Grant grant = grant(id, authorization);
        require(request.isObject() && request.size() == 2 && request.path("tool").isTextual() && request.path("args").isObject(),
                400, "TOOL_INPUT", "调查参数无效");
        String tool = request.path("tool").asText();
        JsonNode args = request.path("args");
        reads.validate(tool, args);
        ObjectNode stepArguments = args.deepCopy();
        if ("knowledge".equals(tool)) stepArguments.remove("embedding");
        String arguments = store.encode(stepArguments);
        int step = Objects.requireNonNull(store.tx.execute(tx -> {
            String state = store.db.queryForObject("select status from factory_inquiry where id=? for update", String.class, id);
            require("RUNNING".equals(state), 409, "INQUIRY_STOPPED", "调查已结束");
            var prior = store.db.query("select step from factory_evidence where inquiry_id=? and tool=? and arguments=?::jsonb",
                    store::row, id, tool, arguments);
            if (!prior.isEmpty()) return -((Number) prior.get(0).get("step")).intValue();
            int next = 1 + store.db.queryForObject("select count(*) from factory_evidence where inquiry_id=?", Integer.class, id);
            require(next <= MAX_TOOLS, 429, "TOOL_LIMIT", "已达到本轮查询上限");
            store.db.update("insert into factory_evidence(inquiry_id,step,tool,arguments) values(?,?,?,?::jsonb)", id, next, tool, arguments);
            return next;
        }));
        if (step < 0) {
            var stored = store.db.queryForObject("select evidence from factory_evidence where inquiry_id=? and step=?",
                    (rs, n) -> store.row(rs, n).get("evidence"), id, -step);
            require(stored != null, 409, "TOOL_RUNNING", "原查询仍在进行");
            // Duplicate calls reuse a step marker. Fresh business evidence requires a new inquiry.
            return stored;
        }
        ObjectNode evidence = reads.read(grant.actor(), tool, args);
        evidence.put("id", "E" + step);
        grant(id, authorization);
        store.db.update("update factory_evidence set evidence=?::jsonb where inquiry_id=? and step=?",
                store.encode(evidence), id, step);
        return evidence;
    }

    private void run(Actor actor, UUID id) {
        if (store.db.update("update factory_inquiry set status='RUNNING' where id=? and status='QUEUED'", id) != 1) return;
        var grant = new Grant(actor, "Factory " + UUID.randomUUID() + UUID.randomUUID(), Instant.now().plusSeconds(95));
        grants.put(id, grant);
        try {
            var request = HttpRequest.newBuilder(orchestrator).timeout(Duration.ofSeconds(90))
                    .header("Content-Type", "application/json").header("Authorization", grant.key())
                    .POST(HttpRequest.BodyPublishers.ofString(store.encode(Map.of("inquiryId", id)))).build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var stream = response.body()) {
                byte[] body = stream.readNBytes(65537);
                require(response.statusCode() == 200 && body.length <= 65536, 503, "ORCHESTRATOR", "编排服务未返回结果");
                JsonNode result = store.json.readTree(body);
                require(result.isObject() && result.path("evidenceOrder").isArray(), 502, "ORCHESTRATOR", "编排结果格式无效");
                store.db.update("update factory_inquiry set status='COMPLETED',result=?::jsonb,finished_at=now() where id=? and status='RUNNING'",
                        store.encode(result), id);
            }
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            stop(id);
        } finally {
            grants.remove(id, grant);
        }
    }

    private void stop(UUID id) {
        store.db.update("update factory_inquiry set status='INTERRUPTED',finished_at=now() where id=? and status in ('QUEUED','RUNNING')", id);
    }

    private Map<String, Object> row(UUID id) {
        var rows = store.db.query("select * from factory_inquiry where id=?", store::row, id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private void own(Actor actor, Map<String, Object> row) {
        require(row != null && ((Number) row.get("actor_id")).longValue() == actor.id(), 404, "INQUIRY_NOT_FOUND", "未找到本人的调查");
        require(scope(actor).equals(row.get("actor_scope")), 403, "SCOPE_CHANGED", "岗位或车间范围已变化，请重新发起调查");
    }

    private String scope(Actor actor) {
        return String.join(",", new TreeSet<>(actor.roles())) + "|" + Objects.toString(actor.workshop(), "");
    }

    private void authorize(Actor actor) {
        require(actor != null && actor.roles().stream().anyMatch(ROLES::contains), 403, "ROLE_DENIED", "当前账号不能使用工厂运营 Agent");
    }

    private Grant grant(UUID id, String authorization) {
        var grant = grants.get(id);
        require(grant != null && grant.deadline().isAfter(Instant.now()) && authorization.length() < 100
                && MessageDigest.isEqual(grant.key().getBytes(StandardCharsets.UTF_8), authorization.getBytes(StandardCharsets.UTF_8)),
                403, "INQUIRY_GRANT", "本轮工具授权已结束");
        require(JWT.decode(grant.actor().token()).getExpiresAtAsInstant().isAfter(Instant.now()), 401, "AUTH_EXPIRED", "登录已失效");
        return grant;
    }

    @Scheduled(fixedDelay = 15000)
    void recover() {
        if (!migration.ready) return;
        store.db.update("""
                update factory_inquiry set status='INTERRUPTED',finished_at=now()
                where status in ('QUEUED','RUNNING') and created_at < now()-interval '6 minutes'
                """);
        store.db.update("delete from factory_inquiry where status in ('COMPLETED','INTERRUPTED') and created_at < now()-interval '7 days'");
    }

    @PreDestroy
    void shutdown() {
        workers.shutdownNow();
    }
}
