package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

@Service
public class PortfolioRuns {
 private final Store s;
 private final SupplyReadClient supply;
 private final CourseClient course;
 private final Migration migration;
 private final String agentUrl;
 private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
 private final ThreadPoolExecutor worker=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4),r->{var t=new Thread(r,"portfolio-triage");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
 private final ConcurrentMap<UUID,String> grants=new ConcurrentHashMap<>();
 record Start(@NotNull UUID requestId,
              @NotEmpty @Size(max=3) List<@NotNull UUID> requirementIds,
              @Pattern(regexp="[A-Za-z0-9_-]{1,40}") String warehouse,
              @NotBlank @Size(max=500) String goal){}
 public PortfolioRuns(Store s,SupplyReadClient supply,CourseClient course,Migration migration,
                      @Value("${ext.agent-url:http://127.0.0.1:8092}") String agentUrl){
  require(agentUrl.matches("http://127\\.0\\.0\\.1:[0-9]+"),500,"CONFIG","Agent must use fixed loopback URL");
  this.s=s;this.supply=supply;this.course=course;this.migration=migration;this.agentUrl=agentUrl;
 }
 Object board(Actor a,String warehouse,String woNo){return supply.portfolio(a,warehouse,List.of(),woNo);}
 private Map<String,Object> row(UUID id){
  var rows=s.db.query("select * from portfolio_run where id=?",s::row,id);
  return rows.isEmpty()?null:rows.get(0);
 }
 private JsonNode snapshot(Map<String,Object> row){return (JsonNode)row.get("snapshot");}
 private boolean visible(List<String> warehouses,JsonNode snap){
  for(var r:snap.path("records"))if(!warehouses.contains(r.path("warehouseCode").asText()))return false;
  return true;
 }
 private Map<String,Object> publicRun(Map<String,Object> row){var out=s.camel(row);out.remove("inputHash");out.remove("actorId");return out;}
 Object get(Actor a,UUID id){
  var row=row(id);
  require(row!=null&&((Number)row.get("actor_id")).longValue()==a.id(),404,"NOT_FOUND","未找到本人的分诊任务");
  require(visible(supply.warehouses(a),snapshot(row)),403,"SCOPE_DENIED","任务涉及的仓库授权已变化");
  return publicRun(row);
 }
 Object history(Actor a){
  var warehouses=supply.warehouses(a);
  return s.db.query("select id,goal,status,created_at,snapshot from portfolio_run where actor_id=? order by created_at desc,id desc limit 20",s::row,a.id()).stream()
   .filter(r->visible(warehouses,snapshot(r))).map(r->Map.of("id",r.get("id"),"goal",r.get("goal"),"status",r.get("status"),"createdAt",r.get("created_at"))).toList();
 }
 private void same(Actor a,Map<String,Object> row,String hash){
  require(((Number)row.get("actor_id")).longValue()==a.id()&&hash.equals(row.get("input_hash")),409,"REQUEST_CHANGED","相同请求号只能核对原分诊任务");
 }
 Object start(Actor a,Start in){
  require(new HashSet<>(in.requirementIds()).size()==in.requirementIds().size(),400,"PORTFOLIO_SCOPE","请勿重复选择同一项需求");
  require(!in.goal().trim().isEmpty(),400,"PORTFOLIO_GOAL","请填写有效的分诊目标");
  var ids=in.requirementIds().stream().sorted().toList();
  String hash=AnalysisService.sha(s.encode(new Start(in.requestId(),ids,in.warehouse(),in.goal().trim())));
  var old=row(in.requestId());
  if(old!=null){same(a,old,hash);return get(a,in.requestId());}
  var snap=supply.portfolio(a,in.warehouse(),ids);
  require(snap.path("records").isArray()&&snap.path("records").size()==ids.size(),502,"PORTFOLIO_INVALID","供料证据未完整返回");
  boolean inserted=Boolean.TRUE.equals(s.tx.execute(tx->{
   lock("portfolio-id:"+in.requestId());
   var prior=row(in.requestId());if(prior!=null){same(a,prior,hash);return false;}
   lock("portfolio-actor:"+a.id());
   require(s.db.queryForObject("select count(*) from portfolio_run where actor_id=? and status in ('QUEUED','RUNNING')",Integer.class,a.id())==0,
           429,"PORTFOLIO_BUSY","已有一个分诊任务正在运行，请先查看原任务");
   s.db.update("insert into portfolio_run(id,actor_id,input_hash,goal,status,snapshot) values(?,?,?,?,'QUEUED',?::jsonb)",
       in.requestId(),a.id(),hash,in.goal().trim(),s.encode(snap));
   return true;
  }));
  if(inserted)try{worker.execute(()->execute(a,in.requestId(),snap));}
  catch(RejectedExecutionException e){finish(in.requestId(),"INTERRUPTED",Map.of("message","分诊队列已满，没有调用模型。"));}
  return get(a,in.requestId());
 }
 private void lock(String key){s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,key);}
 private void finish(UUID id,String status,Object result){
  s.db.update("update portfolio_run set status=?,result=?::jsonb,finished_at=now() where id=? and status in ('QUEUED','RUNNING')",status,s.encode(result),id);
 }
 Object context(UUID id,String capability){
  require(capability!=null&&capability.startsWith("Triage ")&&capability.length()<100,401,"CAPABILITY_REQUIRED","缺少分诊运行授权");
  String expected=grants.get(id);
  require(expected!=null&&java.security.MessageDigest.isEqual(expected.getBytes(java.nio.charset.StandardCharsets.UTF_8),
      capability.substring(7).getBytes(java.nio.charset.StandardCharsets.UTF_8)),403,"CAPABILITY_INVALID","分诊授权无效");
  require(grants.remove(id,expected),409,"CAPABILITY_USED","本次取证授权已使用");
  var row=row(id);require(row!=null&&"RUNNING".equals(row.get("status")),409,"PORTFOLIO_FENCED","任务已完成或停止");
  var snap=snapshot(row);var choices=PortfolioPolicy.allowed(snap);
  var evidence=new ArrayList<Object>();
  int i=0;
  for(var r:snap.path("records")){
   String ref="R"+(++i);
   evidence.add(Map.of("ref",ref,"priority",r.path("priority"),"dueSignal",r.path("dueSignal"),
     "blockedQty",r.path("blockedQty"),"individualGapQty",r.path("individualGapQty"),"poolGapQty",r.path("poolGapQty"),
     "lateInboundQty",r.path("lateInboundQty"),"allowedActions",choices.get(ref)));
  }
  return Map.of("goal",row.get("goal"),"evidence",evidence);
 }
 private void execute(Actor a,UUID id,JsonNode snap){
  try{
   if(s.db.update("update portfolio_run set status='RUNNING' where id=? and status='QUEUED'",id)!=1)return;
   require(visible(supply.warehouses(a),snap),403,"SCOPE_DENIED","当前仓库授权已变化");
   var fallback=PortfolioPolicy.fallback(snap,"AGENT_UNAVAILABLE_RULE_FALLBACK");
   var decision=fallback;
   String key=UUID.randomUUID().toString()+UUID.randomUUID();grants.put(id,key);
   try{
    var request=HttpRequest.newBuilder(URI.create(agentUrl+"/portfolio/triage")).timeout(Duration.ofSeconds(20))
      .header("Authorization","Triage "+key).header("Content-Type","application/json")
      .POST(HttpRequest.BodyPublishers.ofString(s.encode(Map.of("runId",id)))).build();
    var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
    try(var body=response.body()){
     byte[] bytes=body.readNBytes(8193);
     if(response.statusCode()==200&&bytes.length<=8192)decision=PortfolioPolicy.accept(snap,s.json.readTree(bytes));
    }
   }catch(InterruptedException e){Thread.currentThread().interrupt();throw e;}
   catch(Exception e){decision=PortfolioPolicy.fallback(snap,"UNCERTAIN_NO_AUTO_RETRY");}
   finally{grants.remove(id);}

   int position=Integer.parseInt(decision.get("focus").substring(1))-1;
   var focused=snap.path("records").path(position);
   var result=s.json.createObjectNode();
   result.set("decision",s.json.valueToTree(decision));result.put("checkedAt",Instant.now().toString());
   var trace=result.putArray("trace");
   trace.addObject().put("step","SNAPSHOT").put("message","从同一供料快照核对已选风险、缺口和共享库存。");
   trace.addObject().put("step","SELECT").put("message","根据分诊目标选择 "+decision.get("focus")+" 作为下一项核对重点。");
   try{
    var current=supply.portfolio(a,focused.path("warehouseCode").asText(),List.of(UUID.fromString(focused.path("id").asText()))).path("records").path(0);
    if(!focused.equals(current)){
     result.put("freshness","CHANGED");result.put("message","所选风险依据已变化，请刷新分诊。");
    }else{
     result.put("freshness","MATCHED");
     if("CHECK_SCHEDULE".equals(decision.get("action")))result.set("schedule",schedule(a,focused));
     if("TRACE_FROZEN".equals(decision.get("action"))){
      var evidence=lotEvidence(a,focused);result.set("lotEvidence",evidence);
      if(!"FROZEN_AT_READ".equals(evidence.path("status").asText()))result.put("freshness","CHANGED");
     }
     result.put("message","CHANGED".equals(result.path("freshness").asText())?"源批次状态已变化，请刷新分诊。":"分诊结果已保存；建议只用于组织下一步核对。");
    }
   }catch(ApiFailure e){
    result.put("freshness",e.status==409?"CHANGED":"UNKNOWN");
    result.put("message","无法确认原风险依据仍有效，请刷新并重新核对。");
   }
   result.put("checkedAt",Instant.now().toString());
   trace.addObject().put("step","VERIFY").put("message",result.path("message").asText());
   finish(id,"COMPLETED",result);
  }catch(Exception e){finish(id,"INTERRUPTED",Map.of("message","任务中断，保留原快照；不会自动重发模型请求。"));}
 }
 private JsonNode schedule(Actor a,JsonNode focused){
  ObjectNode out=s.json.createObjectNode().put("status","UNKNOWN").put("collectedAt",Instant.now().toString());
  try{
   var order=course.order(a,focused.path("woNo").asText());
   if(order!=null&&focused.path("woNo").equals(order.path("woNo"))&&focused.path("workshop").equals(order.path("workshop"))
      &&order.path("status").isTextual()&&order.path("status").asText().length()<=40){
    String date=LocalDate.parse(order.path("planEndDate").asText()).toString();
    out.put("status","VERIFIED_AT_READ").put("planEndDate",date).put("orderStatus",order.path("status").asText());
   }
  }catch(CourseClient.CourseFailure|DateTimeException ignored){}
  return out;
 }
 private JsonNode lotEvidence(Actor a,JsonNode focused){
  UUID lot=UUID.fromString(focused.path("frozenLotId").asText());
  var read=supply.workflow(a,lot,"state",0);
  return s.json.valueToTree(Map.of("status",read.path("frozen").asBoolean()?"FROZEN_AT_READ":"CHANGED",
     "lotId",lot,"version",read.path("version"),"collectedAt",Instant.now().toString()));
 }
 @Scheduled(fixedDelay=15000,initialDelay=15000)
 void recover(){if(migration.ready)s.db.update("update portfolio_run set status='INTERRUPTED',finished_at=now() where status in ('QUEUED','RUNNING') and created_at<now()-interval '4 minutes'");}
 @PreDestroy void stop(){worker.shutdownNow();grants.clear();}
}
