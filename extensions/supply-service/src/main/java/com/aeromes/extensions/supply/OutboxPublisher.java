package com.aeromes.extensions.supply;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Durable claims and fencing allow crash recovery; a confirmed publish may still be delivered twice. */
@Service public class OutboxPublisher {
 final Store s;final Migration migration;final RabbitLink rabbit;
 static final int MAX_ATTEMPTS=5;
 public OutboxPublisher(Store s,Migration migration,RabbitLink rabbit){this.s=s;this.migration=migration;this.rabbit=rabbit;}
 @Scheduled(fixedDelayString="${messaging.poll-ms:500}") public void tick(){
  if(!migration.ready||!rabbit.enabled)return;
  try{
   recover();
   for(int i=0;i<20;i++){
    var event=claim();if(event==null)return;
    boolean sent=false;
    try{rabbit.publish(RabbitLink.EXCHANGE,event.get("id").toString(),envelope(event));sent=true;}
    catch(Exception ignored){}
    finish(event,sent);if(!sent)return;
   }
  }catch(Exception ignored){/* Database remains authoritative. Unfinished leases are recovered. */}
 }
 void recover(){s.tx.executeWithoutResult(tx->{
  // Match claim/finish lock order (event -> attempt) and keep recovery batches bounded.
  for(var e:s.rows("select id,lease_id from outbox_event where publish_state='IN_FLIGHT' and lease_until<now() order by lease_until,id limit 20 for update skip locked")){
   s.db.update("update message_publish_attempt set outcome='LEASE_EXPIRED',finished_at=now(),error='Delivery uncertain after lease expiry' where event_id=? and lease_id=? and finished_at is null",e.get("id"),e.get("lease_id"));
   s.db.update("update outbox_event set publish_state=case when cycle_attempts>=? then 'DEAD' else 'PENDING' end,lease_id=null,lease_until=null,next_attempt_at=now(),last_error='LEASE_EXPIRED',version=version+1 where id=?",MAX_ATTEMPTS,e.get("id"));
  }
 });}
 Map<String,Object> claim(){return s.tx.execute(tx->{
  var rows=s.rows("select * from outbox_event where publish_state='PENDING' and next_attempt_at<=now() order by next_attempt_at,created_at,id limit 1 for update skip locked");if(rows.isEmpty())return null;
  var e=rows.get(0);UUID lease=UUID.randomUUID();int seq=((Number)e.get("attempt_count")).intValue()+1;
  s.db.update("update outbox_event set publish_state='IN_FLIGHT',lease_id=?,lease_until=now()+interval '30 seconds',attempt_count=?,cycle_attempts=cycle_attempts+1,version=version+1 where id=?",lease,seq,e.get("id"));
  s.db.update("insert into message_publish_attempt(id,event_id,sequence,lease_id) values(?,?,?,?)",UUID.randomUUID(),e.get("id"),seq,lease);
  e.put("lease_id",lease);e.put("cycle_attempts",((Number)e.get("cycle_attempts")).intValue()+1);return e;
 });}
 byte[] envelope(Map<String,Object> e){
  var body=new LinkedHashMap<String,Object>();body.put("eventId",e.get("id"));body.put("source","aeromes-supply");body.put("schemaVersion",1);
  body.put("aggregateType",e.get("aggregate_type"));body.put("aggregateId",e.get("aggregate_id"));body.put("aggregateVersion",e.get("aggregate_version"));
  body.put("eventType",e.get("event_type"));body.put("occurredAt",e.get("created_at"));body.put("data",e.get("payload"));
  return s.encode(body).getBytes(StandardCharsets.UTF_8);
 }
 void finish(Map<String,Object> e,boolean success){s.tx.executeWithoutResult(tx->{
  int cycle=((Number)e.get("cycle_attempts")).intValue();String state=success?"SENT":cycle>=MAX_ATTEMPTS?"DEAD":"PENDING";
  int changed=s.db.update("update outbox_event set publish_state=?,published_at=case when ? then now() else published_at end,next_attempt_at=now()+(? * interval '1 second'),last_error=?,lease_id=null,lease_until=null,version=version+1 where id=? and lease_id=? and publish_state='IN_FLIGHT'",state,success,Math.min(60,1<<cycle),success?null:"BROKER_CONFIRM_OR_CONNECTION_FAILED",e.get("id"),e.get("lease_id"));
  if(changed==1)s.db.update("update message_publish_attempt set outcome=?,error=?,finished_at=now() where event_id=? and lease_id=?",success?"CONFIRMED":state,success?null:"BROKER_CONFIRM_OR_CONNECTION_FAILED",e.get("id"),e.get("lease_id"));
 });}
}
