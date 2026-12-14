package com.aeromes.extensions.supply;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.*;
import static com.aeromes.extensions.supply.ApiFailure.require;

/** Current extension supply evidence. Deadline comes from the quoted order snapshot. */
@RestController
public class PortfolioReads {
 private final Store s;
 private final Queries queries;
 private final TransactionTemplate read;
 public PortfolioReads(Store s,Queries queries){
  this.s=s;this.queries=queries;read=new TransactionTemplate(s.tx.getTransactionManager());
  read.setReadOnly(true);read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);read.setTimeout(8);
 }

 @GetMapping("/supply-api/workflow/portfolio")
 Object portfolio(HttpServletRequest request,@RequestParam(required=false) String warehouse,
                  @RequestParam(required=false) String woNo,
                  @RequestParam(required=false) List<UUID> requirementIds){
  var a=(Actor)request.getAttribute("actor");queries.reader(a);
  var ids=requirementIds==null?List.<UUID>of():requirementIds;
  require(ids.size()<=3&&new HashSet<>(ids).size()==ids.size(),400,"PORTFOLIO_SCOPE","一次最多复核三笔不同需求");
  require(warehouse==null||warehouse.matches("[A-Za-z0-9_-]{1,40}"),400,"WAREHOUSE_INPUT","仓库编码无效");
  require(woNo==null||woNo.matches("[A-Za-z0-9_-]{1,60}"),400,"WORK_ORDER_INPUT","工单号无效");
  return Map.of("code",0,"data",read.execute(tx->{
   s.db.execute("set local statement_timeout='7s'");
   var args=new ArrayList<Object>();String scope=queries.scope(a,args,"w");
   if(warehouse!=null){scope+=" and w.code=?";args.add(warehouse);}
   String selection="";
   if(!ids.isEmpty()){selection=" and id in ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")";args.addAll(ids);}
   if(woNo!=null){selection+=" and wo_no=?";args.add(woNo);}
   var rows=s.rows(SQL.formatted(scope,selection),args.toArray());
   if(!ids.isEmpty())require(rows.size()==ids.size(),409,"PORTFOLIO_CHANGED","所选需求已无当前风险、不可见或已不在筛选范围，请刷新分诊");
   boolean truncated=rows.size()>40;
   return Map.of("asOf",Instant.now().toString(),"businessDate",s.db.queryForObject("select current_date",java.time.LocalDate.class),
                 "truncated",truncated,"records",rows.stream().limit(40).map(s::camel).toList(),"ruleVersion","PORTFOLIO_V1");
  }));
 }

 static final String SQL="""
  with scoped as (
   select q.id,q.wo_no,q.material_code,q.warehouse_code,q.workshop,q.quantity,q.version,m.unit,
    q.quoted_at,q.source_snapshot->'order'->>'planEndDate' as quoted_due_on,
    q.source_snapshot->'order'->>'status' as quoted_order_status
   from requirement q join warehouse w on w.code=q.warehouse_code join material m on m.code=q.material_code
   where q.status='APPROVED' and %s
  ), pools as (
   select distinct warehouse_code,material_code from scoped
  ), reservations as (
   select r.requirement_id,sum(l.issued_qty) issued_qty,
    sum(l.quantity-l.issued_qty-l.released_qty) filter(where r.status='COMMITTED' and lot.inspected_at is not null
      and b.quality_state='PASSED' and not lot.frozen and (lot.expires_on is null or lot.expires_on>=current_date)) ready_qty,
    sum(l.quantity-l.issued_qty-l.released_qty) filter(where r.status='COMMITTED'
      and (lot.frozen or lot.expires_on<current_date)) blocked_qty,
    sum(l.quantity-l.issued_qty-l.released_qty) filter(where r.status='HELD' and r.expires_at>now()) held_qty,
    min(lot.id::text) filter(where r.status='COMMITTED' and lot.frozen
      and l.quantity>l.issued_qty+l.released_qty) frozen_lot_id
   from scoped q join reservation r on r.requirement_id=q.id join reservation_line l on l.reservation_id=r.id
    join stock_balance b on b.id=l.balance_id join material_lot lot on lot.id=b.lot_id group by r.requirement_id
  ), free as (
   select p.warehouse_code,p.material_code,sum(b.on_hand_qty-b.reserved_qty) free_qty
   from pools p join material_lot l using(warehouse_code,material_code) join stock_balance b on b.lot_id=l.id
   where b.quality_state='PASSED' and l.inspected_at is not null and not l.frozen
      and (l.expires_on is null or l.expires_on>=current_date)
   group by p.warehouse_code,p.material_code
  ), arrivals as (
   select p.warehouse_code,p.material_code,sum(l.quantity-l.received_qty) inbound_qty,
    sum(l.quantity-l.received_qty) filter(where o.expected_date<current_date) late_inbound_qty,
    min(o.expected_date) next_expected_on
   from pools p join replenish_line l on l.material_code=p.material_code
    join replenish_order o on o.id=l.order_id and o.warehouse_code=p.warehouse_code
   where o.status in ('APPROVED','RECEIVING') and l.quantity>l.received_qty
   group by p.warehouse_code,p.material_code
  ), metrics as (
   select q.*,coalesce(r.issued_qty,0) issued_qty,coalesce(r.ready_qty,0) ready_qty,
    coalesce(r.blocked_qty,0) blocked_qty,coalesce(r.held_qty,0) held_qty,r.frozen_lot_id,
    greatest(q.quantity-coalesce(r.issued_qty,0)-coalesce(r.ready_qty,0),0) uncovered_qty,
    coalesce(f.free_qty,0) free_qty,coalesce(a.inbound_qty,0) inbound_qty,coalesce(a.late_inbound_qty,0) late_inbound_qty,a.next_expected_on,
    case when q.quoted_due_on ~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' then
      case when q.quoted_due_on<current_date::text then 'PAST_QUOTED_DATE'
           when q.quoted_due_on<=(current_date+3)::text then 'NEAR_QUOTED_DATE' else 'FUTURE_QUOTED_DATE' end
      else 'UNKNOWN' end due_signal
   from scoped q left join reservations r on r.requirement_id=q.id
    left join free f using(warehouse_code,material_code) left join arrivals a using(warehouse_code,material_code)
  ), pressure as (
   select metrics.*,sum(uncovered_qty) over(partition by warehouse_code,material_code) pool_uncovered_qty,
    count(*) filter(where uncovered_qty>0) over(partition by warehouse_code,material_code) pool_order_count
   from metrics
  ), signals as (
   select pressure.*,greatest(uncovered_qty-free_qty,0) individual_gap_qty,
    greatest(pool_uncovered_qty-free_qty,0) pool_gap_qty
   from pressure
  ), ranked as (
   select signals.*,case
    when due_signal='PAST_QUOTED_DATE' and (individual_gap_qty>0 or blocked_qty>0) then 1
    when blocked_qty>0 or (due_signal in ('PAST_QUOTED_DATE','NEAR_QUOTED_DATE') and pool_gap_qty>0) then 2
    when individual_gap_qty>0 or late_inbound_qty>0 then 3
    when pool_order_count>1 and pool_gap_qty>0 then 4 else 5 end priority
   from signals where uncovered_qty>0
  )
  select * from ranked where true %s order by priority,case when due_signal<>'UNKNOWN' then quoted_due_on end nulls last,id limit 41
  """;
}
