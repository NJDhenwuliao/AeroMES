package com.aeromes.extensions.supply;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;

/** Separate bounded reads allow the workflow to choose evidence instead of loading every panel. */
@RestController public class WorkflowReads {
 final Store s;final TransactionTemplate read;
 public WorkflowReads(Store s){this.s=s;read=new TransactionTemplate(s.tx.getTransactionManager());read.setReadOnly(true);read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);read.setTimeout(8);}
 @GetMapping("/supply-api/workflow/lots/{id}/{kind:state|impact|issued|events}")Object get(HttpServletRequest request,@PathVariable UUID id,@PathVariable String kind,@RequestParam(defaultValue="0")int page){
  var a=(Actor)request.getAttribute("actor");a.role("PLANNER","WAREHOUSE","QC","TEAM_LEADER","OPERATOR","SUPERVISOR");
  ApiFailure.require(page>=0&&page<20,400,"PAGE_LIMIT","本轮最多读取200条明细，请缩小任务范围");
  return Map.of("code",0,"data",read.execute(tx->{
   var lot=s.get("material_lot",id,false);s.scope(a,lot);
   if(kind.equals("state")){
    var out=s.camel(s.one("select l.id,l.material_code,l.warehouse_code,l.supplier_lot,l.frozen,l.freeze_reason,l.version,l.inspected_at,l.expires_on,(l.expires_on is not null and l.expires_on<current_date) as expired,m.unit from material_lot l join material m on m.code=l.material_code where l.id=?",id));
    out.put("alert",s.publicRows("select id,status,version,reason from supply_alert where lot_id=?",id));return out;
   }
   String join=" from reservation_line l join stock_balance b on b.id=l.balance_id join reservation r on r.id=l.reservation_id join requirement q on q.id=r.requirement_id where b.lot_id=?";
   if(kind.equals("impact"))return Map.of("totals",s.camel(s.one("select count(*) as line_count,coalesce(sum(l.quantity-l.issued_qty-l.released_qty),0)::text as outstanding_qty,coalesce(sum(l.issued_qty),0)::text as issued_qty"+join,id)),
    "records",s.publicRows("select r.id as reservation_id,r.version,r.status,q.wo_no,q.warehouse_code,l.quantity-l.issued_qty-l.released_qty as outstanding_qty,l.issued_qty"+join+" order by r.id,l.id limit 10 offset ?",id,page*10),"page",page,"limit",10,"sourceLotVersion",lot.get("version"),"asOf",java.time.Instant.now().toString());
   if(kind.equals("issued")){
    String issued=" from issue_line il join material_issue i on i.id=il.issue_id join reservation_line l on l.id=il.reservation_line_id join stock_balance b on b.id=l.balance_id join reservation r on r.id=i.reservation_id join requirement q on q.id=r.requirement_id where b.lot_id=?";
    return Map.of("records",s.publicRows("select i.id,q.wo_no,il.quantity::text as quantity,i.created_at"+issued+" order by i.created_at desc,i.id,il.id limit 20",id),
     "totals",s.camel(s.one("select count(*) as line_count,coalesce(sum(il.quantity),0)::text as issued_qty"+issued,id)),
     "limit",20,"sourceLotVersion",lot.get("version"),"asOf",java.time.Instant.now().toString());
   }
   return Map.of("events",s.publicRows("select id,event_type,publish_state,attempt_count,last_error from outbox_event where (aggregate_type='LOT' and aggregate_id=?) or (aggregate_type='SUPPLY_ALERT' and aggregate_id in(select id from supply_alert where lot_id=?)) order by created_at desc,id desc limit 20",id,id),"sourceLotVersion",lot.get("version"));
  }));
 }
}
