package com.aeromes.extensions.supply;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import static com.aeromes.extensions.supply.ApiFailure.require;

@Service public class ReallocationService {
 final Store s;final Commands commands;final Inventory inventory;final AllocationPlanner planner;final TransactionTemplate read;
 record Preview(@NotNull UUID requestId,@PositiveOrZero long version){}
 record Apply(@NotNull UUID requestId,@PositiveOrZero long version,@NotBlank @Pattern(regexp="[0-9a-f]{64}")String planHash,@NotBlank @Size(max=500)String reason){}
 public ReallocationService(Store s,Commands commands,Inventory inventory,AllocationPlanner planner){
  this.s=s;this.commands=commands;this.inventory=inventory;this.planner=planner;
  read=new TransactionTemplate(s.tx.getTransactionManager());read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);read.setReadOnly(true);read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);read.setTimeout(8);
 }
 void writer(Actor a){a.role("PLANNER","TEAM_LEADER");}
 List<Map<String,Object>> sourceLines(UUID reservation){return s.rows("select l.*,b.lot_id,b.version as balance_version,lot.version as lot_version,lot.frozen,lot.expires_on from reservation_line l join stock_balance b on b.id=l.balance_id join material_lot lot on lot.id=b.lot_id where l.reservation_id=? order by l.id limit 51",reservation);}
 record Captured(Map<String,Object> reservation,Map<String,Object> requirement,Map<String,Object> snapshot,AllocationPlanner.Plan plan,List<Map<String,Object>> candidates){}
 Captured capture(Actor a,UUID id,long version){
  return read.execute(tx->{
   var r=s.get("reservation",id,false);var req=s.get("requirement",(UUID)r.get("requirement_id"),false);s.scope(a,req);Store.version(r,version);
   require("COMMITTED".equals(r.get("status"))&&"APPROVED".equals(req.get("status")),409,"STATE_CONFLICT","仅已批准需求的正式预留可换批");
   var lines=sourceLines(id);require(lines.size()<=50,409,"ALLOCATION_LIMIT","原预留批次超过50行，无法完整试算");
   var today=s.db.queryForObject("select current_date",java.time.LocalDate.class);
   BigDecimal quantity=lines.stream().map(AllocationPlanner::remaining).reduce(BigDecimal.ZERO,BigDecimal::add);
   require(quantity.signum()>0,409,"NO_REMAINING","此预留没有未发数量");
   require(lines.stream().anyMatch(l->AllocationPlanner.remaining(l).signum()>0&&(Boolean.TRUE.equals(l.get("frozen"))||l.get("expires_on")!=null&&java.time.LocalDate.parse(l.get("expires_on").toString()).isBefore(today))),409,"NO_BLOCKED_LOT","剩余占用没有冻结或过期批次，无需换批");
   var candidates=s.rows("select b.id as balance_id,b.lot_id,b.on_hand_qty,b.reserved_qty,b.version as balance_version,l.version as lot_version,l.expires_on,l.inspected_at from material_lot l join stock_balance b on b.lot_id=l.id and b.quality_state='PASSED' where l.material_code=? and l.warehouse_code=? and l.inspected_at is not null and not l.frozen and (l.expires_on is null or l.expires_on>=current_date) and (b.on_hand_qty>b.reserved_qty or b.id in(select balance_id from reservation_line where reservation_id=? and quantity>issued_qty+released_qty)) order by l.expires_on nulls last,l.inspected_at,l.id limit 201",req.get("material_code"),req.get("warehouse_code"),id);
   var snapshot=new LinkedHashMap<String,Object>();snapshot.put("reservationVersion",r.get("version"));snapshot.put("requirementVersion",req.get("version"));snapshot.put("lines",lines);snapshot.put("unit",s.one("select unit from material where code=?",req.get("material_code")).get("unit"));snapshot.put("woNo",req.get("wo_no"));
   var plan=candidates.size()>200?new AllocationPlanner.Plan(quantity,BigDecimal.ZERO,List.of(),"ALLOCATION_LIMIT"):planner.plan(lines,candidates);
   return new Captured(r,req,snapshot,plan,candidates);
  });
 }
 Object compare(Actor a,UUID reservation,Preview in){
  writer(a);var initial=s.get("reservation",reservation,false);s.scope(a,s.get("requirement",(UUID)initial.get("requirement_id"),false));
  var payload=Map.of("reservation",reservation,"input",in);var replay=commands.replay(a,in.requestId(),"REALLOCATION_COMPARE",payload);if(replay!=null)return replay;
  var captured=capture(a,reservation,in.version());
  return commands.execute(a,in.requestId(),"REALLOCATION_COMPARE",payload,key->{
   var c=captured;UUID group=UUID.randomUUID();var expires=s.db.queryForObject("select clock_timestamp()+interval '2 minutes'",java.time.OffsetDateTime.class);
   s.db.update("insert into reallocation_comparison(id,source_reservation_id,warehouse_code,material_code,source_snapshot,candidate_hash,rule_version,created_by,expires_at) values(?,?,?,?,?::jsonb,?,?,?,?)",group,reservation,c.requirement().get("warehouse_code"),c.requirement().get("material_code"),s.encode(c.snapshot()),commands.hash(c.candidates()),AllocationPlanner.COMPARISON_RULE,a.id(),expires);
   @SuppressWarnings("unchecked") var lines=(List<Map<String,Object>>)c.snapshot().get("lines");var today=s.db.queryForObject("select current_date",java.time.LocalDate.class);
   for(String strategy:AllocationPlanner.STRATEGIES){
    var plan=c.candidates().size()>200?new AllocationPlanner.Plan(c.plan().quantity(),BigDecimal.ZERO,List.of(),"ALLOCATION_LIMIT"):planner.plan(lines,c.candidates(),strategy);
    UUID id=UUID.randomUUID();String hash=commands.hash(Map.of("sourceReservationId",reservation,"source",c.snapshot(),"targets",plan.targets(),"strategy",strategy,"rule",AllocationPlanner.COMPARISON_RULE,"comparison",group));
    var allocation=plan.targets().stream().sorted(Comparator.comparing(t->t.balanceId().toString())).map(t->Map.of("balanceId",t.balanceId(),"quantity",t.quantity())).toList();
    var metrics=metrics(plan,lines,c.candidates(),today);String blocked=plan.blockCode(),reason=blocked==null?null:blocked.equals("STOCK_SHORTAGE")?"合格批次不足，比较不会释放原占用":"候选或目标批次超过完整比较上限，不能将截断结果当成缺料";
    s.db.update("insert into reallocation_proposal(id,source_reservation_id,requirement_id,warehouse_code,material_code,quantity,strategy,rule_version,source_snapshot,plan_hash,status,block_code,block_reason,shortage_qty,expires_at,created_by,comparison_id,metrics,allocation_hash) values(?,?,?,?,?,?,?,?,?::jsonb,?,?,?,?,?,?,?,?,?::jsonb,?)",id,reservation,c.requirement().get("id"),c.requirement().get("warehouse_code"),c.requirement().get("material_code"),plan.quantity(),strategy,AllocationPlanner.COMPARISON_RULE,s.encode(c.snapshot()),hash,blocked==null?"READY":"BLOCKED",blocked,reason,plan.shortage(),expires,a.id(),group,s.encode(metrics),commands.hash(Map.of("allocation",allocation,"blocked",blocked==null?"":blocked)));
    if(plan.targets().size()<=50)for(var target:plan.targets())s.db.update("insert into reallocation_proposal_line(id,proposal_id,lot_id,balance_id,quantity,kept_qty,lot_version,balance_version,selection_reason) values(?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),id,target.lotId(),target.balanceId(),target.quantity(),target.keptQty(),target.lotVersion(),target.balanceVersion(),target.selectionReason());
   }
   s.audit(key,"REALLOCATION_COMPARISON",group,"COMPARE","同一源快照比较三种策略，不改变库存占用",a.id());return comparisonView(a,group);
  });
 }
 Map<String,Object> metrics(AllocationPlanner.Plan plan,List<Map<String,Object>> original,List<Map<String,Object>> candidates,java.time.LocalDate today){
  var byBalance=new HashMap<UUID,Map<String,Object>>();candidates.forEach(c->byBalance.put((UUID)c.get("balance_id"),c));
  BigDecimal kept=plan.targets().stream().map(AllocationPlanner.Target::keptQty).reduce(BigDecimal.ZERO,BigDecimal::add),soon=BigDecimal.ZERO;java.time.LocalDate earliest=null;
  for(var target:plan.targets()){Object date=byBalance.get(target.balanceId()).get("expires_on");if(date!=null){var expires=java.time.LocalDate.parse(date.toString());if(earliest==null||expires.isBefore(earliest))earliest=expires;if(!expires.isAfter(today.plusDays(7)))soon=soon.add(target.quantity());}}
  BigDecimal issued=original.stream().map(l->Store.qty(l,"issued_qty")).reduce(BigDecimal.ZERO,BigDecimal::add);var out=new LinkedHashMap<String,Object>();out.put("quantity",plan.quantity().setScale(4).toPlainString());out.put("allocatedQty",plan.targets().stream().map(AllocationPlanner.Target::quantity).reduce(BigDecimal.ZERO,BigDecimal::add).setScale(4).toPlainString());out.put("keptQty",kept.setScale(4).toPlainString());out.put("movedQty",plan.quantity().subtract(kept).setScale(4).toPlainString());out.put("targetCount",plan.targets().size());out.put("issuedQty",issued.setScale(4).toPlainString());out.put("earliestExpiresOn",earliest==null?null:earliest.toString());out.put("expiringQty7Days",soon.setScale(4).toPlainString());out.put("asOfDate",today.toString());return out;
 }
 Map<String,Object> comparison(Actor a,UUID id){return read.execute(tx->comparisonView(a,id));}
 Map<String,Object> comparisonView(Actor a,UUID id){
  a.role("PLANNER","WAREHOUSE","QC","TEAM_LEADER","OPERATOR","SUPERVISOR");var group=s.one("select * from reallocation_comparison where id=?",id);s.scope(a,group);var out=s.camel(group);var options=s.rows("select id from reallocation_proposal where comparison_id=? order by case strategy when 'KEEP_THEN_FEFO' then 0 when 'FEFO_ALL' then 1 else 2 end",id).stream().map(p->view(a,(UUID)p.get("id"))).toList();
  var summary=((JsonNode)group.get("source_snapshot")).deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)summary).remove("lines");out.put("sourceSnapshot",summary);for(var option:options)option.put("sourceSnapshot",summary);
  out.put("options",options);out.put("distinctAllocations",options.stream().map(p->p.get("allocationHash")).distinct().count());out.put("inventoryReserved",false);out.put("limits",List.of("三种策略使用同一源预留和候选快照，试算不提前占用目标库存。","全部处理所选预留未发数量，不修改已发来源；质量冻结独立跟进。","减少目标批次数在合格候选集合内计算，不是成本或交付日期的全局最优。"));return out;
 }
 Object create(Actor a,UUID reservation,Preview in){
  writer(a);var initial=s.get("reservation",reservation,false);s.scope(a,s.get("requirement",(UUID)initial.get("requirement_id"),false));
  var payload=Map.of("reservation",reservation,"input",in);var replay=commands.replay(a,in.requestId(),"REALLOCATION_PREVIEW",payload);if(replay!=null)return replay;
  // Capture before opening the command write transaction; avoid holding one connection while awaiting another.
  var captured=capture(a,reservation,in.version());
  return commands.execute(a,in.requestId(),"REALLOCATION_PREVIEW",payload,key->{
   var c=captured;var plan=c.plan();UUID id=UUID.randomUUID();
   String hash=commands.hash(Map.of("sourceReservationId",reservation,"source",c.snapshot(),"targets",plan.targets(),"strategy",AllocationPlanner.STRATEGY,"rule",AllocationPlanner.RULE));
   String blocked=plan.blockCode(),reason=blocked==null?null:blocked.equals("STOCK_SHORTAGE")?"合格批次不足，原占用未释放；试算不提前占用目标库存":"候选或目标批次超过处理上限，不能将截断结果当作缺料";
   s.db.update("insert into reallocation_proposal(id,source_reservation_id,requirement_id,warehouse_code,material_code,quantity,strategy,rule_version,source_snapshot,plan_hash,status,block_code,block_reason,shortage_qty,expires_at,created_by) values(?,?,?,?,?,?,?,?,?::jsonb,?,?,?,?,?,clock_timestamp()+interval '2 minutes',?)",id,reservation,c.requirement().get("id"),c.requirement().get("warehouse_code"),c.requirement().get("material_code"),plan.quantity(),AllocationPlanner.STRATEGY,AllocationPlanner.RULE,s.encode(c.snapshot()),hash,blocked==null?"READY":"BLOCKED",blocked,reason,plan.shortage(),a.id());
   if(plan.targets().size()<=50)for(var target:plan.targets())s.db.update("insert into reallocation_proposal_line(id,proposal_id,lot_id,balance_id,quantity,kept_qty,lot_version,balance_version,selection_reason) values(?,?,?,?,?,?,?,?,?)",UUID.randomUUID(),id,target.lotId(),target.balanceId(),target.quantity(),target.keptQty(),target.lotVersion(),target.balanceVersion(),target.selectionReason());
   s.audit(key,"REALLOCATION",id,"PREVIEW","换批试算，不改变库存占用",a.id());return view(a,id);
  });
 }
 Map<String,Object> proposal(Actor a,UUID id,boolean lock){a.role("PLANNER","WAREHOUSE","QC","TEAM_LEADER","OPERATOR","SUPERVISOR");var p=s.one("select * from reallocation_proposal where id=?"+(lock?" for update":""),id);s.scope(a,p);return p;}
 List<Map<String,Object>> targets(UUID id){return s.rows("select p.*,l.supplier_lot,l.location,l.expires_on from reallocation_proposal_line p join material_lot l on l.id=p.lot_id where proposal_id=? order by l.expires_on nulls last,l.inspected_at,l.id",id);}
 String invalid(Map<String,Object> p){
  if(!"READY".equals(p.get("status")))return null;
  if(!Boolean.TRUE.equals(s.db.queryForObject("select expires_at>clock_timestamp() from reallocation_proposal where id=?",Boolean.class,p.get("id"))))return "EXPIRED";
  var snap=(JsonNode)p.get("source_snapshot");var r=s.get("reservation",(UUID)p.get("source_reservation_id"),false);var req=s.get("requirement",(UUID)p.get("requirement_id"),false);
  if(!"COMMITTED".equals(r.get("status"))||Store.version(r)!=snap.path("reservationVersion").asLong()||!"APPROVED".equals(req.get("status"))||Store.version(req)!=snap.path("requirementVersion").asLong())return "STALE";
  for(var l:snap.path("lines")){
   var versions=s.one("select b.version as balance_version,l.version as lot_version from stock_balance b join material_lot l on l.id=b.lot_id where b.id=?",UUID.fromString(l.path("balance_id").asText()));
   if(((Number)versions.get("balance_version")).longValue()!=l.path("balance_version").asLong()||((Number)versions.get("lot_version")).longValue()!=l.path("lot_version").asLong())return "STALE";
  }
  if(s.db.queryForObject("select count(*) from reallocation_proposal_line p join material_lot l on l.id=p.lot_id join stock_balance b on b.id=p.balance_id where p.proposal_id=? and (l.version<>p.lot_version or b.version<>p.balance_version or l.frozen or l.inspected_at is null or (l.expires_on is not null and l.expires_on<clock_timestamp()::date))",Integer.class,p.get("id"))>0)return "STALE";
  return null;
 }
 Map<String,Object> detail(Actor a,UUID id){
  return read.execute(tx->view(a,id));
 }
 Map<String,Object> view(Actor a,UUID id){
   var p=proposal(a,id,false);var out=s.camel(p);out.put("lines",targets(id).stream().map(s::camel).toList());String invalid=invalid(p);out.put("effectiveStatus",invalid==null?p.get("status"):invalid);
   out.put("sourceLotIds",((JsonNode)p.get("source_snapshot")).path("lines").findValuesAsText("lot_id").stream().distinct().toList());
   out.put("replacement",s.publicRows("select * from reservation_replacement where proposal_id=?",id));return out;
 }
 Object history(Actor a,UUID reservation){var r=s.get("reservation",reservation,false);s.scope(a,s.get("requirement",(UUID)r.get("requirement_id"),false));return s.publicRows("select id,status,quantity,block_code,created_at,expires_at from reallocation_proposal where source_reservation_id=? order by created_at desc,id desc limit 10",reservation);}
 Object cancel(Actor a,UUID id,Inputs.Action in){writer(a);var initial=proposal(a,id,false);return commands.execute(a,in.requestId(),"REALLOCATION_CANCEL",Map.of("id",id,"input",in),key->{
  inventory.lockReservation(a,(UUID)initial.get("source_reservation_id"));var p=proposal(a,id,true);Store.version(p,in.version());require(Set.of("READY","BLOCKED").contains(p.get("status")),409,"STATE_CONFLICT","方案已执行或已放弃");
  s.db.update("update reallocation_proposal set status='CANCELLED',version=version+1 where id=?",id);s.audit(key,"REALLOCATION",id,"CANCEL",in.reason(),a.id());return view(a,id);
 });}
 Object apply(Actor a,UUID id,Apply in){
  writer(a);var initial=proposal(a,id,false);
  return commands.execute(a,in.requestId(),"REALLOCATION_APPLY",Map.of("id",id,"input",in),key->{
   s.get("requirement",(UUID)initial.get("requirement_id"),true);var r=inventory.lockReservation(a,(UUID)initial.get("source_reservation_id"));var p=proposal(a,id,true);
   Store.version(p,in.version());require(in.planHash().equals(p.get("plan_hash")),409,"PLAN_CHANGED","方案摘要不匹配，请核对原方案");require("READY".equals(p.get("status")),409,"PROPOSAL_NOT_READY","仅完整可执行方案可确认");
   var planned=targets(id);require(!planned.isEmpty()&&planned.size()<=50,409,"ALLOCATION_LIMIT","目标批次明细无效");
   // Acquire the union once, in database UUID order; never lock new lots after balances.
   s.rows("select l.id from material_lot l where l.id in(select b.lot_id from reservation_line x join stock_balance b on b.id=x.balance_id where x.reservation_id=? union select lot_id from reallocation_proposal_line where proposal_id=?) order by l.id for share",r.get("id"),id);
   s.rows("select b.id from stock_balance b where b.id in(select balance_id from reservation_line where reservation_id=? union select balance_id from reallocation_proposal_line where proposal_id=?) order by b.id for update",r.get("id"),id);
   String invalid=invalid(p);require(invalid==null,409,invalid==null?"PROPOSAL_STALE":"PROPOSAL_"+invalid,invalid!=null&&invalid.equals("EXPIRED")?"试算已超过2分钟，原预留未改变，请重新试算":"源预留或目标批次已变化，原预留未改变，请重新试算");
   var lines=sourceLines((UUID)r.get("id"));var own=new HashMap<UUID,BigDecimal>();BigDecimal total=BigDecimal.ZERO;
   for(var line:lines){var qty=AllocationPlanner.remaining(line);own.merge((UUID)line.get("balance_id"),qty,BigDecimal::add);total=total.add(qty);}
   require(total.compareTo(Store.qty(p,"quantity"))==0,409,"QUANTITY_CHANGED","源剩余量已变化");
   for(var target:planned){
    var b=s.one("select b.*,l.material_code,l.warehouse_code,l.frozen,l.inspected_at,l.expires_on from stock_balance b join material_lot l on l.id=b.lot_id where b.id=?",target.get("balance_id"));
    require("PASSED".equals(b.get("quality_state"))&&p.get("material_code").equals(b.get("material_code"))&&p.get("warehouse_code").equals(b.get("warehouse_code")),409,"TARGET_INVALID","目标批次材料或仓库不匹配");
    require(Store.qty(b,"on_hand_qty").subtract(Store.qty(b,"reserved_qty")).add(own.getOrDefault(b.get("id"),BigDecimal.ZERO)).compareTo(Store.qty(target,"quantity"))>=0,409,"TARGET_SHORTAGE","目标批次可用量不足，原预留未改变");
   }
   require(planned.stream().map(t->Store.qty(t,"quantity")).reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(total)==0,409,"PLAN_TOTAL","方案数量不守恒");
   UUID newReservation=UUID.randomUUID(),replacement=UUID.randomUUID();
   for(var line:lines){
    BigDecimal remaining=AllocationPlanner.remaining(line);if(remaining.signum()==0)continue;
    require(s.db.update("update stock_balance set reserved_qty=reserved_qty-?,version=version+1 where id=? and reserved_qty>=?",remaining,line.get("balance_id"),remaining)==1,409,"BALANCE_MISMATCH","原预留余额异常");
    s.db.update("update reservation_line set released_qty=released_qty+? where id=?",remaining,line.get("id"));s.ledger(key,(UUID)line.get("balance_id"),(UUID)r.get("id"),"REALLOC_RELEASE",BigDecimal.ZERO,remaining.negate(),a.id());
   }
   s.db.update("update reservation set status='CANCELLED',version=version+1 where id=?",r.get("id"));
   s.db.update("insert into reservation(id,requirement_id,requested_qty,allocated_qty,status,actor_id) values(?,?,?,?,'COMMITTED',?)",newReservation,p.get("requirement_id"),total,total,a.id());
   for(var target:planned){
    BigDecimal quantity=Store.qty(target,"quantity");
    require(s.db.update("update stock_balance set reserved_qty=reserved_qty+?,version=version+1 where id=? and on_hand_qty-reserved_qty>=?",quantity,target.get("balance_id"),quantity)==1,409,"STOCK_CONFLICT","目标库存已变化，换批事务整体回滚");
    s.db.update("insert into reservation_line(id,reservation_id,balance_id,quantity) values(?,?,?,?)",UUID.randomUUID(),newReservation,target.get("balance_id"),quantity);
    s.ledger(key,(UUID)target.get("balance_id"),newReservation,"REALLOC_RESERVE",BigDecimal.ZERO,quantity,a.id());
   }
   s.db.update("update requirement set version=version+1 where id=?",p.get("requirement_id"));
   s.db.update("insert into reservation_replacement(id,proposal_id,command_id,source_reservation_id,target_reservation_id,quantity,reason,actor_id) values(?,?,?,?,?,?,?,?)",replacement,id,key,r.get("id"),newReservation,total,in.reason().trim(),a.id());
   s.db.update("update reallocation_proposal set status='APPLIED',applied_command_id=?,version=version+1 where id=?",key,id);
   s.audit(key,"RESERVATION",(UUID)r.get("id"),"REPLACED",in.reason().trim(),a.id());s.audit(key,"RESERVATION",newReservation,"REPLACEMENT_CREATE",in.reason().trim(),a.id());
   s.event("RESERVATION",(UUID)r.get("id"),Store.version(r)+1,"CANCELLED",Map.of("reservationId",r.get("id"),"replacementId",replacement));
   s.event("RESERVATION",newReservation,0,"RESERVATION_CREATED",Map.of("reservationId",newReservation,"replacementId",replacement));
   var event=new LinkedHashMap<String,Object>();event.put("replacementId",replacement);event.put("proposalId",id);event.put("sourceReservationId",r.get("id"));event.put("targetReservationId",newReservation);event.put("warehouseCode",p.get("warehouse_code"));event.put("materialCode",p.get("material_code"));event.put("quantity",total.toPlainString());event.put("unit",((JsonNode)p.get("source_snapshot")).path("unit").asText());event.put("woNo",((JsonNode)p.get("source_snapshot")).path("woNo").asText());event.put("sourceLotIds",lines.stream().map(l->l.get("lot_id")).distinct().toList());event.put("targetLotIds",planned.stream().map(l->l.get("lot_id")).distinct().toList());
   s.event("REPLACEMENT",replacement,0,"RESERVATION_REPLACED",event);
   return Map.of("id",replacement,"proposalId",id,"sourceReservationId",r.get("id"),"targetReservationId",newReservation,"quantity",total.toPlainString(),"status","APPLIED");
  });
 }
}
