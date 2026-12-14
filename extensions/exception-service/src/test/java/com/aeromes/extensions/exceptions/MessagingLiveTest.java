package com.aeromes.extensions.exceptions;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.nio.charset.StandardCharsets;
import jakarta.servlet.http.HttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="EXT_MESSAGING_LIVE",matches="true")
class MessagingLiveTest {
 static Store s;static PGSimpleDataSource ds;static String schema;static RabbitLink rabbit;
 @BeforeAll static void setup(){
  schema="ext_mq_verify_"+UUID.randomUUID().toString().replace("-","");
  ds=new PGSimpleDataSource();ds.setServerNames(new String[]{"127.0.0.1"});ds.setPortNumbers(new int[]{Integer.parseInt(System.getenv().getOrDefault("EXT_DB_PORT","5432"))});ds.setDatabaseName("aeromes_extension_db");ds.setUser("aeromes_ext");ds.setPassword(System.getenv("EXT_DB_PASSWORD"));
  var root=new JdbcTemplate(ds);root.execute("create schema "+schema);ds.setCurrentSchema(schema);
  s=new Store(new JdbcTemplate(ds),new TransactionTemplate(new DataSourceTransactionManager(ds)),new ObjectMapper().findAndRegisterModules());
  s.tx.executeWithoutResult(tx->{for(int v=1;v<=9;v++)ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(ds),new EncodedResource(new ClassPathResource(String.format("migrations/V%03d.sql",v)),StandardCharsets.UTF_8));});
  String vhost=System.getenv("EXT_MQ_TEST_VHOST");assertEquals("aeromes_ext_verify",vhost,"Tests require an isolated broker vhost");
  rabbit=new RabbitLink(true,5673,"aeromes_ext",System.getenv("EXT_MQ_PASSWORD"),vhost);
 }
 @AfterAll static void cleanup(){if(rabbit!=null)rabbit.close();if(ds!=null&&schema!=null&&schema.matches("ext_mq_verify_[0-9a-f]{32}"))new JdbcTemplate(ds).execute("drop schema "+schema+" cascade");}
 static HttpServletRequest req(Actor a){return (HttpServletRequest)java.lang.reflect.Proxy.newProxyInstance(MessagingLiveTest.class.getClassLoader(),new Class[]{HttpServletRequest.class},(p,m,args)->m.getName().equals("getAttribute")?a:null);}
 static Actor admin(){return new Actor(1,"EXT-VERIFY",List.of("ADMIN"),"全厂","");}
 static byte[] bytes(String x){return x.getBytes(StandardCharsets.UTF_8);}

 @BeforeEach void reset()throws Exception{s.db.execute("truncate message_replay_action,message_consume_attempt,message_failure,message_inbox,supply_alert_projection,reservation_replacement_projection,supply_risk_followup,agent_run,agent_step,agent_resource,agent_prepared_action,agent_event,agent_transition,agent_comparison");rabbit.open().queuePurge(RabbitLink.QUEUE);rabbit.open().queuePurge(RabbitLink.DEAD_QUEUE);}
 SupplyInbox inbox(){return new SupplyInbox(s);}
 SupplyConsumer worker(){var migration=new Migration(s.db,s.tx,ds);migration.ready=true;return new SupplyConsumer(s,inbox(),rabbit,migration);}
 byte[] event(UUID event,UUID alert,UUID lot,long version,String status){
  return bytes(s.encode(Map.of("eventId",event,"source","aeromes-supply","schemaVersion",1,"aggregateType","SUPPLY_ALERT","aggregateId",alert,"aggregateVersion",version,"eventType","SUPPLY_ALERT_SNAPSHOT","occurredAt","2026-11-14T00:00:00Z","data",Map.of("alertId",alert,"lotId",lot,"version",version,"kind","QUALITY_FREEZE","status",status,"reason","EXT test","materialCode","EXT-M1","warehouseCode","EXT-WH-W03","workshop","W03 机加车间","supplierLot","EXT-L1"))));
 }
 void send(byte[] body)throws Exception{rabbit.publish(RabbitLink.EXCHANGE,UUID.randomUUID().toString(),body);}
 void trigger(String table){s.db.execute("create or replace function ext_mq_fail() returns trigger language plpgsql as $$begin raise exception 'EXT injected DB failure'; end$$");s.db.execute("create trigger ext_mq_fault before insert on "+table+" for each row execute function ext_mq_fail()");}
 void dropTrigger(String table){s.db.execute("drop trigger if exists ext_mq_fault on "+table);}
 @Test void duplicateEventCommitsOneInboxAndOneProjection()throws Exception{
  UUID id=UUID.randomUUID();byte[] body=event(id,UUID.randomUUID(),UUID.randomUUID(),1,"OPEN");send(body);send(body);worker().tick();
  assertEquals(1,s.db.queryForObject("select count(*) from message_inbox",Integer.class));assertEquals(1,s.db.queryForObject("select count(*) from supply_alert_projection",Integer.class));assertNull(rabbit.next());
  assertEquals(1,s.db.queryForObject("select count(*) from supply_risk_followup where status='OPEN'",Integer.class));
 }
 @Test void olderFreezeCannotOverrideNewerRelease(){
  UUID alert=UUID.randomUUID(),lot=UUID.randomUUID();var in=inbox();assertEquals("PROJECTED",in.process(event(UUID.randomUUID(),alert,lot,2,"RELEASED")));assertEquals("STALE",in.process(event(UUID.randomUUID(),alert,lot,1,"OPEN")));assertEquals("RELEASED",s.db.queryForObject("select source_status from supply_alert_projection",String.class));
  assertEquals(0,s.db.queryForObject("select count(*) from supply_risk_followup",Integer.class));
 }
 @Test void riskProjectionFailureRollsBackInboxAndProjection(){
  var body=event(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1,"OPEN");
  trigger("supply_risk_followup");
  try{
   assertThrows(org.springframework.dao.DataAccessException.class,()->inbox().process(body));
   assertEquals(0,s.db.queryForObject("select count(*) from message_inbox",Integer.class));
   assertEquals(0,s.db.queryForObject("select count(*) from supply_alert_projection",Integer.class));
  }finally{dropTrigger("supply_risk_followup");}
  assertEquals("PROJECTED",inbox().process(body));
  assertEquals("OPEN",s.db.queryForObject("select status from supply_risk_followup",String.class));
 }
 @Test void releaseAndRefreezeKeepDistinctEpisodesEvenIfDeliveryIsOutOfOrder(){
  UUID alert=UUID.randomUUID(),lot=UUID.randomUUID();var in=inbox();
  in.process(event(UUID.randomUUID(),alert,lot,1,"OPEN"));
  in.process(event(UUID.randomUUID(),alert,lot,3,"OPEN"));
  assertEquals("STALE",in.process(event(UUID.randomUUID(),alert,lot,2,"RELEASED")));
  in.process(event(UUID.randomUUID(),alert,lot,4,"RELEASED"));
  assertEquals(List.of("SUPERSEDED","RELEASED"),s.db.queryForList("select status from supply_risk_followup order by opened_version",String.class));
  assertEquals(0,s.db.queryForObject("select count(*) from agent_run",Integer.class));
 }
 @Test void collisionsAreQuarantinedAndDoNotBlockNormalMessages()throws Exception{
  UUID id=UUID.randomUUID(),alert=UUID.randomUUID(),lot=UUID.randomUUID();send(event(id,alert,lot,1,"OPEN"));send(event(id,alert,lot,1,"RELEASED"));send(event(UUID.randomUUID(),alert,lot,1,"RELEASED"));send(bytes("{"));send(event(UUID.randomUUID(),alert,lot,2,"RELEASED"));worker().tick();
  assertEquals(3,s.db.queryForObject("select count(*) from message_failure where status='DEAD'",Integer.class));assertEquals(2,s.db.queryForObject("select count(*) from message_inbox",Integer.class));assertEquals("RELEASED",s.db.queryForObject("select source_status from supply_alert_projection",String.class));assertNotNull(rabbit.open().basicGet(RabbitLink.DEAD_QUEUE,true));
 }
 @Test void failedFailurePersistenceRequeuesOriginalDelivery()throws Exception{
  byte[] body=event(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1,"OPEN");trigger("message_inbox");trigger("message_failure");
  try{send(body);worker().tick();assertEquals(0,s.db.queryForObject("select count(*) from message_inbox",Integer.class));var msg=rabbit.next();assertNotNull(msg);assertTrue(msg.getEnvelope().isRedeliver());rabbit.requeue(msg.getEnvelope().getDeliveryTag());}finally{dropTrigger("message_inbox");dropTrigger("message_failure");}
  worker().tick();assertEquals(1,s.db.queryForObject("select count(*) from message_inbox",Integer.class));assertNull(rabbit.next());
 }
 @Test void boundedRetryDeadCopyAndAuditedReplayRecoverAfterDatabaseRepair()throws Exception{
  trigger("message_inbox");var w=worker();
  try{send(event(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1,"OPEN"));w.tick();for(int i=0;i<4;i++){s.db.update("update message_failure set next_attempt_at=now()");w.tick();}assertEquals("DEAD",s.db.queryForObject("select status from message_failure",String.class));assertEquals(5,s.db.queryForObject("select attempt_count from message_failure",Integer.class));assertNotNull(rabbit.open().basicGet(RabbitLink.DEAD_QUEUE,true));}finally{dropTrigger("message_inbox");}
  var f=s.db.queryForMap("select * from message_failure");var api=new SupplyEndpoints(s,rabbit,null);UUID id=(UUID)f.get("id");var input=new SupplyEndpoints.Replay(UUID.randomUUID(),((Number)f.get("version")).longValue(),"故障修复");
  api.replay(req(admin()),id,"replay",input);api.replay(req(admin()),id,"replay",input);assertEquals(1,s.db.queryForObject("select count(*) from message_replay_action",Integer.class));w.tick();
  assertEquals("RESOLVED",s.db.queryForObject("select status from message_failure",String.class));assertEquals(1,s.db.queryForObject("select count(*) from message_inbox",Integer.class));assertEquals(6,s.db.queryForObject("select count(*) from message_consume_attempt",Integer.class));
 }
 @Test void leaseRecoveryAndStaleFinishCannotDowngradeResolvedFailure()throws Exception{
  var body=event(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1,"OPEN");var w=worker();w.record(body,new IllegalStateException());s.db.update("update message_failure set next_attempt_at=now()");var old=w.claim();s.db.update("update message_failure set lease_until=now()-interval '1 second'");w.recover();var current=w.claim();assertNotNull(current);w.retry(current);w.retry(old);
  assertEquals("RESOLVED",s.db.queryForObject("select status from message_failure",String.class));assertEquals(1,s.db.queryForObject("select count(*) from message_inbox",Integer.class));
 }
 @Test void manualArchiveAndReplayAreRestricted()throws Exception{
  var w=worker();w.record(bytes("{"),new SupplyEnvelope.Invalid("INVALID_JSON"));var f=s.db.queryForMap("select * from message_failure");var api=new SupplyEndpoints(s,rabbit,null);var input=new SupplyEndpoints.Replay(UUID.randomUUID(),((Number)f.get("version")).longValue(),"确认无效消息");
  assertThrows(ApiFailure.class,()->api.replay(req(new Actor(2,"EXT-WORKER",List.of("OPERATOR"),"W03 机加车间","")),(UUID)f.get("id"),"replay",input));
  api.replay(req(admin()),(UUID)f.get("id"),"archive",input);assertEquals("ARCHIVED",s.db.queryForObject("select status from message_failure",String.class));assertEquals(0,s.db.queryForObject("select count(*) from message_inbox",Integer.class));
 }
 @Test void unavailableSourceNeverFallsBackToGlobalProjectionAccess(){
  var client=new SupplyReadClient(s,"http://127.0.0.1:1");
  var error=assertThrows(ApiFailure.class,()->client.warehouses(admin()));assertEquals(503,error.status);assertEquals("SCOPE_UNAVAILABLE",error.code);
 }
 @Test void replacementEventProjectsOnceAndCannotSilentlyChangeIdentity()throws Exception{
  UUID id=UUID.randomUUID(),event=UUID.randomUUID();var payload=new LinkedHashMap<String,Object>();payload.put("replacementId",id);payload.put("proposalId",UUID.randomUUID());payload.put("sourceReservationId",UUID.randomUUID());payload.put("targetReservationId",UUID.randomUUID());payload.put("warehouseCode","EXT-WH-W03");payload.put("materialCode","EXT-M");payload.put("woNo","EXT-WO");payload.put("unit","kg");payload.put("quantity","3.0000");payload.put("sourceLotIds",List.of(UUID.randomUUID()));payload.put("targetLotIds",List.of(UUID.randomUUID()));
  var envelope=new LinkedHashMap<String,Object>(Map.of("eventId",event,"source","aeromes-supply","schemaVersion",1,"aggregateType","REPLACEMENT","aggregateId",id,"aggregateVersion",0,"eventType","RESERVATION_REPLACED","occurredAt","2026-11-16T00:00:00Z","data",payload));
  byte[] body=bytes(s.encode(envelope));send(body);send(body);worker().tick();
  assertEquals(1,s.db.queryForObject("select count(*) from reservation_replacement_projection",Integer.class));assertEquals(1,s.db.queryForObject("select count(*) from message_inbox",Integer.class));
  envelope.put("eventId",UUID.randomUUID());payload.put("quantity","4.0000");send(bytes(s.encode(envelope)));worker().tick();
  assertEquals("3.0000",s.db.queryForObject("select quantity::text from reservation_replacement_projection",String.class));assertEquals("REPLACEMENT_CONTENT_COLLISION",s.db.queryForObject("select last_error from message_failure",String.class));
 }
}
