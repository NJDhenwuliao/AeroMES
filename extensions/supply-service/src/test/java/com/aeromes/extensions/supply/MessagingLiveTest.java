package com.aeromes.extensions.supply;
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
  ds=new PGSimpleDataSource();ds.setServerNames(new String[]{"127.0.0.1"});ds.setPortNumbers(new int[]{Integer.parseInt(System.getenv().getOrDefault("SUPPLY_DB_PORT","5432"))});ds.setDatabaseName("aeromes_supply_db");ds.setUser("aeromes_supply");ds.setPassword(System.getenv("SUPPLY_DB_PASSWORD"));
  var root=new JdbcTemplate(ds);root.execute("create schema "+schema);ds.setCurrentSchema(schema);
  s=new Store(new JdbcTemplate(ds),new TransactionTemplate(new DataSourceTransactionManager(ds)),new ObjectMapper().findAndRegisterModules());
  s.tx.executeWithoutResult(tx->{for(int v=1;v<=6;v++)ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(ds),new EncodedResource(new ClassPathResource(String.format("migrations/V%03d.sql",v)),StandardCharsets.UTF_8));});
  String vhost=System.getenv("EXT_MQ_TEST_VHOST");assertEquals("aeromes_ext_verify",vhost,"Tests require an isolated broker vhost");
  rabbit=new RabbitLink(true,5673,"aeromes_ext",System.getenv("EXT_MQ_PASSWORD"),vhost);
 }
 @AfterAll static void cleanup(){if(rabbit!=null)rabbit.close();if(ds!=null&&schema!=null&&schema.matches("ext_mq_verify_[0-9a-f]{32}"))new JdbcTemplate(ds).execute("drop schema "+schema+" cascade");}
 static HttpServletRequest req(Actor a){return (HttpServletRequest)java.lang.reflect.Proxy.newProxyInstance(MessagingLiveTest.class.getClassLoader(),new Class[]{HttpServletRequest.class},(p,m,args)->m.getName().equals("getAttribute")?a:null);}
 static Actor admin(){return new Actor(1,"EXT-VERIFY",List.of("ADMIN"),"全厂","");}
 static byte[] bytes(String x){return x.getBytes(StandardCharsets.UTF_8);}

 @BeforeEach void reset()throws Exception{s.db.execute("truncate message_replay_action,message_publish_attempt,outbox_event");rabbit.open().queuePurge(RabbitLink.QUEUE);}
 OutboxPublisher publisher(){var migration=new Migration(s,ds);migration.ready=true;return new OutboxPublisher(s,migration,rabbit);}
 UUID add(){UUID id=UUID.randomUUID();s.event("LOT",id,1,"LOT_FROZEN",Map.of("lotId",id,"reason","EXT test"));return (UUID)s.one("select id from outbox_event").get("id");}
 @Test void businessAndEventRollbackTogether(){assertThrows(RuntimeException.class,()->s.tx.execute(tx->{s.db.update("insert into material(code,name,unit) values('EXT-ROLLBACK','EXT test','kg')");add();throw new RuntimeException();}));assertEquals(0,s.db.queryForObject("select count(*) from outbox_event",Integer.class));assertEquals(0,s.db.queryForObject("select count(*) from material where code='EXT-ROLLBACK'",Integer.class));}
 @Test void connectionFailureIsBoundedAndOriginalReplayIsIdempotent(){
  UUID id=add();var bad=new RabbitLink(true,1,"aeromes_ext",System.getenv("EXT_MQ_PASSWORD"),"aeromes_ext_verify");var m=new Migration(s,ds);m.ready=true;var worker=new OutboxPublisher(s,m,bad);
  for(int i=0;i<5;i++){s.db.update("update outbox_event set next_attempt_at=now()");worker.tick();}
  var e=s.one("select * from outbox_event");assertEquals("DEAD",e.get("publish_state"));assertEquals(5,e.get("attempt_count"));assertNull(e.get("published_at"));
  var api=new MessagingEndpoints(s,rabbit);var body=new MessagingEndpoints.Replay(UUID.randomUUID(),Store.version(e),"连接修复后重放");Object first=api.replay(req(admin()),id,body);Object second=api.replay(req(admin()),id,body);assertNotNull(first);assertNotNull(second);assertEquals(1,s.db.queryForObject("select count(*) from message_replay_action",Integer.class));
  assertThrows(ApiFailure.class,()->api.replay(req(admin()),id,new MessagingEndpoints.Replay(body.requestId(),body.version(),"changed")));
  publisher().tick();assertEquals("SENT",s.one("select * from outbox_event").get("publish_state"));assertEquals(6,s.one("select * from outbox_event").get("attempt_count"));bad.close();
 }
 @Test void mandatoryReturnDoesNotCountAsConfirmation()throws Exception{
  rabbit.open().exchangeDeclare("ext.verify.unrouted","direct",true);assertThrows(Exception.class,()->rabbit.publishTo("ext.verify.unrouted","missing",UUID.randomUUID().toString(),bytes("{}")));
  UUID id=add();publisher().tick();assertEquals("SENT",s.one("select * from outbox_event where id=?",id).get("publish_state"));
 }
 @Test void crashAfterConfirmCausesSameEventRedeliveryAndOldLeaseIsFenced()throws Exception{
  UUID id=add();var p=publisher();var first=p.claim();rabbit.publish(RabbitLink.EXCHANGE,id.toString(),p.envelope(first));
  s.db.update("update outbox_event set lease_until=now()-interval '1 second' where id=?",id);
  var restarted=publisher();restarted.recover();var second=restarted.claim();restarted.finish(first,true);assertEquals("IN_FLIGHT",s.one("select * from outbox_event").get("publish_state"));
  rabbit.publish(RabbitLink.EXCHANGE,id.toString(),restarted.envelope(second));restarted.finish(second,true);
  var a=rabbit.next();var b=rabbit.next();assertNotNull(a);assertNotNull(b);assertArrayEquals(a.getBody(),b.getBody());rabbit.ack(a.getEnvelope().getDeliveryTag());rabbit.ack(b.getEnvelope().getDeliveryTag());
  assertEquals("SENT",s.one("select * from outbox_event").get("publish_state"));assertEquals(2,s.db.queryForObject("select count(*) from message_publish_attempt",Integer.class));
 }
 @Test void competingWorkersClaimOnlyOneLease()throws Exception{
  add();var p=publisher();var pool=java.util.concurrent.Executors.newFixedThreadPool(4);try{var futures=new ArrayList<java.util.concurrent.Future<Map<String,Object>>>();for(int i=0;i<8;i++)futures.add(pool.submit(p::claim));int found=0;for(var f:futures)if(f.get()!=null)found++;assertEquals(1,found);}finally{pool.shutdownNow();}
 }
 @Test void disabledBrokerLeavesBusinessAndOutboxAvailable(){
  UUID id=add();var m=new Migration(s,ds);m.ready=true;var disabled=new RabbitLink(false,5673,"x","x","x");new OutboxPublisher(s,m,disabled).tick();
  assertEquals("PENDING",s.one("select * from outbox_event where id=?",id).get("publish_state"));assertEquals(0,s.one("select * from outbox_event where id=?",id).get("attempt_count"));
 }
 @Test void realReceiptInspectionAndFreezeCommitWhilePublisherCannotConnect(){
  var a=admin();var p=new Procurement(s,new Commands(s));String material="EXT-OUTAGE-"+UUID.randomUUID().toString().substring(0,8);
  var quantity=new java.math.BigDecimal("2.0000");
  s.db.update("insert into material(code,name,unit) values(?,'EXT outage business','kg')",material);
  var plan=s.json.valueToTree(p.create(a,new Inputs.Plan(UUID.randomUUID(),"EXT-WH-W03","EXT outage",java.time.LocalDate.now(),List.of(new Inputs.PlanLine(material,quantity)))));
  UUID planId=UUID.fromString(plan.path("id").asText()),lineId=UUID.fromString(plan.path("lines").get(0).path("id").asText());
  p.approve(a,planId,new Inputs.Action(UUID.randomUUID(),0,"EXT approve"));
  var received=s.json.valueToTree(p.receive(a,planId,new Inputs.Receipt(UUID.randomUUID(),1,List.of(new Inputs.ReceiptLine(lineId,quantity,"EXT-OUTAGE","EXT-A01",null)))));
  UUID lot=UUID.fromString(received.path("lotIds").get(0).asText());
  p.inspect(a,lot,new Inputs.Inspect(UUID.randomUUID(),0,quantity,java.math.BigDecimal.ZERO,"EXT QC"));
  p.freeze(a,lot,true,new Inputs.Action(UUID.randomUUID(),1,"EXT broker outage freeze"));
  var balances=s.rows("select * from stock_balance where lot_id=? order by id",lot);
  assertEquals(4,s.db.queryForObject("select count(*) from outbox_event",Integer.class));
  assertEquals(5,s.db.queryForObject("select count(*) from business_command where status='APPLIED'",Integer.class));
  var down=new RabbitLink(true,1,"aeromes_ext",System.getenv("EXT_MQ_PASSWORD"),"aeromes_ext_verify");var migration=new Migration(s,ds);migration.ready=true;
  new OutboxPublisher(s,migration,down).tick();
  assertEquals(balances,s.rows("select * from stock_balance where lot_id=? order by id",lot));assertEquals(true,s.get("material_lot",lot,false).get("frozen"));
  assertEquals(4,s.db.queryForObject("select count(*) from outbox_event where published_at is null",Integer.class));
  s.db.update("update outbox_event set next_attempt_at=now()");publisher().tick();
  assertEquals(4,s.db.queryForObject("select count(*) from outbox_event where publish_state='SENT'",Integer.class));down.close();
  var context=new AnalysisContext(s,new Commands(s));var before=context.context(a,lot);String hash=(String)before.get("sourceHash");
  s.db.update("update outbox_event set publish_state='PENDING',version=version+1");
  assertEquals(hash,context.context(a,lot).get("sourceHash"),"Message metadata must not alter source stock hash");
  assertThrows(ApiFailure.class,()->context.context(new Actor(9,"EXT-OTHER",List.of("OPERATOR"),"W02 装配车间",""),lot));
  p.freeze(a,lot,false,new Inputs.Action(UUID.randomUUID(),2,"EXT release"));
  assertNotEquals(hash,context.context(a,lot).get("sourceHash"),"Lot change must invalidate source hash");
 }
}
