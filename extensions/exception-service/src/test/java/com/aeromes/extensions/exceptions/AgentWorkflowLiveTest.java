package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** Isolated PG schema; fake source and launch isolate crash/response/ACL interleavings. */
@EnabledIfEnvironmentVariable(named="EXT_AGENT_LIVE",matches="true")
class AgentWorkflowLiveTest {
 static Store s;static PGSimpleDataSource ds;static String schema;static Migration migration;
 FakeSource source;ControlledRuns runs;AgentRuntime runtime;UUID lot;
 static final Actor OWNER=new Actor(71,"EXT-OWNER",List.of("PLANNER"),"W03","EPHEMERAL-COURSE-TOKEN");
 static final Actor OTHER=new Actor(72,"EXT-OTHER",List.of("PLANNER"),"W03","OTHER-TOKEN");
 @BeforeAll static void setup(){
  ds=new PGSimpleDataSource();ds.setServerNames(new String[]{"127.0.0.1"});ds.setPortNumbers(new int[]{Integer.parseInt(System.getenv().getOrDefault("EXT_DB_PORT","5432"))});ds.setDatabaseName("aeromes_extension_db");ds.setUser("aeromes_ext");ds.setPassword(System.getenv("EXT_DB_PASSWORD"));
  schema="ext_agent_verify_"+UUID.randomUUID().toString().replace("-","");new JdbcTemplate(ds).execute("create schema "+schema);ds.setCurrentSchema(schema+",public");
  s=new Store(new JdbcTemplate(ds),new TransactionTemplate(new DataSourceTransactionManager(ds)),new ObjectMapper().findAndRegisterModules());
  s.tx.executeWithoutResult(tx->{for(int v=1;v<=9;v++)ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(ds),new EncodedResource(new ClassPathResource(String.format("migrations/V%03d.sql",v)),java.nio.charset.StandardCharsets.UTF_8));});
  migration=new Migration(s.db,s.tx,ds);migration.ready=true;
 }
 @AfterAll static void cleanup(){if(ds!=null&&schema!=null&&schema.matches("ext_agent_verify_[0-9a-f]{32}"))new JdbcTemplate(ds).execute("drop schema "+schema+" cascade");}
 @BeforeEach void reset(){s.db.execute("truncate agent_comparison,agent_transition,agent_event,agent_prepared_action,agent_resource,agent_step,agent_run,supply_risk_followup,supply_alert_projection,message_inbox");lot=UUID.randomUUID();source=new FakeSource();runs=new ControlledRuns(source);runtime=new AgentRuntime(runs);}
 @AfterEach void stop(){runs.stop();}
 static class FakeSource extends SupplyReadClient {
  JsonNode comparisonResult;volatile boolean allowed=true,uncertain=false;volatile long alertVersion=1;volatile boolean frozen=true;UUID alert=UUID.randomUUID();long version=1;AtomicInteger applied=new AtomicInteger();Set<UUID> commands=ConcurrentHashMap.newKeySet();
  FakeSource(){super(AgentWorkflowLiveTest.s,"http://127.0.0.1:18094");}
  @Override List<String> warehouses(Actor a){return allowed?List.of("EXT-WH-W03"):List.of();}
  @Override JsonNode workflow(Actor a,UUID id,String kind,int page){if(!allowed)throw new ApiFailure(403,"SCOPE_DENIED","revoked");return s.json.valueToTree(Map.of("id",id,"warehouseCode","EXT-WH-W03","version",version,"frozen",frozen,"alert",List.of(Map.of("id",alert,"version",alertVersion,"status",frozen?"OPEN":"RELEASED"))));}
  @Override JsonNode comparison(Actor a,UUID id){return comparisonResult;}
  @Override JsonNode post(Actor a,String path,Object body){var node=s.json.valueToTree(body);if(commands.add(UUID.fromString(node.path("requestId").asText())))applied.incrementAndGet();if(uncertain)throw new ApiFailure(503,"UNCONFIRMED","response lost");return s.json.valueToTree(Map.of("targetReservationId",UUID.nameUUIDFromBytes("target".getBytes()),"id",UUID.nameUUIDFromBytes("replacement".getBytes())));}
 }
 static class ControlledRuns extends AgentRuns {
  ControlledRuns(FakeSource source){super(AgentWorkflowLiveTest.s,source,AgentWorkflowLiveTest.migration,"http://127.0.0.1:18092");}
  @Override void launch(Actor a,UUID id){UUID lease=UUID.randomUUID();grants.put(id,new Grant(lease,"CAP-"+lease,a));s.db.update("update agent_run set status='RUNNING',lease_id=?,lease_until=now()+interval '90 seconds',version=version+1 where id=? and status='QUEUED'",lease,id);}
 }
 UUID create(){UUID id=UUID.randomUUID();runs.create(OWNER,new AgentRuns.Create(id,lot,"EXT prepare frozen supply","PREPARE"));return id;}
 UUID risk(long v,String status,UUID alert,UUID lot){
  var data=Map.of("alertId",alert,"lotId",lot,"version",v,"kind","QUALITY_FREEZE","status",status,"reason","EXT risk test","materialCode","EXT-M","warehouseCode","EXT-WH-W03","workshop","W03","supplierLot","EXT-L");
  var event=Map.of("eventId",UUID.randomUUID(),"source","aeromes-supply","schemaVersion",1,"aggregateType","SUPPLY_ALERT","aggregateId",alert,"aggregateVersion",v,"eventType","SUPPLY_ALERT_SNAPSHOT","occurredAt","2026-11-18T00:00:00Z","data",data);
  new SupplyInbox(s).process(s.encode(event).getBytes(java.nio.charset.StandardCharsets.UTF_8));
  return "OPEN".equals(status)?s.db.queryForObject("select id from supply_risk_followup where alert_id=? and opened_version=?",UUID.class,alert,v):null;
 }
 @Test void riskStartIsConcurrentIdempotentAndOwnerPrivate()throws Exception{
  var id=risk(1,"OPEN",source.alert,lot);var service=new RiskFollowups(s,source,runs);
  var pool=Executors.newFixedThreadPool(4);
  try{
   var starts=new ArrayList<Future<Object>>();
   for(int i=0;i<4;i++)starts.add(pool.submit(()->service.start(OWNER,id,UUID.randomUUID(),"DIAGNOSE")));
   var ids=new HashSet<String>();
   for(var start:starts){var run=node(start.get(10,TimeUnit.SECONDS));ids.add(run.path("id").asText());assertEquals(id.toString(),run.path("riskFollowupId").asText());}
   assertEquals(1,ids.size());assertEquals(1,s.db.queryForObject("select count(*) from agent_run",Integer.class));
   assertEquals(1,node(service.list(OWNER,"OPEN",null,20)).path("records").path(0).path("myRuns").size());
   assertTrue(node(service.list(OTHER,"OPEN",null,20)).path("records").path(0).path("myRuns").isEmpty());
   risk(2,"RELEASED",source.alert,lot);source.frozen=false;
   assertEquals(ids.iterator().next(),node(service.start(OWNER,id,UUID.randomUUID(),"DIAGNOSE")).path("id").asText());
   assertEquals("RISK_CLOSED",assertThrows(ApiFailure.class,()->service.start(OTHER,id,UUID.randomUUID(),"DIAGNOSE")).code);
   source.allowed=false;
   assertEquals("NOT_FOUND",assertThrows(ApiFailure.class,()->service.start(OWNER,id,UUID.randomUUID(),"DIAGNOSE")).code);
  }finally{pool.shutdownNow();}
 }
 @Test void riskSourceFenceAndRoleApplyBeforeAnyTaskRegistration(){
  var id=risk(1,"OPEN",source.alert,lot);var service=new RiskFollowups(s,source,runs);
  var reader=new Actor(91,"EXT-QC",List.of("QC"),"W03","");
  assertEquals("ROLE_DENIED",assertThrows(ApiFailure.class,()->service.start(reader,id,UUID.randomUUID(),"COMPARE")).code);
  source.alertVersion=3; // Source was released and refrozen before its newer event arrived.
  assertEquals("RISK_SOURCE_CHANGED",assertThrows(ApiFailure.class,()->service.start(OWNER,id,UUID.randomUUID(),"COMPARE")).code);
  assertEquals(0,s.db.queryForObject("select count(*) from agent_run",Integer.class));
 }
 @Test void riskCursorDoesNotSkipRowsWithSameTimestamp(){
  for(int i=0;i<3;i++)risk(1,"OPEN",UUID.randomUUID(),UUID.randomUUID());
  var service=new RiskFollowups(s,source,runs);
  var first=node(service.list(OWNER,"OPEN",null,2));
  var second=node(service.list(OWNER,"OPEN",first.path("nextCursor").asText(),2));
  var ids=new HashSet<String>();first.path("records").forEach(x->ids.add(x.path("id").asText()));second.path("records").forEach(x->ids.add(x.path("id").asText()));
  assertEquals(3,ids.size());assertFalse(second.path("hasMore").asBoolean());
  assertEquals("INVALID_CURSOR",assertThrows(ApiFailure.class,()->service.list(OWNER,"OPEN","!",2)).code);
 }
 long version(UUID id){return ((Number)runs.row(id,false).get("version")).longValue();}
 HttpServletRequest request(UUID id){var grant=runs.grants.get(id);return request(grant.capability(),grant.lease());}
 HttpServletRequest request(String cap,UUID lease){return (HttpServletRequest)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{HttpServletRequest.class},(p,m,args)->m.getName().equals("getHeader")?("Authorization".equals(args[0])?"Run "+cap:"X-Run-Lease".equals(args[0])?lease.toString():null):null);}
 JsonNode node(Object value){return s.json.valueToTree(value);}
 void waiting(UUID id,String status){s.db.update("update agent_run set status=? where id=?",status,id);}
 UUID action(UUID id){UUID a=UUID.randomUUID();s.db.update("insert into agent_prepared_action(id,run_id,generation,reservation_id,proposal_id,plan_hash,proposal_version,command_id,status) values(?,?,0,?,?,'hash',0,?,'READY')",a,id,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID());waiting(id,"WAITING_CONFIRMATION");return a;}
 @Test void createIdempotentAndOwnerOnly(){UUID id=create();runs.create(OWNER,new AgentRuns.Create(id,lot,"EXT prepare frozen supply","PREPARE"));assertEquals(1,s.db.queryForObject("select count(*) from agent_run",Integer.class));assertThrows(ApiFailure.class,()->runs.get(OTHER,id));assertThrows(ApiFailure.class,()->runs.create(OWNER,new AgentRuns.Create(id,lot,"changed","PREPARE")));}
 @Test void warehouseRevocationBlocksOwnerAndRuntime(){UUID id=create();var req=request(id);source.allowed=false;assertThrows(ApiFailure.class,()->runs.get(OWNER,id));assertThrows(ApiFailure.class,()->runtime.context(req,id));}
 @Test void resourceCannotCrossRunOrGeneration(){UUID first=create();var run=runs.row(first,false);UUID handle=runtime.resource(run,"LOT",lot);waiting(first,"COMPLETED");UUID second=create();assertThrows(ApiFailure.class,()->runtime.resolve(runs.row(second,false),node(Map.of("handle",handle)),"LOT"));assertThrows(ApiFailure.class,()->runtime.resolve(run,node(Map.of("handle",handle)),"RESERVATION"));s.db.update("update agent_run set generation=1 where id=?",first);assertThrows(ApiFailure.class,()->runtime.resolve(runs.row(first,false),node(Map.of("handle",handle)),"LOT"));}
 @Test void cancelledLeaseCannotPersistLateCheckpoint(){UUID id=create();var req=request(id);runs.cancel(OWNER,id,new AgentRuns.Transition(UUID.randomUUID(),version(id),null,false));assertThrows(ApiFailure.class,()->runtime.checkpoint(req,id,node(Map.of("state",Map.of("next","finish"),"status","RUNNING"))));assertEquals("CANCELLED",runs.row(id,false).get("status"));}
 @Test void cancelOriginalRequestIsIdempotent(){UUID id=create();var command=new AgentRuns.Transition(UUID.randomUUID(),version(id),null,false);runs.cancel(OWNER,id,command);runs.cancel(OWNER,id,command);assertEquals(1,s.db.queryForObject("select count(*) from agent_event where kind='CANCELLED'",Integer.class));}
 @Test void expiredLeaseIsFencedAndRecoveryRequiresOriginalUser(){UUID id=create();var req=request(id);s.db.update("update agent_run set lease_until=now()-interval '1 second' where id=?",id);assertThrows(ApiFailure.class,()->runtime.context(req,id));runs.recover();assertEquals("NEEDS_AUTH",runs.row(id,false).get("status"));assertThrows(ApiFailure.class,()->runs.resume(OTHER,id,new AgentRuns.Transition(UUID.randomUUID(),version(id),null,false)));}
 @Test void resumeSameTransitionDoesNotRestartAgain(){UUID id=create();waiting(id,"NEEDS_AUTH");var input=new AgentRuns.Transition(UUID.randomUUID(),version(id),null,false);runs.resume(OWNER,id,input);var lease=runs.grants.get(id).lease();runs.resume(OWNER,id,input);assertEquals(lease,runs.grants.get(id).lease());}
 @Test void oldRuntimeCannotWriteAfterNewLease(){UUID id=create();var old=request(id);waiting(id,"NEEDS_AUTH");runs.resume(OWNER,id,new AgentRuns.Transition(UUID.randomUUID(),version(id),null,false));assertThrows(ApiFailure.class,()->runtime.context(old,id));}
 @Test void modelStartedBeforeCrashBecomesUncertainAndIsNotRepeated(){UUID id=create();runtime.model(request(id),id,"begin",node(Map.of("key","route")));var lease=runs.grants.get(id).lease();runs.interrupt(id,lease,"EXT interrupted");assertEquals("UNCERTAIN",s.db.queryForObject("select status from agent_step",String.class));runs.resume(OWNER,id,new AgentRuns.Transition(UUID.randomUUID(),version(id),null,false));var result=node(runtime.model(request(id),id,"begin",node(Map.of("key","route"))));assertEquals("UNCERTAIN",result.path("data").path("status").asText());assertEquals(1,runs.row(id,false).get("model_calls"));}
 @Test void modelCompletedResultIsReusable(){UUID id=create();runtime.model(request(id),id,"begin",node(Map.of("key","route")));runtime.model(request(id),id,"finish",node(Map.of("key","route","result",Map.of("route","IMPACT"))));var result=node(runtime.model(request(id),id,"begin",node(Map.of("key","route"))));assertEquals("IMPACT",result.path("data").path("result").path("route").asText());assertEquals(1,runs.row(id,false).get("model_calls"));}
 @Test void budgetPreventsToolOrModelNetworkCall(){UUID id=create();s.db.update("update agent_run set tool_calls=16,model_calls=4 where id=?",id);assertThrows(ApiFailure.class,()->runtime.model(request(id),id,"begin",node(Map.of("key","route"))));assertThrows(ApiFailure.class,()->runtime.tool(request(id),id,node(Map.of("name","get_lot","key","lot","args",Map.of("handle",UUID.randomUUID())))));assertEquals(0,s.db.queryForObject("select count(*) from agent_step",Integer.class));}
 @Test void noInventoryToolOrArbitraryArgumentsRegistered(){UUID id=create();assertThrows(ApiFailure.class,()->runtime.tool(request(id),id,node(Map.of("name","apply_inventory","key","hack","args",Map.of()))));assertThrows(ApiFailure.class,()->runtime.tool(request(id),id,node(Map.of("name","get_lot","key","hack","args",Map.of("url","http://other")))));}
 @Test void readOnlyUserCannotRequestPreparation(){var reader=new Actor(75,"EXT-READER",List.of("WAREHOUSE"),"W03","token");assertThrows(ApiFailure.class,()->runs.create(reader,new AgentRuns.Create(UUID.randomUUID(),lot,"EXT","PREPARE")));}
 @Test void staleEvidenceSelectionRejectedThenReplanAdvancesGeneration(){UUID id=create();s.db.update("update agent_run set checkpoint=?::jsonb,status='WAITING_INPUT' where id=?",s.encode(Map.of("lot",Map.of("version",1),"evidenceAt","2026-01-01T00:00:00Z","next","stop")),id);assertThrows(ApiFailure.class,()->runs.resume(OWNER,id,new AgentRuns.Transition(UUID.randomUUID(),version(id),UUID.randomUUID(),false)));runs.resume(OWNER,id,new AgentRuns.Transition(UUID.randomUUID(),version(id),null,true));assertEquals(1,runs.row(id,false).get("generation"));}
 @Test void duplicateHumanConfirmHasOneSourceCommandAndOneReceipt()throws Exception{UUID id=create(),action=action(id);var in=new AgentRuns.Confirm(UUID.randomUUID(),action,"hash","EXT signed plan");var pool=Executors.newFixedThreadPool(6);try{var tasks=new ArrayList<Callable<Object>>();for(int i=0;i<6;i++)tasks.add(()->runs.confirm(OWNER,id,in));for(var f:pool.invokeAll(tasks))assertNotNull(f.get());}finally{pool.shutdownNow();}assertEquals(1,source.applied.get());assertEquals(1,s.db.queryForObject("select count(*) from agent_event where kind='EXECUTION_CONFIRMED'",Integer.class));assertEquals("COMPLETED",runs.row(id,false).get("status"));}
 @Test void lostSourceReplyRetainsFixedCommandUntilSameReasonRecovery(){UUID id=create(),action=action(id);var in=new AgentRuns.Confirm(UUID.randomUUID(),action,"hash","EXT original reason");source.uncertain=true;assertThrows(ApiFailure.class,()->runs.confirm(OWNER,id,in));assertEquals("VERIFYING",runs.row(id,false).get("status"));assertThrows(ApiFailure.class,()->runs.confirm(OWNER,id,new AgentRuns.Confirm(UUID.randomUUID(),action,"hash","changed")));source.uncertain=false;runs.confirm(OWNER,id,in);assertEquals(1,source.applied.get());assertEquals("COMPLETED",runs.row(id,false).get("status"));}
 @Test void mismatchedPlanHashAndOtherOwnerCannotExecute(){UUID id=create(),action=action(id);assertThrows(ApiFailure.class,()->runs.confirm(OWNER,id,new AgentRuns.Confirm(UUID.randomUUID(),action,"wrong","EXT")));assertThrows(ApiFailure.class,()->runs.confirm(OTHER,id,new AgentRuns.Confirm(UUID.randomUUID(),action,"hash","EXT")));assertEquals(0,source.applied.get());}
 @Test void checkpointAndEventsContainNoRuntimeCapabilityOrToken(){UUID id=create();var cap=runs.grants.get(id).capability();runtime.checkpoint(request(id),id,node(Map.of("state",Map.of("next","route"),"status","RUNNING","message","EXT saved")));String saved=s.encode(runs.get(OWNER,id));assertFalse(saved.contains(cap));assertFalse(saved.contains(OWNER.token()));assertFalse(saved.contains("leaseId"));}
 record Choice(UUID run,UUID handle,UUID proposal){}
 Choice comparison(){UUID id=UUID.randomUUID();runs.create(OWNER,new AgentRuns.Create(id,lot,"EXT compare fewer lots","COMPARE"));UUID group=UUID.randomUUID(),reservation=UUID.randomUUID(),proposal=UUID.randomUUID();s.db.update("insert into agent_comparison(run_id,generation,comparison_id,reservation_id) values(?,0,?,?)",id,group,reservation);UUID handle=runtime.resource(runs.row(id,false),"PROPOSAL",proposal);source.comparisonResult=node(Map.of("id",group,"options",List.of(Map.of("id",proposal,"effectiveStatus","READY","strategy","MIN_LOTS","version",0,"planHash","choice-hash"))));waiting(id,"WAITING_PLAN");return new Choice(id,handle,proposal);}
 AgentComparisons.Selection selection(Choice c){return new AgentComparisons.Selection(UUID.randomUUID(),version(c.run()),c.handle(),"choice-hash");}
 @Test void choosingPlanCreatesOneActionButDoesNotExecuteInventory(){var c=comparison();var service=new AgentComparisons(runs);var in=selection(c);service.select(OWNER,c.run(),in);service.select(OWNER,c.run(),in);assertEquals("WAITING_CONFIRMATION",runs.row(c.run(),false).get("status"));assertEquals(1,s.db.queryForObject("select count(*) from agent_prepared_action where run_id=?",Integer.class,c.run()));assertEquals(0,source.applied.get());assertEquals(c.proposal(),s.db.queryForObject("select proposal_id from agent_prepared_action where run_id=?",UUID.class,c.run()));}
 @Test void randomHandleOtherOwnerAndWrongHashCannotSelect(){var c=comparison();var service=new AgentComparisons(runs);assertThrows(ApiFailure.class,()->service.select(OTHER,c.run(),selection(c)));assertThrows(ApiFailure.class,()->service.select(OWNER,c.run(),new AgentComparisons.Selection(UUID.randomUUID(),version(c.run()),UUID.randomUUID(),"choice-hash")));assertThrows(ApiFailure.class,()->service.select(OWNER,c.run(),new AgentComparisons.Selection(UUID.randomUUID(),version(c.run()),c.handle(),"different")));assertEquals(0,source.applied.get());assertEquals("WAITING_PLAN",runs.row(c.run(),false).get("status"));}
 @Test void concurrentDifferentSelectionRequestsChooseOnlyOnce()throws Exception{var c=comparison();var service=new AgentComparisons(runs);long version=version(c.run());var pool=Executors.newFixedThreadPool(4);var success=new AtomicInteger();try{var tasks=new ArrayList<Callable<Object>>();for(int i=0;i<4;i++)tasks.add(()->{try{service.select(OWNER,c.run(),new AgentComparisons.Selection(UUID.randomUUID(),version,c.handle(),"choice-hash"));success.incrementAndGet();}catch(ApiFailure e){assertEquals(409,e.status);}return null;});for(var f:pool.invokeAll(tasks))f.get();}finally{pool.shutdownNow();}assertEquals(1,success.get());assertEquals(1,s.db.queryForObject("select count(*) from agent_prepared_action",Integer.class));assertEquals(0,source.applied.get());}
 @Test void unavailablePlanCannotCreateConfirmationCard(){var c=comparison();((com.fasterxml.jackson.databind.node.ObjectNode)source.comparisonResult.path("options").get(0)).put("effectiveStatus","EXPIRED");assertThrows(ApiFailure.class,()->new AgentComparisons(runs).select(OWNER,c.run(),selection(c)));assertEquals(0,s.db.queryForObject("select count(*) from agent_prepared_action",Integer.class));}
 @Test void selectionCannotBeChangedAfterConfirmedPreparation(){var c=comparison();var service=new AgentComparisons(runs);var in=selection(c);service.select(OWNER,c.run(),in);assertThrows(ApiFailure.class,()->service.select(OWNER,c.run(),new AgentComparisons.Selection(in.requestId(),in.version(),in.handle(),"changed")));assertThrows(ApiFailure.class,()->service.select(OWNER,c.run(),new AgentComparisons.Selection(UUID.randomUUID(),version(c.run()),c.handle(),"choice-hash")));}
 @Test void replanInvalidatesPriorGenerationPlanHandle(){var c=comparison();runs.resume(OWNER,c.run(),new AgentRuns.Transition(UUID.randomUUID(),version(c.run()),null,true));assertEquals(1,runs.row(c.run(),false).get("generation"));assertThrows(ApiFailure.class,()->new AgentComparisons(runs).select(OWNER,c.run(),new AgentComparisons.Selection(UUID.randomUUID(),version(c.run()),c.handle(),"choice-hash")));}
 @Test void comparisonSelectionStillRequiresExplicitConfirmAndRecoversLostReply(){var c=comparison();new AgentComparisons(runs).select(OWNER,c.run(),selection(c));var action=s.db.queryForMap("select * from agent_prepared_action where run_id=?",c.run());var in=new AgentRuns.Confirm(UUID.randomUUID(),(UUID)action.get("id"),"choice-hash","EXT human exact choice");source.uncertain=true;assertThrows(ApiFailure.class,()->runs.confirm(OWNER,c.run(),in));assertEquals("VERIFYING",runs.row(c.run(),false).get("status"));source.uncertain=false;runs.confirm(OWNER,c.run(),in);assertEquals(1,source.applied.get());assertEquals("COMPLETED",runs.row(c.run(),false).get("status"));}
 @Test void readOnlyActorCannotCreateComparisonTask(){var actor=new Actor(75,"EXT-READER",List.of("WAREHOUSE"),"W03","");assertThrows(ApiFailure.class,()->runs.create(actor,new AgentRuns.Create(UUID.randomUUID(),lot,"compare","COMPARE")));}
 @Test void modelCannotReuseCompletedToolStep(){UUID id=create();s.db.update("insert into agent_step(id,run_id,generation,step_key,kind,input_hash,status,result) values(?,?,0,'comparison_advice','TOOL','test','COMPLETED','{}')",UUID.randomUUID(),id);assertThrows(ApiFailure.class,()->runtime.model(request(id),id,"begin",node(Map.of("key","comparison_advice"))));}
}
