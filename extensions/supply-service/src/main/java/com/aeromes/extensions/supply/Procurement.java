package com.aeromes.extensions.supply;
import org.springframework.stereotype.Service;
import java.util.*;
import java.math.BigDecimal;
import static com.aeromes.extensions.supply.ApiFailure.require;
@Service public class Procurement{
 final Store s;final Commands commands;public Procurement(Store s,Commands commands){this.s=s;this.commands=commands;}
 Object create(Actor a,Inputs.Plan in){a.role("PLANNER");return commands.execute(a,in.requestId(),"PLAN_CREATE",in,key->{
  s.warehouse(a,in.warehouseCode());require(in.lines().stream().map(Inputs.PlanLine::materialCode).distinct().count()==in.lines().size(),400,"DUPLICATE_LINE","同一补料计划不能重复物料");UUID id=UUID.randomUUID();
  s.db.update("insert into replenish_order(id,warehouse_code,supplier,expected_date,status,created_by) values(?,?,?,?,'DRAFT',?)",id,in.warehouseCode(),in.supplier(),in.expectedDate(),a.id());
  for(var line:in.lines()){s.one("select code from material where code=?",line.materialCode());s.db.update("insert into replenish_line(id,order_id,material_code,quantity) values(?,?,?,?)",UUID.randomUUID(),id,line.materialCode(),line.quantity());}
  s.audit(key,"PLAN",id,"CREATE","创建扩展补料计划",a.id());return detail(a,id);
 });}
 Object detail(Actor a,UUID id){var p=s.get("replenish_order",id,false);s.scope(a,p);var out=s.camel(p);out.put("lines",s.publicRows("select l.*,(l.quantity-l.received_qty) as remaining_qty,m.name as material_name,m.unit from replenish_line l join material m on m.code=l.material_code where order_id=? order by material_code",id));out.put("receipts",s.publicRows("select * from receipt where order_id=? order by created_at,id",id));return out;}
 Object approve(Actor a,UUID id,Inputs.Action in){a.role("SUPERVISOR");return commands.execute(a,in.requestId(),"PLAN_APPROVE",Map.of("id",id,"input",in),key->{
  var p=s.get("replenish_order",id,true);s.scope(a,p);Store.version(p,in.version());require("DRAFT".equals(p.get("status")),409,"STATE_CONFLICT","仅草稿补料计划可审批");require(a.admin()||((Number)p.get("created_by")).longValue()!=a.id(),409,"SEPARATION_REQUIRED","计划创建人与审批人须分离");
  s.db.update("update replenish_order set status='APPROVED',approved_by=?,version=version+1 where id=?",a.id(),id);s.audit(key,"PLAN",id,"APPROVE",in.reason(),a.id());return detail(a,id);
 });}
 Object receive(Actor a,UUID id,Inputs.Receipt in){a.role("WAREHOUSE");return commands.execute(a,in.requestId(),"RECEIPT_CREATE",Map.of("id",id,"input",in),key->{
  var p=s.get("replenish_order",id,true);s.scope(a,p);Store.version(p,in.version());require(Set.of("APPROVED","RECEIVING").contains(p.get("status")),409,"STATE_CONFLICT","补料计划尚未批准或已收齐");
  require(in.lines().stream().map(Inputs.ReceiptLine::planLineId).distinct().count()==in.lines().size(),400,"DUPLICATE_LINE","到货行不能重复");
  UUID receipt=UUID.randomUUID();s.db.update("insert into receipt(id,order_id,actor_id) values(?,?,?)",receipt,id,a.id());var lots=new ArrayList<UUID>();
  var today=s.db.queryForObject("select current_date",java.time.LocalDate.class);
  for(var line:in.lines()){
   var plan=s.one("select * from replenish_line where id=? and order_id=? for update",line.planLineId(),id);require(Store.qty(plan,"quantity").subtract(Store.qty(plan,"received_qty")).compareTo(line.quantity())>=0,409,"OVER_RECEIPT","本次到货超过计划剩余数量");
   require(line.expiresOn()==null||!line.expiresOn().isBefore(today),409,"EXPIRED_RECEIPT","到货有效期已过，不能登记为本次可检批次");
   UUID receiptLine=UUID.randomUUID(),lot=UUID.randomUUID();s.db.update("insert into receipt_line(id,receipt_id,plan_line_id,quantity) values(?,?,?,?)",receiptLine,receipt,line.planLineId(),line.quantity());
   s.db.update("insert into material_lot(id,receipt_line_id,material_code,warehouse_code,supplier,supplier_lot,location,quantity,expires_on) values(?,?,?,?,?,?,?,?,?)",lot,receiptLine,plan.get("material_code"),p.get("warehouse_code"),p.get("supplier"),line.supplierLot(),line.location(),line.quantity(),line.expiresOn());
   UUID balance=UUID.randomUUID();s.db.update("insert into stock_balance(id,lot_id,quality_state,on_hand_qty) values(?,?,'WAITING',?)",balance,lot,line.quantity());
   for(var quality:List.of("PASSED","FAILED"))s.db.update("insert into stock_balance(id,lot_id,quality_state) values(?,?,?)",UUID.randomUUID(),lot,quality);
   s.ledger(key,balance,receipt,"RECEIVE",line.quantity(),BigDecimal.ZERO,a.id());s.db.update("update replenish_line set received_qty=received_qty+? where id=?",line.quantity(),line.planLineId());lots.add(lot);
  }
  boolean full=s.db.queryForObject("select count(*)=0 from replenish_line where order_id=? and received_qty<quantity",Boolean.class,id);s.db.update("update replenish_order set status=?,version=version+1 where id=?",full?"RECEIVED":"RECEIVING",id);
  s.audit(key,"PLAN",id,"RECEIVE","登记到货并建立待检库存",a.id());s.event("RECEIPT",receipt,0,"RECEIVED",Map.of("receiptId",receipt,"lotIds",lots));return Map.of("id",receipt,"lotIds",lots,"plan",detail(a,id));
 });}
 Object inspect(Actor a,UUID id,Inputs.Inspect in){a.role("QC");return commands.execute(a,in.requestId(),"LOT_INSPECT",Map.of("id",id,"input",in),key->{
  var lot=s.get("material_lot",id,true);s.scope(a,lot);Store.version(lot,in.version());require(lot.get("inspected_at")==null,409,"ALREADY_INSPECTED","此批次已最终判定，不能重复转入合格库存");
  require(in.passQty().add(in.failQty()).compareTo(Store.qty(lot,"quantity"))==0,409,"QUALITY_TOTAL","合格与不合格数量之和必须等于整笔待检数量");
  var receipt=s.one("select r.actor_id from receipt r join receipt_line l on l.receipt_id=r.id where l.id=?",lot.get("receipt_line_id"));require(a.admin()||((Number)receipt.get("actor_id")).longValue()!=a.id(),409,"SEPARATION_REQUIRED","到货登记与质量签认须由不同人员执行");
  var balances=s.rows("select * from stock_balance where lot_id=? order by id for update",id);UUID quality=UUID.randomUUID();s.db.update("insert into quality_disposition(id,lot_id,pass_qty,fail_qty,inspector_id,reason) values(?,?,?,?,?,?)",quality,id,in.passQty(),in.failQty(),a.id(),in.reason());
  for(var b:balances){String state=(String)b.get("quality_state");BigDecimal delta=state.equals("WAITING")?Store.qty(lot,"quantity").negate():state.equals("PASSED")?in.passQty():in.failQty();if(delta.signum()==0)continue;s.db.update("update stock_balance set on_hand_qty=on_hand_qty+?,version=version+1 where id=?",delta,b.get("id"));s.ledger(key,(UUID)b.get("id"),quality,"INSPECT",delta,BigDecimal.ZERO,a.id());}
  s.db.update("update material_lot set inspected_at=now(),version=version+1 where id=?",id);s.audit(key,"LOT",id,"INSPECT",in.reason(),a.id());s.event("LOT",id,Store.version(lot)+1,"QUALITY_DECIDED",Map.of("lotId",id,"passQty",in.passQty(),"failQty",in.failQty()));return s.camel(s.get("material_lot",id,false));
 });}
 Object freeze(Actor a,UUID id,boolean freeze,Inputs.Action in){a.role("QC");return commands.execute(a,in.requestId(),freeze?"LOT_FREEZE":"LOT_UNFREEZE",Map.of("id",id,"input",in),key->{
  var lot=s.get("material_lot",id,true);s.scope(a,lot);Store.version(lot,in.version());require(Boolean.TRUE.equals(lot.get("frozen"))!=freeze,409,"STATE_CONFLICT",freeze?"批次已冻结":"批次尚未冻结");
  s.db.update("update material_lot set frozen=?,freeze_reason=?,version=version+1 where id=?",freeze,in.reason(),id);
  s.db.update("insert into supply_alert(id,lot_id,kind,status,reason) values(?,?,'QUALITY_FREEZE',?,?) on conflict(lot_id) do update set status=excluded.status,reason=excluded.reason,version=supply_alert.version+1,updated_at=now()",UUID.randomUUID(),id,freeze?"OPEN":"RELEASED",in.reason());
  var snapshot=s.one("select a.id as \"alertId\",a.lot_id as \"lotId\",a.kind,a.status,a.reason,a.version,l.material_code as \"materialCode\",l.warehouse_code as \"warehouseCode\",w.workshop,l.supplier_lot as \"supplierLot\" from supply_alert a join material_lot l on l.id=a.lot_id join warehouse w on w.code=l.warehouse_code where a.lot_id=?",id);
  s.event("SUPPLY_ALERT",(UUID)snapshot.get("alertId"),((Number)snapshot.get("version")).longValue(),"SUPPLY_ALERT_SNAPSHOT",snapshot);
  s.audit(key,"LOT",id,freeze?"FREEZE":"UNFREEZE",in.reason(),a.id());s.event("LOT",id,Store.version(lot)+1,freeze?"LOT_FROZEN":"LOT_UNFROZEN",Map.of("lotId",id,"reason",in.reason()));return s.camel(s.get("material_lot",id,false));
 });}
}
