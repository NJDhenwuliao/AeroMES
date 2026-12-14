package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.annotation.PreDestroy;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

/** Separate supply analysis lifecycle: immutable evidence, no stock or messaging write capability. */
@Service public class SupplyAnalysisService {
 static final String PROMPT="supply-v0.4.4";
 final Store s;final SupplyReadClient source;final Migration migration;final String agentUrl;
 final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
 final ThreadPoolExecutor workers=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4),r->{var t=new Thread(r,"supply-analysis");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
 record Request(@NotNull UUID requestId,@NotNull @Size(max=1000)String question,UUID proposalId){}
 record Adoption(@NotBlank @Size(max=500)String text){}
 public SupplyAnalysisService(Store s,SupplyReadClient source,Migration migration,@Value("${ext.agent-url:http://127.0.0.1:8092}")String agentUrl){
  require(agentUrl.matches("http://127\\.0\\.0\\.1:[0-9]+"),500,"CONFIG","Agent must use fixed loopback URL");this.s=s;this.source=source;this.migration=migration;this.agentUrl=agentUrl;
 }
 Map<String,Object> job(UUID id){var rows=s.db.query("select * from supply_analysis_job where id=?",s::row,id);require(!rows.isEmpty(),404,"NOT_FOUND","供料分析任务不存在");return rows.get(0);}
 void access(Actor a,Map<String,Object> j){require(source.warehouses(a).contains(j.get("warehouse_code")),403,"SCOPE_DENIED","当前账号不在此分析的仓库授权范围");}
 static boolean reviewer(Actor a){return a.roles().stream().anyMatch(Set.of("ADMIN","SUPERVISOR","PLANNER","WAREHOUSE","QC","TEAM_LEADER")::contains);}
 boolean expired(Map<String,Object> j){return Instant.parse(j.get("created_at").toString()).isBefore(Instant.now().minusSeconds(600));}
 Map<String,Object> get(Actor a,UUID id){
  var j=job(id);access(a,j);var out=s.camel(j);boolean stale=expired(j);String fresh="NOT_CHECKED";
  if("COMPLETED".equals(j.get("status"))&&j.get("adopted_at")==null){
   var current=snapshot(a,j);stale|=!sameEvidence(j,current);fresh="SOURCE_AND_MESSAGES_CHECKED";
  }
  out.put("stale",stale);out.put("freshness",fresh);out.put("canReview",reviewer(a));return out;
 }
 boolean sameEvidence(Map<String,Object> job,JsonNode current){var old=(JsonNode)job.get("snapshot");return Objects.equals(job.get("source_hash"),current.path("sourceHash").asText())&&old.path("messageHash").equals(current.path("messageHash"))&&old.path("proposalHash").equals(current.path("proposalHash"));}
 Map<String,Object> history(Actor a,UUID lot){
  var current=source.context(a,lot);return Map.of("lot",current.path("source").path("lot"),
   "records",s.db.query("select id,status,question,message,created_at,completed_at,adopted_at,proposal_id from supply_analysis_job where lot_id=? order by created_at desc,id desc limit 10",s::row,lot).stream().map(s::camel).toList(),
   "notes",s.db.query("select id,analysis_id,actor_emp,text,source_hash,created_at from supply_review_note where lot_id=? order by created_at desc,id desc limit 20",s::row,lot).stream().map(s::camel).toList(),"canReview",reviewer(a));
 }
 Map<String,Object> create(Actor a,UUID lot,Request input){
  var current=source.context(a,lot);if(input.proposalId()!=null){var p=source.proposal(a,input.proposalId());boolean associated=false;for(var n:p.path("sourceLotIds"))if(n.asText().equals(lot.toString()))associated=true;require(associated,403,"PROPOSAL_SCOPE","此方案不属于当前分析批次");}boolean[] added={false};
  s.tx.executeWithoutResult(tx->{
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"supply-analysis-request:"+input.requestId());
   var existing=s.db.query("select * from supply_analysis_job where id=?",s::row,input.requestId());
   if(!existing.isEmpty()){var old=existing.get(0);require(lot.equals(old.get("lot_id"))&&((Number)old.get("actor_id")).longValue()==a.id()&&input.question().equals(old.get("question"))&&Objects.equals(input.proposalId(),old.get("proposal_id")),409,"ANALYSIS_CHANGED","相同分析请求号只能由原操作人重试原对象与问题");return;}
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"supply-analysis-actor:"+a.id());
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"supply-analysis-lot:"+lot);
   require(s.db.queryForObject("select count(*) from supply_analysis_job where lot_id=? and status in ('QUEUED','RUNNING')",Integer.class,lot)==0,409,"ANALYSIS_ACTIVE","此批次已有分析任务，请查看最近分析");
   require(s.db.queryForObject("select count(*) from supply_analysis_job where actor_id=? and status in ('QUEUED','RUNNING')",Integer.class,a.id())<2,429,"ANALYSIS_BUSY","当前账号供料分析较多，请稍后");
   s.db.update("insert into supply_analysis_job(id,lot_id,warehouse_code,actor_id,question,status,proposal_id) values(?,?,?,?,?,'QUEUED',?)",input.requestId(),lot,current.path("source").path("lot").path("warehouseCode").asText(),a.id(),input.question(),input.proposalId());added[0]=true;
  });
  if(added[0])try{workers.execute(()->analyze(a,input.requestId()));}catch(RejectedExecutionException e){fail(input.requestId(),"分析队列繁忙，未调用模型；请稍后新建分析");}
  return get(a,input.requestId());
 }
 ObjectNode snapshot(Actor a,Map<String,Object> j){
  var current=source.context(a,(UUID)j.get("lot_id"));var root=s.json.createObjectNode();root.put("promptVersion",PROMPT);root.put("question",(String)j.get("question"));root.set("collectedAt",current.path("collectedAt"));root.set("sourceHash",current.path("sourceHash"));
  var src=current.path("source");var evidence=root.putArray("evidence");
  evidence.addObject().put("id","E1").put("tool","get_supply_lot").put("status","ok").set("data",src.path("lot"));
  var stock=s.json.createObjectNode();stock.set("balances",src.path("balances"));stock.set("quality",src.path("quality"));
  evidence.addObject().put("id","E2").put("tool","get_supply_stock_quality").put("status","ok").set("data",stock);
  var impact=s.json.createObjectNode();impact.set("impact",src.path("impact"));impact.set("issues",src.path("issues"));impact.set("replacements",src.path("replacements"));
  evidence.addObject().put("id","E3").put("tool","get_supply_impact").put("status","ok").set("data",impact);
  var messages=s.json.createObjectNode();messages.set("sourceAlert",src.path("alert"));messages.set("events",current.path("events"));messages.set("eventTotal",current.path("eventTotal"));messages.put("collectedAt",Instant.now().toString());
  var projection=s.db.query("select source_status,source_version,last_event_id,source_occurred_at,projected_at from supply_alert_projection where lot_id=?",s::row,j.get("lot_id"));
  messages.set("projection",projection.isEmpty()?s.json.nullNode():s.json.valueToTree(s.camel(projection.get(0))));
  var ids=new ArrayList<Object>();current.path("events").forEach(e->ids.add(UUID.fromString(e.path("id").asText())));
  if(ids.isEmpty()){messages.putArray("inbox");messages.putArray("failures");}
  else{
   String placeholders=String.join(",",Collections.nCopies(ids.size(),"?"));
   messages.set("inbox",s.json.valueToTree(s.db.query("select event_id,event_type,outcome,received_at from message_inbox where event_id in ("+placeholders+") order by received_at,event_id",s::row,ids.toArray()).stream().map(s::camel).toList()));
   messages.set("failures",s.json.valueToTree(s.db.query("select id,event_id,status,attempt_count,last_error,updated_at from message_failure where event_id in ("+placeholders+") order by updated_at desc,id limit 20",s::row,ids.toArray()).stream().map(s::camel).toList()));
  }
  evidence.addObject().put("id","E4").put("tool","get_supply_message_evidence").put("status","ok").set("data",messages);
  var fingerprint=messages.deepCopy();fingerprint.remove("collectedAt");
  root.put("messageHash",SupplyEnvelope.digest(SupplyEnvelope.canonical(fingerprint).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
  if(j.get("proposal_id")!=null){
   var p=source.proposal(a,(UUID)j.get("proposal_id"));boolean associated=false;for(var lot:p.path("sourceLotIds"))if(lot.asText().equals(j.get("lot_id").toString()))associated=true;require(associated,403,"PROPOSAL_SCOPE","方案不属于当前批次");
   evidence.addObject().put("id","E5").put("tool","get_reallocation_proposal").put("status","ok").set("data",p);
   root.put("proposalHash",SupplyEnvelope.digest(SupplyEnvelope.canonical(p).toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
  }
  var procedures=root.putArray("procedures");
  for(var p:s.db.query("select code,version,title,content,effective_from from operating_procedure where active and effective_from<=current_date and applies_to @> '[\"SUPPLY\"]'::jsonb order by ts_rank(to_tsvector('simple',keywords||' '||content),websearch_to_tsquery('simple',?)) desc,code limit 3",s::row,((String)j.get("question")).isBlank()?"supply":j.get("question"))){
   var n=procedures.addObject();n.put("id",p.get("code")+"@"+p.get("version"));n.setAll((ObjectNode)s.json.valueToTree(p));n.put("demo",true);
  }
  return root;
 }
 void analyze(Actor a,UUID id){
  try{
   if(s.db.update("update supply_analysis_job set status='RUNNING' where id=? and status='QUEUED'",id)==0)return;
   var j=job(id);var snap=snapshot(a,j);String encoded=s.encode(snap),hash=AnalysisService.sha(encoded);
   require(encoded.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<240000,502,"SNAPSHOT_TOO_LARGE","分析证据超过限制");
   if(s.db.update("update supply_analysis_job set source_hash=?,snapshot=?::jsonb,snapshot_hash=? where id=? and status='RUNNING'",snap.path("sourceHash").asText(),encoded,hash,id)==0)return;
   var request=HttpRequest.newBuilder(URI.create(agentUrl+"/supply-analyze")).timeout(Duration.ofSeconds(65)).header("Content-Type","application/json").header("Authorization","Bearer "+a.token()).POST(HttpRequest.BodyPublishers.ofString(s.encode(Map.of("jobId",id)))).build();
   var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());byte[] bytes;try(var input=response.body()){bytes=input.readNBytes(262145);}
   require(response.statusCode()==200&&bytes.length<=262144,502,"AGENT_UNAVAILABLE","供料分析服务未完成");
   var result=s.json.readTree(bytes);validate(snap,hash,result);
   s.db.update("update supply_analysis_job set status='COMPLETED',result=?::jsonb,message='供料分析完成，请核对来源后审核',completed_at=now() where id=? and status='RUNNING'",s.encode(result),id);
  }catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();fail(id,"供料分析未完成；请检查当前账号授权或服务后新建分析，未自动重复模型请求");}
 }
 static void validate(JsonNode snapshot,String hash,JsonNode result){
  require(result!=null&&result.isObject()&&PROMPT.equals(result.path("promptVersion").asText())&&hash.equals(result.path("snapshotHash").asText())&&Set.of("rules","llm").contains(result.path("mode").asText()),502,"AGENT_INVALID","供料分析协议或快照摘要不匹配");
  require(result.path("draft").isTextual()&&result.path("draft").asText().length()<=500,502,"AGENT_INVALID","供料草案格式无效");
  var refs=new HashSet<String>();var valid=new HashSet<String>();
  snapshot.path("evidence").forEach(e->{refs.add(e.path("id").asText());if("ok".equals(e.path("status").asText()))valid.add(e.path("id").asText());});
  snapshot.path("procedures").forEach(e->{refs.add(e.path("id").asText());valid.add(e.path("id").asText());});
  Set<String> actions=Set.of("QC_REVIEW","PLAN_REPLACEMENT","TRACE_ISSUED","CHECK_QUALITY","CHECK_EXPIRY","SOURCE_RECHECK","CHECK_SYNC","ADMIN_MESSAGE_REVIEW","CHECK_EVIDENCE","REVIEW_REALLOCATION");
  Set<String> hypotheses=Set.of("QUALITY_HOLD","DOWNSTREAM_IMPACT","SYNC_LAG","DELIVERY_FAILURE");
  for(String group:List.of("facts","hypotheses","actions","unknowns")){
   var rows=result.path(group);require(rows.isArray()&&rows.size()<=20,502,"AGENT_INVALID","供料分析分组无效");
   for(var row:rows){
    require(row.path("text").isTextual()&&row.path("text").asText().length()<=800&&row.path("evidence").isArray()&&!row.path("evidence").isEmpty(),502,"AGENT_INVALID","供料分析缺少引用");
    for(var ref:row.path("evidence"))require((group.equals("unknowns")?refs:valid).contains(ref.asText()),502,"AGENT_INVALID","供料分析引用无效");
    if(group.equals("actions"))require(actions.contains(row.path("code").asText()),502,"AGENT_INVALID","供料建议越界");
    if(group.equals("hypotheses"))require(hypotheses.contains(row.path("code").asText()),502,"AGENT_INVALID","供料假设越界");
   }
  }
 }
 Map<String,Object> context(Actor a,UUID id){
  var j=job(id);access(a,j);require(((Number)j.get("actor_id")).longValue()==a.id()&&"RUNNING".equals(j.get("status"))&&j.get("snapshot_hash")!=null,403,"CONTEXT_DENIED","仅当前任务发起人可读取运行上下文");
  return Map.of("snapshot",j.get("snapshot"),"snapshotHash",j.get("snapshot_hash"));
 }
 Map<String,Object> adopt(Actor a,UUID id,Adoption input){
  require(reviewer(a),403,"REVIEWER_REQUIRED","请由授权计划、仓库、QC或管理人员审核说明");
  var initial=job(id);access(a,initial);
  if(initial.get("adopted_at")!=null){sameAdoption(initial,a,input);return get(a,id);}
  require("COMPLETED".equals(initial.get("status")),409,"ANALYSIS_NOT_READY","分析尚未完成");
  var current=snapshot(a,initial);
  require(!expired(initial)&&sameEvidence(initial,current),409,"ANALYSIS_STALE","供料、方案或消息依据已变化，或超过10分钟，请重新分析；原草案保留");
  s.tx.executeWithoutResult(tx->{
   var j=s.db.query("select * from supply_analysis_job where id=? for update",s::row,id).get(0);
   if(j.get("adopted_at")!=null){sameAdoption(j,a,input);return;}
   require("COMPLETED".equals(j.get("status"))&&!expired(j)&&Objects.equals(j.get("source_hash"),current.path("sourceHash").asText()),409,"ANALYSIS_STALE","分析记录已变化，请重新分析");
   s.db.update("insert into supply_review_note(id,analysis_id,lot_id,warehouse_code,actor_id,actor_emp,text,source_hash) values(?,?,?,?,?,?,?,?)",UUID.randomUUID(),id,j.get("lot_id"),j.get("warehouse_code"),a.id(),a.empNo(),input.text(),j.get("source_hash"));
   s.db.update("update supply_analysis_job set adopted_at=now(),adopted_by=?,adopted_text=? where id=?",a.id(),input.text(),id);
  });return get(a,id);
 }
 void sameAdoption(Map<String,Object> j,Actor a,Adoption input){require(((Number)j.get("adopted_by")).longValue()==a.id()&&input.text().equals(j.get("adopted_text")),409,"ALREADY_ADOPTED","本任务已有审核说明，仅原审核人可核对原内容");}
 void fail(UUID id,String message){s.db.update("update supply_analysis_job set status='FAILED',completed_at=now(),message=? where id=? and status in ('QUEUED','RUNNING')",message,id);}
 @Scheduled(fixedDelay=30000,initialDelay=30000)public void recover(){if(migration.ready)s.db.update("update supply_analysis_job set status='INTERRUPTED',completed_at=now(),message='分析进程中断或执行超时；未自动重复模型请求' where status in ('QUEUED','RUNNING') and created_at<now()-interval '3 minutes'");}
 @PreDestroy public void stop(){workers.shutdownNow();}
}
