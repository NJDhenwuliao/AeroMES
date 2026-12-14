package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

/** Project quality freeze episodes and let a scoped human launch an existing workflow. */
@Service
public class RiskFollowups {
    private final Store s;
    private final SupplyReadClient source;
    private final AgentRuns runs;

    public RiskFollowups(Store s, SupplyReadClient source, AgentRuns runs) {
        this.s=s; this.source=source; this.runs=runs;
    }

    record Origin(UUID id, UUID alertId, UUID eventId, long version, String warehouse) {
        void checkSource(JsonNode lot) {
            JsonNode alert=lot.path("alert").path(0);
            require(lot.path("frozen").asBoolean(false) && warehouse.equals(lot.path("warehouseCode").asText())
                && alertId.toString().equals(alert.path("id").asText())
                && alert.path("version").asLong(-1)==version && "OPEN".equals(alert.path("status").asText()),
                409,"RISK_SOURCE_CHANGED","供料源状态已变化，请刷新待办；消息可能尚在同步");
        }
    }

    // Called only after accepting a newer snapshot, in the same Inbox transaction.
    static void project(Store s, SupplyEnvelope e) {
        boolean open="OPEN".equals(e.data.path("status").asText());
        s.db.update("""
            update supply_risk_followup set status=?,closed_version=?,closed_event_id=?,closed_at=?::timestamptz
            where alert_id=? and status='OPEN' and opened_version<?
            """,open?"SUPERSEDED":"RELEASED",e.version,e.id,e.occurred.toString(),e.aggregate,e.version);
        if(open) s.db.update("""
            insert into supply_risk_followup(alert_id,opened_version,opened_event_id,opened_at,warehouse_code,reason)
            values(?,?,?,?::timestamptz,?,?)
            """,e.aggregate,e.version,e.id,e.occurred.toString(),e.data.path("warehouseCode").asText(),e.data.path("reason").asText());
    }

    static UUID existing(Store s, Actor actor, UUID id, String intent) {
        var found=s.db.queryForList("select id from agent_run where risk_followup_id=? and actor_id=? and intent=?",UUID.class,id,actor.id(),intent);
        return found.isEmpty()?null:found.get(0);
    }

    static void checkRunSource(Store s, Map<String,Object> run, JsonNode lot) {
        if(!"COMPARE".equals(run.get("intent")) || !(run.get("risk_followup_id") instanceof UUID id)) return;
        var row=s.db.query("select * from supply_risk_followup where id=?",s::row,id).get(0);
        require("OPEN".equals(row.get("status")),409,"RISK_CLOSED","此轮冻结待办已关闭，请从当前待办发起比较");
        origin(row).checkSource(lot);
    }

    private static Origin origin(Map<String,Object> row) {
        return new Origin((UUID)row.get("id"),(UUID)row.get("alert_id"),(UUID)row.get("opened_event_id"),((Number)row.get("opened_version")).longValue(),(String)row.get("warehouse_code"));
    }

    Object list(Actor actor, String state, String cursor, int limit) {
        require(Set.of("OPEN","HISTORY").contains(state),400,"INVALID_STATE","待办筛选无效");
        var warehouses=source.warehouses(actor);
        if(warehouses.isEmpty()) return Map.of("records",List.of(),"hasMore",false);
        var args=new ArrayList<Object>();
        args.add(actor.id()); args.addAll(warehouses);
        String where="r.warehouse_code in ("+String.join(",",Collections.nCopies(warehouses.size(),"?"))+")";
        where+="OPEN".equals(state)?" and r.status='OPEN'":" and r.status<>'OPEN'";
        if(cursor!=null) {
            try {
                if(cursor.length()>160) throw new IllegalArgumentException();
                var keys=new String(Base64.getUrlDecoder().decode(cursor),StandardCharsets.UTF_8).split("\\|",-1);
                if(keys.length!=2) throw new IllegalArgumentException();
                args.add(Instant.parse(keys[0]).toString()); args.add(UUID.fromString(keys[1]).toString());
                where+=" and (r.opened_at,r.id)<(?::timestamptz,?::uuid)";
            }catch(IllegalArgumentException|java.time.DateTimeException ex) {
                throw new ApiFailure(400,"INVALID_CURSOR","待办分页游标无效");
            }
        }
        limit=Math.max(1,Math.min(limit,50)); args.add(limit+1);
        var rows=s.db.query("""
            select r.*,p.lot_id,p.supplier_lot,p.material_code,p.workshop,
              coalesce(own.runs,'[]'::jsonb) as my_runs
            from supply_risk_followup r join supply_alert_projection p on p.alert_id=r.alert_id
            left join lateral (
              select jsonb_agg(jsonb_build_object('id',a.id,'intent',a.intent,'status',a.status) order by a.intent) runs
              from agent_run a where a.risk_followup_id=r.id and a.actor_id=?
            ) own on true
            where
            """+where+" order by r.opened_at desc,r.id desc limit ?",s::row,args.toArray());
        boolean more=rows.size()>limit;
        if(more) rows=rows.subList(0,limit);
        var out=new LinkedHashMap<String,Object>();
        out.put("records",rows.stream().map(s::camel).toList()); out.put("hasMore",more);
        if(more) {
            var last=rows.get(rows.size()-1);
            out.put("nextCursor",Base64.getUrlEncoder().withoutPadding().encodeToString((last.get("opened_at")+"|"+last.get("id")).getBytes(StandardCharsets.UTF_8)));
        }
        return out;
    }

    Object start(Actor actor, UUID id, UUID requestId, String intent) {
        require(Set.of("DIAGNOSE","COMPARE").contains(intent),400,"INVALID_INTENT","只允许从待办发起调查或比较");
        require(!"COMPARE".equals(intent)||actor.has("PLANNER")||actor.has("TEAM_LEADER"),403,"ROLE_DENIED","当前角色只能发起调查");
        var scope=source.warehouses(actor);
        var rows=s.db.query("""
            select r.id,r.alert_id,r.opened_version,r.opened_event_id,r.warehouse_code,r.status,p.lot_id
            from supply_risk_followup r join supply_alert_projection p on p.alert_id=r.alert_id where r.id=?
            """,s::row,id);
        require(!rows.isEmpty()&&scope.contains(rows.get(0).get("warehouse_code")),404,"NOT_FOUND","未找到授权范围内的待办");
        UUID existing=existing(s,actor,id,intent);
        if(existing!=null) return runs.get(actor,existing);
        var row=rows.get(0);
        require("OPEN".equals(row.get("status")),409,"RISK_CLOSED","此轮冻结待办已关闭");
        var origin=origin(row);
        String question="DIAGNOSE".equals(intent)?"调查本轮冻结对供料的影响，区分已发追溯和未发占用。":"核对本轮冻结影响，为正式预留的未发数量比较换批策略。";
        return runs.create(actor,new AgentRuns.Create(requestId,(UUID)row.get("lot_id"),question,intent),null,origin);
    }
}
