package com.aeromes.extensions.exceptions;
import org.springframework.stereotype.Service;
import java.util.*;
@Service public class SupplyInbox {
 final Store s;
 public SupplyInbox(Store s){this.s=s;}
 String process(byte[] body){
  var e=new SupplyEnvelope(body);
  return s.tx.execute(tx->{
   s.db.execute("set local lock_timeout='3s'");s.db.execute("set local statement_timeout='8s'");
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"supply-inbox:"+e.id);
   var old=s.db.queryForList("select body_hash from message_inbox where event_id=?",e.id);
   if(!old.isEmpty()){if(!e.hash.equals(old.get(0).get("body_hash")))throw new SupplyEnvelope.Invalid("EVENT_ID_CONTENT_COLLISION");return "DUPLICATE";}
   String outcome="RECORDED";
   if(e.type.equals("SUPPLY_ALERT_SNAPSHOT"))outcome=project(e);
   if(e.type.equals("RESERVATION_REPLACED"))outcome=replacement(e);
   s.db.update("insert into message_inbox(event_id,body_hash,event_type,outcome) values(?,?,?,?)",e.id,e.hash,e.type,outcome);return outcome;
  });
 }
 String replacement(SupplyEnvelope e){
  var d=e.data;String hash=SupplyEnvelope.digest(SupplyEnvelope.canonical(d).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
  s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"replacement:"+e.aggregate);
  var old=s.db.queryForList("select payload_hash from reservation_replacement_projection where id=?",e.aggregate);
  if(!old.isEmpty()){if(!hash.equals(old.get(0).get("payload_hash")))throw new SupplyEnvelope.Invalid("REPLACEMENT_CONTENT_COLLISION");return "SAME_VERSION";}
  UUID source=SupplyEnvelope.uuid(d,"sourceReservationId"),target=SupplyEnvelope.uuid(d,"targetReservationId");
  if(!s.db.queryForList("select id from reservation_replacement_projection where source_reservation_id=? or target_reservation_id=?",source,target).isEmpty())throw new SupplyEnvelope.Invalid("REPLACEMENT_CHAIN_COLLISION");
  s.db.update("insert into reservation_replacement_projection(id,event_id,source_reservation_id,target_reservation_id,warehouse_code,material_code,wo_no,quantity,unit,source_lot_ids,target_lot_ids,payload_hash,occurred_at) values(?,?,?,?,?,?,?,?::numeric,?,?::jsonb,?::jsonb,?,?::timestamptz)",e.aggregate,e.id,source,target,d.path("warehouseCode").asText(),d.path("materialCode").asText(),d.path("woNo").asText(),d.path("quantity").asText(),d.path("unit").asText(),s.encode(d.path("sourceLotIds")),s.encode(d.path("targetLotIds")),hash,e.occurred.toString());
  return "REPLACEMENT_PROJECTED";
 }
 String project(SupplyEnvelope e){
  var d=e.data;UUID lot=SupplyEnvelope.uuid(d,"lotId");
  s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"supply-alert:"+e.aggregate);
  var rows=s.db.query("select * from supply_alert_projection where alert_id=? for update",s::row,e.aggregate);
  String hash=SupplyEnvelope.digest(SupplyEnvelope.canonical(d).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
  if(!rows.isEmpty()){
   var p=rows.get(0);
   if(!lot.equals(p.get("lot_id"))||!d.path("warehouseCode").asText().equals(p.get("warehouse_code"))||!d.path("materialCode").asText().equals(p.get("material_code"))||!d.path("workshop").asText().equals(p.get("workshop"))||!d.path("supplierLot").asText().equals(p.get("supplier_lot")))throw new SupplyEnvelope.Invalid("ALERT_IDENTITY_CHANGED");
   long v=((Number)p.get("source_version")).longValue();
   if(e.version<v)return "STALE";
   if(e.version==v){if(!hash.equals(p.get("payload_hash")))throw new SupplyEnvelope.Invalid("ALERT_VERSION_CONTENT_COLLISION");return "SAME_VERSION";}
  }else if(!s.db.queryForList("select alert_id from supply_alert_projection where lot_id=?",lot).isEmpty())throw new SupplyEnvelope.Invalid("LOT_ALERT_COLLISION");
  s.db.update("insert into supply_alert_projection(alert_id,lot_id,warehouse_code,workshop,material_code,supplier_lot,kind,source_status,reason,source_version,last_event_id,payload_hash,source_occurred_at) values(?,?,?,?,?,?,?,?,?,?,?,?,?::timestamptz) on conflict(alert_id) do update set source_status=excluded.source_status,reason=excluded.reason,source_version=excluded.source_version,last_event_id=excluded.last_event_id,payload_hash=excluded.payload_hash,source_occurred_at=excluded.source_occurred_at,projected_at=now()",
   e.aggregate,lot,d.path("warehouseCode").asText(),d.path("workshop").asText(),d.path("materialCode").asText(),d.path("supplierLot").asText(),d.path("kind").asText(),d.path("status").asText(),d.path("reason").asText(),e.version,e.id,hash,e.occurred.toString());
  RiskFollowups.project(s,e);
  return "PROJECTED";
 }
}
