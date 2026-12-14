package com.aeromes.extensions.supply;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import java.util.*;
import java.math.BigDecimal;
import static com.aeromes.extensions.supply.ApiFailure.require;

@Service public class Inventory{
 final Store s;final Commands commands;final Migration migration;final static BigDecimal ZERO=BigDecimal.ZERO;
 public Inventory(Store s,Commands commands,Migration migration){this.s=s;this.commands=commands;this.migration=migration;}
 BigDecimal outstanding(UUID req){return s.db.queryForObject("select coalesce(sum(l.quantity-l.released_qty),0) from reservation_line l join reservation r on r.id=l.reservation_id where r.requirement_id=?",BigDecimal.class,req);}
 Object reserve(Actor a,Inputs.Reserve in){a.role("PLANNER","TEAM_LEADER");return commands.execute(a,in.requestId(),"RESERVE",in,key->{
  var req=s.get("requirement",in.requirementId(),true);s.scope(a,req);Store.version(req,in.version());require("APPROVED".equals(req.get("status")),409,"REQUIREMENT_NOT_APPROVED","需求尚未批准");
  require(in.quantity().compareTo(Store.qty(req,"quantity").subtract(outstanding(in.requirementId())))<=0,409,"DEMAND_LIMIT","申请量超过本需求尚未供料或预留的数量");
  require(!"HELD".equals(in.kind())||in.ttlSeconds()!=null,400,"EXPIRY_REQUIRED","临时占用必须填写有效秒数，正式预留不自动到期");
  // Lock lot IDs in one stable order; FEFO is applied after resource locks are held.
  var candidates=s.rows("select * from material_lot where material_code=? and warehouse_code=? and inspected_at is not null and not frozen and (expires_on is null or expires_on>=clock_timestamp()::date) order by id limit 201 for share",req.get("material_code"),req.get("warehouse_code"));
  require(candidates.size()<=200,409,"ALLOCATION_LIMIT","可选批次超过本次分配上限，请先按仓库拆分需求");
  var params=candidates.stream().map(l->l.get("id")).toArray();
  String marks=String.join(",",Collections.nCopies(params.length,"?"));
  List<Map<String,Object>> balances=candidates.isEmpty()?new ArrayList<>():s.rows("select b.*,l.expires_on,l.inspected_at from stock_balance b join material_lot l on l.id=b.lot_id where b.quality_state='PASSED' and l.id in ("+marks+") order by b.id for update of b",params);
  // A lot can have expired while we waited for a balance lock. Recheck at the database clock.
  var validIds=new HashSet<>(s.db.queryForList("select id from material_lot where material_code=? and warehouse_code=? and not frozen and (expires_on is null or expires_on>=clock_timestamp()::date)",UUID.class,req.get("material_code"),req.get("warehouse_code")));
  balances.removeIf(b->!validIds.contains(b.get("lot_id"))||Store.qty(b,"on_hand_qty").compareTo(Store.qty(b,"reserved_qty"))<=0);
  balances.sort(Comparator.comparing((Map<String,Object> b)->Objects.toString(b.get("expires_on"),"9999-12-31")).thenComparing(b->b.get("inspected_at").toString()).thenComparing(b->b.get("lot_id").toString()));
  BigDecimal available=balances.stream().map(b->Store.qty(b,"on_hand_qty").subtract(Store.qty(b,"reserved_qty"))).reduce(ZERO,BigDecimal::add);
  require(available.signum()>0&&(in.allowPartial()||available.compareTo(in.quantity())>=0),409,"STOCK_SHORTAGE","当前合格可分配 "+available.stripTrailingZeros().toPlainString()+"，申请 "+in.quantity().stripTrailingZeros().toPlainString()+"；本次未建立预留");
  BigDecimal allocated=available.min(in.quantity()),left=allocated;UUID id=UUID.randomUUID();
  s.db.update("insert into reservation(id,requirement_id,requested_qty,allocated_qty,status,expires_at,actor_id) values(?,?,?,?,?,case when ?='HELD' then clock_timestamp()+(?*interval '1 second') else null end,?)",id,in.requirementId(),in.quantity(),allocated,in.kind(),in.kind(),in.ttlSeconds()==null?0:in.ttlSeconds(),a.id());
  for(var b:balances){if(left.signum()==0)break;BigDecimal take=Store.qty(b,"on_hand_qty").subtract(Store.qty(b,"reserved_qty")).min(left);int updated=s.db.update("update stock_balance set reserved_qty=reserved_qty+?,version=version+1 where id=? and on_hand_qty-reserved_qty>=?",take,b.get("id"),take);require(updated==1,409,"STOCK_CONFLICT","库存已变化，请核对");s.db.update("insert into reservation_line(id,reservation_id,balance_id,quantity) values(?,?,?,?)",UUID.randomUUID(),id,b.get("id"),take);s.ledger(key,(UUID)b.get("id"),id,"RESERVE",ZERO,take,a.id());left=left.subtract(take);}
  s.db.update("update requirement set version=version+1 where id=?",in.requirementId());s.audit(key,"RESERVATION",id,"CREATE",in.allowPartial()?"明确允许部分预留":"全量预留",a.id());s.event("RESERVATION",id,0,"RESERVATION_CREATED",Map.of("reservationId",id,"allocatedQty",allocated));return detail(a,id);
 });}
 Map<String,Object> lockReservation(Actor a,UUID id){var preview=s.get("reservation",id,false);var req=s.get("requirement",(UUID)preview.get("requirement_id"),true);s.scope(a,req);return s.get("reservation",id,true);}
 List<Map<String,Object>> lockLines(UUID id){
  // All writers acquire requirement -> reservation -> ordered lots -> ordered balances.
  s.rows("select lot.* from material_lot lot where lot.id in(select b.lot_id from reservation_line l join stock_balance b on b.id=l.balance_id where l.reservation_id=?) order by lot.id for share",id);
  return s.rows("select l.*,b.lot_id,b.on_hand_qty,b.reserved_qty,lot.frozen,lot.expires_on from reservation_line l join stock_balance b on b.id=l.balance_id join material_lot lot on lot.id=b.lot_id where l.reservation_id=? order by b.id for update of b,l",id);
 }
 boolean unexpired(UUID id){return Boolean.TRUE.equals(s.db.queryForObject("select expires_at is null or expires_at>clock_timestamp() from reservation where id=?",Boolean.class,id));}
 Object confirm(Actor a,UUID id,Inputs.Action in){a.role("PLANNER","TEAM_LEADER");return commands.execute(a,in.requestId(),"RESERVATION_CONFIRM",Map.of("id",id,"input",in),key->{var r=lockReservation(a,id);Store.version(r,in.version());require("HELD".equals(r.get("status")),409,"STATE_CONFLICT","仅有效临时占用可转正式预留");var lines=lockLines(id);require(unexpired(id),409,"RESERVATION_EXPIRED","临时占用已到期，请等待释放并重新申请");for(var l:lines)require(!Boolean.TRUE.equals(l.get("frozen")),409,"LOT_FROZEN","占用批次已冻结，请释放或处理原因");
  var today=s.db.queryForObject("select clock_timestamp()::date",java.time.LocalDate.class);for(var l:lines)require(l.get("expires_on")==null||!java.time.LocalDate.parse(l.get("expires_on").toString()).isBefore(today),409,"LOT_EXPIRED","占用批次已过期，不能转正式预留");
  s.db.update("update reservation set status='COMMITTED',expires_at=null,version=version+1 where id=?",id);s.audit(key,"RESERVATION",id,"COMMIT",in.reason(),a.id());s.event("RESERVATION",id,Store.version(r)+1,"RESERVATION_COMMITTED",Map.of("reservationId",id));return detail(a,id);
 });}
 Object cancel(Actor a,UUID id,Inputs.Action in){a.role("PLANNER","TEAM_LEADER");return commands.execute(a,in.requestId(),"RESERVATION_CANCEL",Map.of("id",id,"input",in),key->{var r=lockReservation(a,id);Store.version(r,in.version());require(Set.of("HELD","COMMITTED").contains(r.get("status")),409,"STATE_CONFLICT","当前预留已结束");release(r,key,a.id(),"CANCELLED",in.reason());return detail(a,id);});}
 void release(Map<String,Object> r,UUID key,long actor,String state,String reason){UUID id=(UUID)r.get("id");var lines=lockLines(id);for(var l:lines){BigDecimal remaining=Store.qty(l,"quantity").subtract(Store.qty(l,"issued_qty")).subtract(Store.qty(l,"released_qty"));if(remaining.signum()==0)continue;int count=s.db.update("update stock_balance set reserved_qty=reserved_qty-?,version=version+1 where id=? and reserved_qty>=?",remaining,l.get("balance_id"),remaining);require(count==1,409,"BALANCE_MISMATCH","库存预留余额异常，停止释放");s.db.update("update reservation_line set released_qty=released_qty+? where id=?",remaining,l.get("id"));s.ledger(key,(UUID)l.get("balance_id"),id,state,ZERO,remaining.negate(),actor);}
  s.db.update("update reservation set status=?,version=version+1 where id=?",state,id);s.db.update("update requirement set version=version+1 where id=?",r.get("requirement_id"));s.audit(key,"RESERVATION",id,state,reason,actor);s.event("RESERVATION",id,Store.version(r)+1,state,Map.of("reservationId",id));
 }
 Object issue(Actor a,UUID id,Inputs.Issue in){a.role("WAREHOUSE");return commands.execute(a,in.requestId(),"ISSUE",Map.of("id",id,"input",in),key->{
  var r=lockReservation(a,id);Store.version(r,in.version());require("COMMITTED".equals(r.get("status")),409,"STATE_CONFLICT","只有正式预留可以发料");var lines=lockLines(id);require(in.lines().stream().map(Inputs.IssueLine::reservationLineId).distinct().count()==in.lines().size(),400,"DUPLICATE_LINE","同一发料明细不能重复");
  var today=s.db.queryForObject("select clock_timestamp()::date",java.time.LocalDate.class);UUID issue=UUID.randomUUID();s.db.update("insert into material_issue(id,reservation_id,actor_id) values(?,?,?)",issue,id,a.id());
  for(var request:in.lines()){
   var l=lines.stream().filter(x->request.reservationLineId().equals(x.get("id"))).findFirst().orElseThrow(()->new ApiFailure(400,"ISSUE_LINE","发料行不属于此预留"));
   require(!Boolean.TRUE.equals(l.get("frozen")),409,"LOT_FROZEN","材料批次已冻结，本次发料整体回滚");require(l.get("expires_on")==null||!java.time.LocalDate.parse(l.get("expires_on").toString()).isBefore(today),409,"LOT_EXPIRED","材料批次已过期，不能发料");
   BigDecimal qty=request.quantity(),remaining=Store.qty(l,"quantity").subtract(Store.qty(l,"issued_qty")).subtract(Store.qty(l,"released_qty"));require(qty.compareTo(remaining)<=0,409,"ISSUE_LIMIT","本次发料超过预留剩余占用量");
   int count=s.db.update("update stock_balance set on_hand_qty=on_hand_qty-?,reserved_qty=reserved_qty-?,version=version+1 where id=? and on_hand_qty>=? and reserved_qty>=?",qty,qty,l.get("balance_id"),qty,qty);require(count==1,409,"BALANCE_MISMATCH","库存或预留余额异常，停止发料");
   s.db.update("update reservation_line set issued_qty=issued_qty+? where id=?",qty,l.get("id"));s.db.update("insert into issue_line(id,issue_id,reservation_line_id,quantity) values(?,?,?,?)",UUID.randomUUID(),issue,l.get("id"),qty);s.ledger(key,(UUID)l.get("balance_id"),issue,"ISSUE",qty.negate(),qty.negate(),a.id());
  }
  boolean full=s.db.queryForObject("select coalesce(sum(quantity-issued_qty-released_qty),0)=0 from reservation_line where reservation_id=?",Boolean.class,id);s.db.update("update reservation set status=?,version=version+1 where id=?",full?"CLOSED":"COMMITTED",id);s.db.update("update requirement set version=version+1 where id=?",r.get("requirement_id"));s.audit(key,"RESERVATION",id,"ISSUE","按剩余预留分批发料",a.id());s.event("ISSUE",issue,0,"MATERIAL_ISSUED",Map.of("issueId",issue,"reservationId",id));return Map.of("id",issue,"reservation",detail(a,id));
 });}
 Map<String,Object> detail(Actor a,UUID id){var r=s.get("reservation",id,false);var req=s.get("requirement",(UUID)r.get("requirement_id"),false);s.scope(a,req);var result=s.camel(r);result.put("requirement",s.camel(req));result.put("lines",s.publicRows("select l.*,b.lot_id,lot.supplier_lot,lot.frozen,lot.expires_on,lot.location,(l.quantity-l.issued_qty-l.released_qty) as remaining_qty from reservation_line l join stock_balance b on b.id=l.balance_id join material_lot lot on lot.id=b.lot_id where l.reservation_id=? order by lot.expires_on nulls last,lot.inspected_at,lot.id",id));result.put("issues",s.publicRows("select * from material_issue where reservation_id=? order by created_at,id",id));result.put("replacements",s.publicRows("select * from reservation_replacement where source_reservation_id=? or target_reservation_id=? order by created_at,id",id,id));return result;}
 @Scheduled(fixedDelay=2000,initialDelay=10000)public void expire(){if(!migration.ready)return;var ids=s.db.queryForList("select id from reservation where status='HELD' and expires_at<=clock_timestamp() order by expires_at limit 20",UUID.class);for(var id:ids)try{s.tx.executeWithoutResult(tx->{s.db.execute("set local lock_timeout='2s'");var preview=s.get("reservation",id,false);s.get("requirement",(UUID)preview.get("requirement_id"),true);var r=s.get("reservation",id,true);if("HELD".equals(r.get("status"))&&!unexpired(id))release(r,null,0,"EXPIRED","临时占用到期释放；正式工单预留不自动释放");});}catch(org.springframework.dao.CannotAcquireLockException busy){/* Next bounded scan rechecks state; never increments stock twice. */}}
}
