package com.aeromes.extensions.exceptions;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import java.util.*;

/** Commit inbox/projection or durable failure first, ACK second. Retries never hold a DB lock over AMQP. */
@Service public class SupplyConsumer {
 final Store s;final SupplyInbox inbox;final RabbitLink rabbit;final Migration migration;
 volatile long pauseUntil;
 public SupplyConsumer(Store s,SupplyInbox inbox,RabbitLink rabbit,Migration migration){this.s=s;this.inbox=inbox;this.rabbit=rabbit;this.migration=migration;}
 @Scheduled(fixedDelayString="${messaging.poll-ms:500}") public void tick(){
  if(!migration.ready||!rabbit.enabled||System.currentTimeMillis()<pauseUntil)return;
  try{
   for(int i=0;i<20;i++){
    var msg=rabbit.next();if(msg==null)break;byte[] body=msg.getBody();
    try{inbox.process(body);resolve(body);}
    catch(Exception failure){
     try{record(body,failure);}catch(Exception dbUnavailable){rabbit.requeue(msg.getEnvelope().getDeliveryTag());pauseUntil=System.currentTimeMillis()+3000;return;}
    }
    rabbit.ack(msg.getEnvelope().getDeliveryTag());
   }
   recover();for(int i=0;i<5;i++){var row=claim();if(row==null)break;retry(row);}
   deadCopy();
  }catch(Exception ignored){rabbit.close();rabbit.state="UNAVAILABLE";pauseUntil=System.currentTimeMillis()+3000;}
 }
 void resolve(byte[] body){s.db.update("update message_failure set status='RESOLVED',lease_id=null,lease_until=null,version=version+1,updated_at=now() where body_hash=? and status in ('RETRY','PROCESSING','DEAD')",SupplyEnvelope.bodyHash(body));}
 void record(byte[] body,Exception error){
  String code=error instanceof SupplyEnvelope.Invalid?error.getMessage():"PROJECTION_TEMPORARILY_UNAVAILABLE";
  UUID id=null;try{id=SupplyEnvelope.uuid(SupplyEnvelope.JSON.readTree(body),"eventId");}catch(Exception ignored){}
  UUID eventId=id;
  s.tx.executeWithoutResult(tx->{
   var inserted=s.db.query("insert into message_failure(id,event_id,body,body_hash,status,last_error,next_attempt_at) values(?,?,?,?,?,?,now()+interval '2 seconds') on conflict(body_hash) do nothing returning id",s::row,
    UUID.randomUUID(),eventId,Arrays.copyOf(body,Math.min(body.length,SupplyEnvelope.MAX_BODY)),SupplyEnvelope.bodyHash(body),error instanceof SupplyEnvelope.Invalid?"DEAD":"RETRY",code);
   if(!inserted.isEmpty())s.db.update("insert into message_consume_attempt(id,failure_id,sequence,finished_at,outcome,error) values(?,?,1,now(),?,?)",UUID.randomUUID(),inserted.get(0).get("id"),error instanceof SupplyEnvelope.Invalid?"DEAD":"RETRY",code);
  });
 }
 void recover(){
  s.tx.executeWithoutResult(tx->{
   for(var f:s.db.query("select id,lease_id from message_failure where status='PROCESSING' and lease_until<now() order by lease_until,id limit 20 for update skip locked",s::row)){
    s.db.update("update message_consume_attempt set outcome='LEASE_EXPIRED',finished_at=now(),error='LEASE_EXPIRED' where failure_id=? and lease_id=? and finished_at is null",f.get("id"),f.get("lease_id"));
    s.db.update("update message_failure set status=case when cycle_attempts>=5 then 'DEAD' else 'RETRY' end,lease_id=null,lease_until=null,next_attempt_at=now(),last_error='LEASE_EXPIRED',version=version+1,updated_at=now() where id=?",f.get("id"));
   }
  });
 }
 Map<String,Object> claim(){return s.tx.execute(tx->{
  var rows=s.db.query("select * from message_failure where status='RETRY' and next_attempt_at<=now() order by next_attempt_at,id limit 1 for update skip locked",s::row);
  if(rows.isEmpty())return null;var r=rows.get(0);UUID lease=UUID.randomUUID();
  s.db.update("update message_failure set status='PROCESSING',lease_id=?,lease_until=now()+interval '30 seconds',attempt_count=attempt_count+1,cycle_attempts=cycle_attempts+1,version=version+1,updated_at=now() where id=?",lease,r.get("id"));
  s.db.update("insert into message_consume_attempt(id,failure_id,sequence,lease_id) values(?,?,?,?)",UUID.randomUUID(),r.get("id"),((Number)r.get("attempt_count")).intValue()+1,lease);
  r.put("lease_id",lease);r.put("cycle_attempts",((Number)r.get("cycle_attempts")).intValue()+1);return r;
 });}
 void retry(Map<String,Object> r){
  boolean ok=false,permanent=false;String code=null;byte[] body=(byte[])r.get("body");
  try{inbox.process(body);ok=true;}catch(Exception e){permanent=e instanceof SupplyEnvelope.Invalid;code=permanent?e.getMessage():"PROJECTION_TEMPORARILY_UNAVAILABLE";}
  int cycle=((Number)r.get("cycle_attempts")).intValue();String next=ok?"RESOLVED":permanent||cycle>=5?"DEAD":"RETRY";
  String errorCode=code;
  s.tx.executeWithoutResult(tx->{
   int changed=s.db.update("update message_failure set status=?,last_error=coalesce(?,last_error),next_attempt_at=now()+(? * interval '1 second'),lease_id=null,lease_until=null,version=version+1,updated_at=now() where id=? and lease_id=? and status='PROCESSING'",
    next,errorCode,Math.min(60,1<<cycle),r.get("id"),r.get("lease_id"));
   s.db.update("update message_consume_attempt set outcome=?,error=?,finished_at=now() where failure_id=? and lease_id=? and finished_at is null",changed==1?next:"FENCED",errorCode,r.get("id"),r.get("lease_id"));
  });
 }
 void deadCopy()throws Exception{
  // Publish diagnostics only; the original bounded body stays in the database for audited replay.
  var rows=s.db.query("select id,event_id,body_hash,last_error,attempt_count from message_failure where status='DEAD' and dead_copy_sent_at is null order by created_at,id limit 5",s::row);
  for(var row:rows){
   var copy=new LinkedHashMap<>(s.camel(row));copy.put("source","aeromes-exceptions");rabbit.publish(RabbitLink.DEAD_EXCHANGE,row.get("id").toString(),rabbit.bytes(s.encode(copy)));
   s.db.update("update message_failure set dead_copy_sent_at=now() where id=? and dead_copy_sent_at is null",row.get("id"));
  }
 }
}
