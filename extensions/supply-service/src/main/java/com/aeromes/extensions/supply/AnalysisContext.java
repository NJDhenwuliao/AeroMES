package com.aeromes.extensions.supply;

import java.util.*;
import java.time.Instant;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;

/** Bounded, locally consistent read model. The caller is authorized inside this read-only transaction. */
@Service public class AnalysisContext {
 final Store s;final Commands commands;final TransactionTemplate read;
 public AnalysisContext(Store s,Commands commands){this.s=s;this.commands=commands;read=new TransactionTemplate(s.tx.getTransactionManager());read.setReadOnly(true);read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);read.setTimeout(8);}
 Map<String,Object> context(Actor a,UUID lot){
  a.role("PLANNER","WAREHOUSE","QC","TEAM_LEADER","OPERATOR","SUPERVISOR");
  return read.execute(tx->{
   var raw=s.get("material_lot",lot,false);s.scope(a,raw);
   var source=new LinkedHashMap<String,Object>();
   source.put("lot",s.camel(s.one("select l.*,m.unit,(l.expires_on is not null and l.expires_on<current_date) as expired from material_lot l join material m on m.code=l.material_code where l.id=?",lot)));
   source.put("balances",s.publicRows("select quality_state,on_hand_qty,reserved_qty,version from stock_balance where lot_id=? order by quality_state",lot));
   source.put("quality",s.publicRows("select pass_qty,fail_qty,reason,created_at from quality_disposition where lot_id=?",lot));
   var alerts=s.publicRows("select id,kind,status,reason,version,updated_at from supply_alert where lot_id=?",lot);source.put("alert",alerts.isEmpty()?null:alerts.get(0));
   String join=" from reservation_line l join stock_balance b on b.id=l.balance_id join reservation r on r.id=l.reservation_id join requirement q on q.id=r.requirement_id where b.lot_id=?";
   var impact=new LinkedHashMap<String,Object>();
   impact.put("totals",s.camel(s.one("select count(*) as line_count,count(distinct q.wo_no) as work_order_count,count(distinct r.id) filter(where l.quantity>l.issued_qty+l.released_qty) as active_reservation_count,coalesce(sum(l.quantity-l.issued_qty-l.released_qty),0) as outstanding_qty,coalesce(sum(l.issued_qty),0) as issued_qty,coalesce(sum(r.version::numeric),0) as reservation_revision,coalesce(sum(q.version::numeric),0) as requirement_revision"+join,lot)));
   impact.put("records",s.publicRows("select r.id as reservation_id,r.status,r.version,q.wo_no,q.workshop,l.quantity,l.issued_qty,l.released_qty,l.quantity-l.issued_qty-l.released_qty as outstanding_qty"+join+" order by r.id,l.id limit 20",lot));
   impact.put("limit",20);impact.put("truncated",((Number)((Map<?,?>)impact.get("totals")).get("lineCount")).longValue()>20);source.put("impact",impact);
   String issuedJoin=" from issue_line il join material_issue i on i.id=il.issue_id join reservation_line rl on rl.id=il.reservation_line_id join stock_balance b on b.id=rl.balance_id join reservation r on r.id=rl.reservation_id join requirement q on q.id=r.requirement_id where b.lot_id=?";
   source.put("issues",Map.of("totals",s.camel(s.one("select count(*) as line_count,coalesce(sum(il.quantity),0) as quantity"+issuedJoin,lot)),
    "records",s.publicRows("select i.id as issue_id,i.created_at,q.wo_no,q.workshop,il.quantity"+issuedJoin+" order by i.created_at desc,i.id,il.id limit 20",lot),"limit",20));
   source.put("replacements",s.publicRows("select x.id,x.source_reservation_id,x.target_reservation_id,x.quantity,x.reason,x.created_at from reservation_replacement x where exists(select 1 from reservation_line rl join stock_balance b on b.id=rl.balance_id where rl.reservation_id=x.source_reservation_id and b.lot_id=?) order by x.created_at desc,x.id desc limit 20",lot));
   var events=s.publicRows("select id,aggregate_type,aggregate_version,event_type,publish_state,attempt_count,last_error,created_at,published_at,version from outbox_event where (aggregate_type='LOT' and aggregate_id=?) or (aggregate_type='SUPPLY_ALERT' and aggregate_id in(select id from supply_alert where lot_id=?)) order by created_at desc,id desc limit 20",lot,lot);
   var result=new LinkedHashMap<String,Object>();result.put("source",source);result.put("sourceHash",commands.hash(source));result.put("collectedAt",Instant.now().toString());result.put("events",events);
   result.put("eventTotal",s.db.queryForObject("select count(*) from outbox_event where (aggregate_type='LOT' and aggregate_id=?) or (aggregate_type='SUPPLY_ALERT' and aggregate_id in(select id from supply_alert where lot_id=?))",Long.class,lot,lot));
   result.put("inventoryAuthority","EXTENSION_ONLY");return result;
  });
 }
}
@RestController class AnalysisContextEndpoint {
 final AnalysisContext service;AnalysisContextEndpoint(AnalysisContext service){this.service=service;}
 @GetMapping("/supply-api/lots/{id}/analysis-context")Object get(HttpServletRequest r,@PathVariable UUID id){return Map.of("code",0,"data",service.context((Actor)r.getAttribute("actor"),id));}
}
