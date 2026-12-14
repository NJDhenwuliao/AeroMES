package com.aeromes.extensions.supply;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.datasource.init.*;
import org.springframework.core.io.*;
import org.springframework.core.io.support.EncodedResource;
import java.util.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="EXT_MESSAGING_LIVE",matches="true")
class ReallocationLiveTest {
 static Store s;static PGSimpleDataSource ds;static String schema;static Inventory stock;static ReallocationService service;static Procurement procurement;
 static Actor admin=new Actor(1,"EXT-ADMIN",List.of("ADMIN"),"全厂","");
 @BeforeAll static void setup(){
  schema="ext_reallocate_"+UUID.randomUUID().toString().replace("-","");
  ds=new PGSimpleDataSource();ds.setServerNames(new String[]{"127.0.0.1"});ds.setPortNumbers(new int[]{Integer.parseInt(System.getenv().getOrDefault("SUPPLY_DB_PORT","5432"))});ds.setDatabaseName("aeromes_supply_db");ds.setUser("aeromes_supply");ds.setPassword(System.getenv("SUPPLY_DB_PASSWORD"));
  new JdbcTemplate(ds).execute("create schema "+schema);ds.setCurrentSchema(schema);
  s=new Store(new JdbcTemplate(ds),new TransactionTemplate(new DataSourceTransactionManager(ds)),new ObjectMapper().findAndRegisterModules());
  s.tx.executeWithoutResult(tx->{for(int i=1;i<=6;i++)ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(ds),new EncodedResource(new ClassPathResource(String.format("migrations/V%03d.sql",i)),java.nio.charset.StandardCharsets.UTF_8));});
  var commands=new Commands(s);stock=new Inventory(s,commands,new Migration(s,ds));procurement=new Procurement(s,commands);service=new ReallocationService(s,commands,stock,new AllocationPlanner());
 }
 @AfterAll static void cleanup(){if(ds!=null&&schema!=null&&schema.matches("ext_reallocate_[a-f0-9]{32}"))new JdbcTemplate(ds).execute("drop schema "+schema+" cascade");}
 static BigDecimal n(String x){return new BigDecimal(x);}
 JsonNode json(Object value){return s.json.valueToTree(value);}
 UUID id(JsonNode x){return UUID.fromString(x.path("id").asText());}
 record Fixture(UUID requirement,UUID reservation,List<UUID> lots){}
 Fixture fixture(String a,String b,String c,String reserve){
  String material="EXT-"+UUID.randomUUID().toString().substring(0,8);s.db.update("insert into material(code,name,unit) values(?,'EXT reallocation','kg')",material);
  UUID requirement=UUID.randomUUID();s.db.update("insert into requirement(id,wo_no,material_code,warehouse_code,workshop,quantity,status,source_snapshot,reason,created_by,approved_by) values(?,? ,?,'EXT-WH-W03','W03 机加车间',30,'APPROVED','{}','EXT test',1,1)",requirement,"EXT-WO-"+requirement.toString().substring(0,8),material);
  var plan=json(procurement.create(admin,new Inputs.Plan(UUID.randomUUID(),"EXT-WH-W03","EXT Supplier",LocalDate.now(),List.of(new Inputs.PlanLine(material,n(a).add(n(b)).add(n(c)))))));
  UUID planId=id(plan),line=UUID.fromString(plan.path("lines").get(0).path("id").asText());procurement.approve(admin,planId,new Inputs.Action(UUID.randomUUID(),0,"EXT approve"));var lots=new ArrayList<UUID>();
  for(String qty:List.of(a,b,c)){
   if(n(qty).signum()==0)continue;var p=s.get("replenish_order",planId,false);
   var receipt=json(procurement.receive(admin,planId,new Inputs.Receipt(UUID.randomUUID(),Store.version(p),List.of(new Inputs.ReceiptLine(line,n(qty),"EXT-L"+lots.size(),"EXT",LocalDate.now().plusDays(10+lots.size()))))));
   UUID lot=UUID.fromString(receipt.path("lotIds").get(0).asText());procurement.inspect(admin,lot,new Inputs.Inspect(UUID.randomUUID(),0,n(qty),BigDecimal.ZERO,"EXT QC"));lots.add(lot);
  }
  var reservation=json(stock.reserve(admin,new Inputs.Reserve(UUID.randomUUID(),requirement,0,n(reserve),false,"COMMITTED",null)));
  return new Fixture(requirement,id(reservation),lots);
 }
 void freeze(UUID lot){procurement.freeze(admin,lot,true,new Inputs.Action(UUID.randomUUID(),Store.version(s.get("material_lot",lot,false)),"EXT frozen"));}
 void issue(UUID reservation,String qty){var r=json(stock.detail(admin,reservation));stock.issue(admin,reservation,new Inputs.Issue(UUID.randomUUID(),r.path("version").asLong(),List.of(new Inputs.IssueLine(UUID.fromString(r.path("lines").get(0).path("id").asText()),n(qty)))));}
 JsonNode preview(Fixture f){return json(service.create(admin,f.reservation(),new ReallocationService.Preview(UUID.randomUUID(),Store.version(s.get("reservation",f.reservation(),false)))));}
 ReallocationService.Apply input(JsonNode p){return new ReallocationService.Apply(UUID.randomUUID(),p.path("version").asLong(),p.path("planHash").asText(),"EXT replace");}
 List<Map<String,Object>> balances(Fixture f){return s.rows("select b.* from stock_balance b join material_lot l on l.id=b.lot_id where l.material_code=(select material_code from requirement where id=?) order by b.id",f.requirement());}
 void invariant(){
  assertTrue(Boolean.TRUE.equals(s.db.queryForObject("select not exists(select 1 from stock_balance b where reserved_qty<0 or reserved_qty>on_hand_qty or on_hand_qty<>(select coalesce(sum(physical_delta),0) from stock_ledger l where l.balance_id=b.id) or reserved_qty<>(select coalesce(sum(reserved_delta),0) from stock_ledger l where l.balance_id=b.id) or reserved_qty<>(select coalesce(sum(quantity-issued_qty-released_qty),0) from reservation_line r where r.balance_id=b.id))",Boolean.class)));
 }
 @Test void atomicReplacementKeepsIssuedHistoryAndReplayAfterExpiry(){
  var f=fixture("5","4","0","5");issue(f.reservation(),"2");freeze(f.lots().get(0));var before=balances(f);var originalIssues=s.rows("select i.* from issue_line i join material_issue m on m.id=i.issue_id where m.reservation_id=?",f.reservation());
  var p=preview(f);assertEquals("READY",p.path("effectiveStatus").asText());assertEquals(before,balances(f),"Preview must not reserve target");
  var in=input(p);var result=json(service.apply(admin,id(p),in));UUID target=UUID.fromString(result.path("targetReservationId").asText());
  assertEquals("3.0000",result.path("quantity").asText());assertEquals("CANCELLED",s.get("reservation",f.reservation(),false).get("status"));assertEquals("COMMITTED",s.get("reservation",target,false).get("status"));
  assertEquals(originalIssues,s.rows("select i.* from issue_line i join material_issue m on m.id=i.issue_id where m.reservation_id=?",f.reservation()));
  assertEquals(0,stock.outstanding(f.requirement()).compareTo(n("5")));
  s.db.update("update reallocation_proposal set expires_at=now()-interval '1 minute' where id=?",id(p));
  assertEquals(result,json(service.apply(admin,id(p),in)));assertEquals(1,s.db.queryForObject("select count(*) from reservation_replacement where proposal_id=?",Integer.class,id(p)));
  assertThrows(ApiFailure.class,()->service.apply(admin,id(p),new ReallocationService.Apply(in.requestId(),in.version(),in.planHash(),"changed")));invariant();
 }
 @Test void healthyOwnHoldingsAreRetainedEvenWhenNoFreeStock(){
  var f=fixture("2","3","1","5");issue(f.reservation(),"1");freeze(f.lots().get(0));var p=preview(f);
  assertEquals("READY",p.path("effectiveStatus").asText());assertEquals(2,p.path("lines").size());
  var kept=p.path("lines").findValuesAsText("keptQty").stream().map(BigDecimal::new).reduce(BigDecimal.ZERO,BigDecimal::add);assertEquals(0,kept.compareTo(n("3")));
  service.apply(admin,id(p),input(p));invariant();assertEquals(0,stock.outstanding(f.requirement()).compareTo(n("5")));
 }
 @Test void shortageBlockedAndExpiredOrChangedTargetsNeverReleaseOldHoldings(){
  var f=fixture("5","1","0","5");freeze(f.lots().get(0));var before=balances(f);var p=preview(f);assertEquals("BLOCKED",p.path("status").asText());assertEquals("4.0000",p.path("shortageQty").asText());assertThrows(ApiFailure.class,()->service.apply(admin,id(p),input(p)));assertEquals(before,balances(f));
  var g=fixture("5","5","0","5");freeze(g.lots().get(0));var ready=preview(g);var saved=balances(g);s.db.update("update reallocation_proposal set expires_at=now()-interval '1 second' where id=?",id(ready));
  assertEquals("EXPIRED",service.detail(admin,id(ready)).get("effectiveStatus"));assertThrows(ApiFailure.class,()->service.apply(admin,id(ready),input(ready)));assertEquals(saved,balances(g));
  var again=preview(g);freeze(g.lots().get(1));assertEquals("STALE",service.detail(admin,id(again)).get("effectiveStatus"));assertThrows(ApiFailure.class,()->service.apply(admin,id(again),input(again)));assertEquals(saved,balances(g));invariant();
 }
 @Test void databaseFailureOnSecondTargetRollsBackAllMutations(){
  var f=fixture("5","1","3","5");issue(f.reservation(),"2");freeze(f.lots().get(0));var p=preview(f);assertEquals(2,p.path("lines").size());var before=balances(f);
  UUID balance=UUID.fromString(p.path("lines").get(1).path("balanceId").asText());long ledger=s.db.queryForObject("select count(*) from stock_ledger",Long.class);
  s.db.execute("create or replace function ext_realloc_fault() returns trigger language plpgsql as $$begin if new.balance_id='"+balance+"'::uuid then raise exception 'EXT injected second allocation failure'; end if;return new;end$$");
  s.db.execute("create trigger ext_realloc_fault before insert on reservation_line for each row execute function ext_realloc_fault()");
  try{assertThrows(org.springframework.dao.DataAccessException.class,()->service.apply(admin,id(p),input(p)));}finally{s.db.execute("drop trigger ext_realloc_fault on reservation_line");}
  assertEquals(before,balances(f));assertEquals(ledger,s.db.queryForObject("select count(*) from stock_ledger",Long.class));assertEquals("COMMITTED",s.get("reservation",f.reservation(),false).get("status"));assertEquals("READY",s.one("select status from reallocation_proposal where id=?",id(p)).get("status"));invariant();
 }
 @Test void duplicateCommandsAndCompetingProposalsExecuteOnce()throws Exception{
  var f=fixture("5","5","0","5");freeze(f.lots().get(0));var p=preview(f);var other=preview(f);var in=input(p);var pool=Executors.newFixedThreadPool(6);
  try{var calls=new ArrayList<Future<JsonNode>>();for(int i=0;i<6;i++)calls.add(pool.submit(()->json(service.apply(admin,id(p),in))));var first=calls.get(0).get();for(var c:calls)assertEquals(first,c.get());}finally{pool.shutdownNow();}
  assertThrows(ApiFailure.class,()->service.apply(admin,id(other),input(other)));assertEquals(1,s.db.queryForObject("select count(*) from reservation_replacement where source_reservation_id=?",Integer.class,f.reservation()));invariant();
 }
 @Test void twoRequirementsCompeteForOneTargetWithoutOverReservation()throws Exception{
  var f=fixture("6","3","0","3");var req=s.get("requirement",f.requirement(),false);UUID q=UUID.randomUUID();s.db.update("insert into requirement(id,wo_no,material_code,warehouse_code,workshop,quantity,status,source_snapshot,reason,created_by) values(?,? ,?,'EXT-WH-W03','W03 机加车间',3,'APPROVED','{}','EXT contention',1)",q,"EXT-"+q,req.get("material_code"));
  var r=json(stock.reserve(admin,new Inputs.Reserve(UUID.randomUUID(),q,0,n("3"),false,"COMMITTED",null)));freeze(f.lots().get(0));var p=preview(f);var g=new Fixture(q,id(r),f.lots());var other=preview(g);
  var pool=Executors.newFixedThreadPool(2);try{
   var futures=List.of(pool.submit(()->attempt(p)),pool.submit(()->attempt(other)));int success=0;for(var future:futures)if(future.get())success++;assertEquals(1,success);
  }finally{pool.shutdownNow();}invariant();
 }
 boolean attempt(JsonNode p){try{service.apply(admin,id(p),input(p));return true;}catch(ApiFailure e){assertEquals(409,e.status);return false;}}
 @Test void sourceIssuingCancelOrFreezeRacesAreSerialized()throws Exception{
  var f=fixture("2","3","1","5");freeze(f.lots().get(0));var p=preview(f);var pool=Executors.newFixedThreadPool(2);
  try{
   var apply=pool.submit(()->attempt(p));var cancel=pool.submit(()->{try{stock.cancel(admin,f.reservation(),new Inputs.Action(UUID.randomUUID(),0,"EXT cancel race"));return true;}catch(ApiFailure e){return false;}});
   boolean a=apply.get(),c=cancel.get();assertTrue(a^c);
  }finally{pool.shutdownNow();}invariant();
  var g=fixture("3","3","0","3");freeze(g.lots().get(0));var proposed=preview(g);var races=Executors.newFixedThreadPool(2);
  try{var apply=races.submit(()->attempt(proposed));var freeze=races.submit(()->freeze(g.lots().get(1)));apply.get();freeze.get();}finally{races.shutdownNow();}invariant();
  var h=fixture("2","3","1","5");freeze(h.lots().get(0));var candidate=preview(h);
  JsonNode healthy=null;for(var row:json(stock.detail(admin,h.reservation())).path("lines"))if(row.path("lotId").asText().equals(h.lots().get(1).toString()))healthy=row;
  UUID healthyLine=UUID.fromString(healthy.path("id").asText());var writers=Executors.newFixedThreadPool(2);
  try{
   var apply=writers.submit(()->attempt(candidate));var issue=writers.submit(()->{try{stock.issue(admin,h.reservation(),new Inputs.Issue(UUID.randomUUID(),0,List.of(new Inputs.IssueLine(healthyLine,n("1")))));return true;}catch(ApiFailure e){return false;}});
   assertTrue(apply.get()^issue.get(),"Issuing advances the source version; exactly one of the original commands may succeed");
  }finally{writers.shutdownNow();}invariant();
 }
 @Test void rolesScopeAndAbandonmentAreChecked(){
  var f=fixture("2","2","0","2");freeze(f.lots().get(0));var p=preview(f);assertThrows(ApiFailure.class,()->service.apply(new Actor(3,"EXT-WORKER",List.of("OPERATOR"),"W03 机加车间",""),id(p),input(p)));
  assertThrows(ApiFailure.class,()->service.detail(new Actor(4,"EXT-OTHER",List.of("PLANNER"),"W02 装配车间",""),id(p)));
  service.cancel(admin,id(p),new Inputs.Action(UUID.randomUUID(),0,"EXT abandon"));assertEquals("CANCELLED",service.detail(admin,id(p)).get("effectiveStatus"));assertThrows(ApiFailure.class,()->service.apply(admin,id(p),input(p)));invariant();
 }
 @Test void previewReplaySurvivesChangedSourceAndTargetExpiryDoesNotRelease(){
  var f=fixture("3","3","0","3");freeze(f.lots().get(0));var request=new ReallocationService.Preview(UUID.randomUUID(),0);
  var p=json(service.create(admin,f.reservation(),request));var before=balances(f);
  s.db.update("update material_lot set expires_on=current_date-1 where id=?",f.lots().get(1));
  assertThrows(ApiFailure.class,()->service.apply(admin,id(p),input(p)));assertEquals(before,balances(f));
  stock.cancel(admin,f.reservation(),new Inputs.Action(UUID.randomUUID(),0,"EXT source cancelled"));
  assertEquals(id(p),id(json(service.create(admin,f.reservation(),request))));invariant();
 }
 @Test void comparisonCapturesOneSnapshotAndOnlyCreatesDrafts(){
  var f=fixture("2","3","8","5");freeze(f.lots().get(0));var before=balances(f);var group=json(service.compare(admin,f.reservation(),new ReallocationService.Preview(UUID.randomUUID(),0)));assertEquals(3,group.path("options").size());assertFalse(group.path("inventoryReserved").asBoolean());
  for(var p:group.path("options")){assertEquals("READY",p.path("effectiveStatus").asText());assertEquals(group.path("sourceSnapshot"),p.path("sourceSnapshot"));assertEquals(group.path("expiresAt"),p.path("expiresAt"));assertEquals(group.path("id").asText(),p.path("comparisonId").asText());assertEquals("5.0000",p.path("metrics").path("quantity").asText());}
  assertEquals(before,balances(f));assertEquals(0,s.db.queryForObject("select count(*) from reservation_replacement where source_reservation_id=?",Integer.class,f.reservation()));assertTrue(group.path("distinctAllocations").asInt()>=2);invariant();
 }
 @Test void comparisonOriginalRequestReplayPreservesGroupAfterSourceChanges(){
  var f=fixture("3","3","3","3");freeze(f.lots().get(0));var input=new ReallocationService.Preview(UUID.randomUUID(),0);var group=json(service.compare(admin,f.reservation(),input));stock.cancel(admin,f.reservation(),new Inputs.Action(UUID.randomUUID(),0,"EXT changed source"));assertEquals(id(group),id(json(service.compare(admin,f.reservation(),input))));assertThrows(ApiFailure.class,()->service.compare(admin,f.reservation(),new ReallocationService.Preview(input.requestId(),1)));invariant();
 }
 @Test void siblingStrategyExecutionsCompeteForSameSourceAndOnlyOneSucceeds()throws Exception{
  var f=fixture("2","3","8","5");freeze(f.lots().get(0));var group=json(service.compare(admin,f.reservation(),new ReallocationService.Preview(UUID.randomUUID(),0)));var options=group.path("options");var pool=Executors.newFixedThreadPool(2);
  try{var a=pool.submit(()->attempt(options.get(0)));var b=pool.submit(()->attempt(options.get(2)));assertTrue(a.get()^b.get());}finally{pool.shutdownNow();}assertEquals(1,s.db.queryForObject("select count(*) from reservation_replacement where source_reservation_id=?",Integer.class,f.reservation()));invariant();
 }
 @Test void equivalentStrategiesAreMarkedAsOneAllocation(){var f=fixture("3","3","0","3");freeze(f.lots().get(0));var group=json(service.compare(admin,f.reservation(),new ReallocationService.Preview(UUID.randomUUID(),0)));assertEquals(1,group.path("distinctAllocations").asInt());assertEquals(3,group.path("options").size());}
 @Test void blockedOrExpiredComparisonCannotReleaseExistingStock(){
  var f=fixture("5","1","0","5");freeze(f.lots().get(0));var before=balances(f);var group=json(service.compare(admin,f.reservation(),new ReallocationService.Preview(UUID.randomUUID(),0)));for(var p:group.path("options")){assertEquals("BLOCKED",p.path("effectiveStatus").asText());assertEquals("4.0000",p.path("shortageQty").asText());assertThrows(ApiFailure.class,()->service.apply(admin,id(p),input(p)));}assertEquals(before,balances(f));
  var g=fixture("3","3","0","3");freeze(g.lots().get(0));var ready=json(service.compare(admin,g.reservation(),new ReallocationService.Preview(UUID.randomUUID(),0)));var saved=balances(g);s.db.update("update reallocation_proposal set expires_at=now()-interval '1 second' where comparison_id=?",id(ready));for(var p:ready.path("options"))assertThrows(ApiFailure.class,()->service.apply(admin,id(p),input(p)));assertEquals(saved,balances(g));invariant();
 }
 @Test void comparisonRequiresRoleAndCurrentWarehouseGrant(){var f=fixture("3","3","0","3");freeze(f.lots().get(0));assertThrows(ApiFailure.class,()->service.compare(new Actor(3,"EXT-READER",List.of("WAREHOUSE"),"W03 机加车间",""),f.reservation(),new ReallocationService.Preview(UUID.randomUUID(),0)));var group=json(service.compare(admin,f.reservation(),new ReallocationService.Preview(UUID.randomUUID(),0)));assertThrows(ApiFailure.class,()->service.comparison(new Actor(4,"EXT-W02",List.of("TEAM_LEADER"),"W02 装配车间",""),id(group)));}
}
