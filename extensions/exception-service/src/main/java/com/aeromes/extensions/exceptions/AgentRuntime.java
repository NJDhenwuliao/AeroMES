package com.aeromes.extensions.exceptions;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

/** Internal run capability is fenced by a live lease. No arbitrary URL, SQL, stock-write or replay tool. */
@RestController public class AgentRuntime {
 final AgentRuns runs;final Store s;final SupplyReadClient source;
 @org.springframework.beans.factory.annotation.Autowired(required=false) Knowledge knowledge;
 @org.springframework.beans.factory.annotation.Autowired(required=false) AgentComparisons comparisons;
 public AgentRuntime(AgentRuns runs){this.runs=runs;this.s=runs.s;this.source=runs.source;}
 AgentRuns.Grant auth(HttpServletRequest r,UUID id){String header=Objects.toString(r.getHeader("Authorization"),"");require(header.startsWith("Run ")&&header.length()<100,401,"CAPABILITY_REQUIRED","运行授权缺失");UUID lease;try{lease=UUID.fromString(r.getHeader("X-Run-Lease"));}catch(Exception e){throw new ApiFailure(401,"CAPABILITY_REQUIRED","运行租约缺失");}return runs.grant(id,header.substring(4),lease);}
 Object ok(Object x){return Map.of("code",0,"data",x);}
 @GetMapping("/agent-runtime/{id}")Object context(HttpServletRequest r,@PathVariable UUID id){var grant=auth(r,id);var run=runs.row(id,false);var out=new LinkedHashMap<String,Object>();out.put("id",id);out.put("lotHandle",resource(run,"LOT",(UUID)run.get("lot_id")));out.put("intent",run.get("intent"));out.put("question",run.get("question"));out.put("checkpoint",knowledge==null?run.get("checkpoint"):knowledge.protect(grant.actor(),run.get("warehouse_code").toString(),run.get("checkpoint")));out.put("generation",run.get("generation"));out.put("knowledgeEnabled",knowledge!=null);out.put("comparisonEnabled",comparisons!=null);out.put("investigationVersion",2);if(run.get("risk_followup_id")!=null){var risk=s.db.query("select alert_id,opened_version from supply_risk_followup where id=?",s::row,run.get("risk_followup_id")).get(0);out.put("riskOrigin",s.camel(risk));}out.put("taskGoal",run.get("parent_run_id")==null?run.get("question"):runs.row((UUID)run.get("parent_run_id"),false).get("question"));return ok(out);}
 @PostMapping("/agent-runtime/{id}/knowledge/{operation:search|validate}")Object knowledge(HttpServletRequest r,@PathVariable UUID id,@PathVariable String operation,@RequestBody JsonNode in){var g=auth(r,id);require(knowledge!=null,503,"KB_UNAVAILABLE","知识库未启用");var run=runs.row(id,false);String key=in.path("key").asText();require(key.matches("knowledge_[12]"),400,"KB_STEP","检索步骤无效");if(operation.equals("validate"))return ok(knowledge.validate(g.actor(),run.get("warehouse_code").toString(),in.path("ids")));
  String hash=AnalysisService.sha(s.encode(in));var old=s.db.query("select * from agent_step where run_id=? and generation=? and step_key=?",s::row,id,run.get("generation"),key);if(!old.isEmpty()){require(hash.equals(old.get(0).get("input_hash")),409,"STEP_CHANGED","检索步骤内容已变化");if("COMPLETED".equals(old.get(0).get("status")))return ok(knowledge.protect(g.actor(),run.get("warehouse_code").toString(),old.get(0).get("result")));}
  if(old.isEmpty())s.tx.executeWithoutResult(tx->{var locked=runs.row(id,true);require(g.lease().equals(locked.get("lease_id"))&&"RUNNING".equals(locked.get("status")),409,"RUN_FENCED","运行已停止");require(((Number)locked.get("tool_calls")).intValue()<16,429,"TOOL_BUDGET","工具预算耗尽");s.db.update("insert into agent_step(id,run_id,generation,step_key,kind,input_hash,status) values(?,?,?,?,'TOOL',?,'STARTED')",UUID.randomUUID(),id,run.get("generation"),key,hash);s.db.update("update agent_run set tool_calls=tool_calls+1 where id=?",id);runs.event(id,"TOOL_STARTED","检索当前授权且生效的知识版本",Map.of("tool","search_knowledge"));});
  Object result=knowledge.search(g.actor(),run.get("warehouse_code").toString(),in);auth(r,id);s.tx.executeWithoutResult(tx->{var locked=runs.row(id,true);require(g.lease().equals(locked.get("lease_id"))&&"RUNNING".equals(locked.get("status")),409,"RUN_FENCED","运行已停止");s.db.update("update agent_step set status='COMPLETED',result=?::jsonb,completed_at=now() where run_id=? and generation=? and step_key=?",s.encode(result),id,run.get("generation"),key);runs.event(id,"TOOL_COMPLETED","知识检索结果与版本引用已保存",Map.of("tool","search_knowledge"));});return ok(result);
 }
 UUID resource(Map<String,Object> run,String kind,UUID object){
  UUID handle=UUID.randomUUID();s.db.update("insert into agent_resource(handle,run_id,generation,kind,object_id) values(?,?,?,?,?) on conflict(run_id,generation,kind,object_id) do nothing",handle,run.get("id"),run.get("generation"),kind,object);
  return s.db.queryForObject("select handle from agent_resource where run_id=? and generation=? and kind=? and object_id=?",UUID.class,run.get("id"),run.get("generation"),kind,object);
 }
 UUID resolve(Map<String,Object> run,JsonNode args,String kind){
  UUID handle;try{handle=UUID.fromString(args.path("handle").asText());}catch(Exception e){throw new ApiFailure(400,"TOOL_ARGUMENT","资源句柄无效");}
  var rows=s.db.queryForList("select object_id from agent_resource where handle=? and run_id=? and generation=? and kind=?",handle,run.get("id"),run.get("generation"),kind);
  require(!rows.isEmpty(),403,"RESOURCE_SCOPE","资源不属于本任务当前范围");return (UUID)rows.get(0).get("object_id");
 }
 @PostMapping("/agent-runtime/{id}/tool")Object tool(HttpServletRequest r,@PathVariable UUID id,@RequestBody JsonNode in){
  var grant=auth(r,id);String name=in.path("name").asText(),key=in.path("key").asText();JsonNode args=in.path("args");
  require(Set.of("get_lot","get_impact","trace_issued","get_messages","search_procedures","prepare_reallocation","prepare_comparison").contains(name)&&key.matches("[a-z_.0-9]{1,60}")&&args.isObject(),400,"TOOL_DENIED","工具或参数无效");
  var allowed=new HashSet<>(Set.of("handle"));if(name.equals("get_impact"))allowed.add("page");args.fieldNames().forEachRemaining(k->require(allowed.contains(k),400,"TOOL_ARGUMENT","工具包含未知参数"));
  var run=runs.row(id,false);String hash=AnalysisService.sha(s.encode(in));var old=s.db.query("select * from agent_step where run_id=? and generation=? and step_key=?",s::row,id,run.get("generation"),key);
  if(!old.isEmpty()){var step=old.get(0);require(hash.equals(step.get("input_hash"))&&"TOOL".equals(step.get("kind")),409,"STEP_CHANGED","步骤内容不能修改");if("COMPLETED".equals(step.get("status")))return ok(step.get("result"));}
  if(old.isEmpty())s.tx.executeWithoutResult(tx->{var locked=runs.row(id,true);require("RUNNING".equals(locked.get("status"))&&grant.lease().equals(locked.get("lease_id")),409,"RUN_FENCED","运行已停止");require(((Number)locked.get("tool_calls")).intValue()<16,429,"TOOL_BUDGET","工具调用已达16次上限");s.db.update("insert into agent_step(id,run_id,generation,step_key,kind,input_hash,status) values(?,?,?,?,'TOOL',?,'STARTED')",UUID.randomUUID(),id,run.get("generation"),key,hash);s.db.update("update agent_run set tool_calls=tool_calls+1 where id=?",id);runs.event(id,"TOOL_STARTED",toolLabel(name),Map.of("tool",name));});
  Actor a=grant.actor();UUID lot=(UUID)run.get("lot_id");Object data;
  if(name.equals("prepare_comparison")){
   require(comparisons!=null,503,"COMPARISON_UNAVAILABLE","比较服务未启用");UUID reservation=resolve(run,args,"RESERVATION");try{if(run.get("risk_followup_id")!=null)RiskFollowups.checkRunSource(s,run,source.workflow(a,(UUID)run.get("lot_id"),"state",0));data=comparisons.prepare(a,run,reservation,key);}catch(ApiFailure e){if(e.status!=409)throw e;data=Map.of("effectiveStatus","BLOCKED","blockCode",e.code,"blockReason",e.getMessage());}
  }else if(name.equals("prepare_reallocation")){
   require("PREPARE".equals(run.get("intent")),403,"DRAFT_INTENT","诊断任务没有生成方案的授权");
   UUID reservation=resolve(run,args,"RESERVATION");var detail=source.reservation(a,reservation);boolean linked=false;for(var line:detail.path("lines"))if(line.path("lotId").asText().equals(lot.toString()))linked=true;require(linked,403,"RESOURCE_SCOPE","此预留不再关联任务批次");
   UUID command=UUID.nameUUIDFromBytes((id+":"+run.get("generation")+":proposal").getBytes(java.nio.charset.StandardCharsets.UTF_8));
   var saved=s.db.query("select result from agent_step where run_id=? and generation=? and step_key=?",s::row,id,run.get("generation"),key).get(0).get("result");
   JsonNode previewInput=saved instanceof JsonNode node&&node.has("previewInput")?node.path("previewInput"):s.json.valueToTree(Map.of("requestId",command,"version",detail.path("version").asLong()));
   if(saved==null)s.db.update("update agent_step set result=?::jsonb where run_id=? and generation=? and step_key=? and status='STARTED'",s.encode(Map.of("previewInput",previewInput)),id,run.get("generation"),key);
   try{
    var proposal=source.post(a,"/supply-api/reservations/"+reservation+"/reallocation-proposals",previewInput);
    proposal=source.proposal(a,UUID.fromString(proposal.path("id").asText()));
    if("READY".equals(proposal.path("effectiveStatus").asText())){
     UUID action=UUID.nameUUIDFromBytes((id+":"+run.get("generation")+":action").getBytes(java.nio.charset.StandardCharsets.UTF_8));
     s.db.update("insert into agent_prepared_action(id,run_id,generation,reservation_id,proposal_id,plan_hash,proposal_version,command_id,status) values(?,?,?,?,?,?,?,?,'READY') on conflict(run_id,generation) do nothing",action,id,run.get("generation"),reservation,UUID.fromString(proposal.path("id").asText()),proposal.path("planHash").asText(),proposal.path("version").asLong(),UUID.nameUUIDFromBytes((action+":apply").getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }
    data=proposal;
   }catch(ApiFailure e){if(e.status!=409)throw e;data=Map.of("effectiveStatus","BLOCKED","blockCode",e.code,"blockReason",e.getMessage(),"sourceReservationId",reservation);}
  }else if(name.equals("search_procedures")){
   resolve(run,args,"LOT");data=s.db.query("select code,version,title,content from operating_procedure where active and effective_from<=current_date and applies_to @> '[\"SUPPLY\"]'::jsonb order by code limit 3",s::row).stream().map(s::camel).toList();
  }else{
   require(lot.equals(resolve(run,args,"LOT")),403,"RESOURCE_SCOPE","工具对象与当前批次不符");
   if(name.equals("get_lot")){var state=(ObjectNode)source.workflow(a,lot,"state",0);var projections=s.db.query("select source_status,source_version,projected_at from supply_alert_projection where lot_id=?",s::row,lot);state.set("projection",projections.isEmpty()?s.json.nullNode():s.json.valueToTree(s.camel(projections.get(0))));data=state;}
   else if(name.equals("get_impact")){
    require(!args.has("page")||args.path("page").isInt(),400,"TOOL_ARGUMENT","页码必须为整数");int page=args.path("page").asInt();var impact=(ObjectNode)source.workflow(a,lot,"impact",page);
    for(var item:impact.path("records")){UUID reservation=UUID.fromString(item.path("reservationId").asText());((ObjectNode)item).put("handle",resource(run,"RESERVATION",reservation).toString());}data=impact;
   }else if(name.equals("trace_issued"))data=source.workflow(a,lot,"issued",0);
   else{
    var events=(ObjectNode)source.workflow(a,lot,"events",0);var ids=new ArrayList<Object>();events.path("events").forEach(e->ids.add(UUID.fromString(e.path("id").asText())));
    events.set("inbox",s.json.valueToTree(ids.isEmpty()?List.of():s.db.query("select event_id,outcome from message_inbox where event_id in("+String.join(",",Collections.nCopies(ids.size(),"?"))+")",s::row,ids.toArray()).stream().map(s::camel).toList()));data=events;
   }
  }
  // A late worker cannot checkpoint a result after cancellation or lease replacement.
  auth(r,id);var result=Map.of("evidenceId","E-"+key,"tool",name,"data",data,"collectedAt",java.time.Instant.now().toString());
  s.tx.executeWithoutResult(tx->{var locked=runs.row(id,true);require("RUNNING".equals(locked.get("status"))&&grant.lease().equals(locked.get("lease_id")),409,"RUN_FENCED","运行已停止");s.db.update("update agent_step set status='COMPLETED',result=?::jsonb,completed_at=now() where run_id=? and generation=? and step_key=?",s.encode(result),id,run.get("generation"),key);runs.event(id,"TOOL_COMPLETED",toolLabel(name)+" · 已保存证据",Map.of("tool",name,"evidenceId","E-"+key));});return ok(result);
 }
 String toolLabel(String name){return switch(name){case "get_lot"->"核对源批次状态";case "get_impact"->"查询受影响预留";case "trace_issued"->"追溯已发料去向";case "get_messages"->"核对关联消息与投影";case "search_procedures"->"读取有效演示规程";case "prepare_comparison"->"同一快照试算三种换批策略";default->"生成固定预留换批试算";};}
 @PostMapping("/agent-runtime/{id}/model/{operation:begin|finish}")Object model(HttpServletRequest r,@PathVariable UUID id,@PathVariable String operation,@RequestBody JsonNode in){
  auth(r,id);var run=runs.row(id,false);String key=in.path("key").asText();require(Set.of("route","evidence_route","answer_1","answer_2","comparison_advice").contains(key),400,"MODEL_STEP","模型步骤无效");
  return ok(s.tx.execute(tx->{
   var locked=runs.row(id,true);var rows=s.db.query("select * from agent_step where run_id=? and generation=? and step_key=? for update",s::row,id,run.get("generation"),key);
   require("RUNNING".equals(locked.get("status"))&&Objects.equals(locked.get("lease_id"),run.get("lease_id")),409,"RUN_FENCED","运行已停止");
   if(operation.equals("begin")){
    if(s.db.queryForObject("select count(*) from agent_step where run_id=? and kind='MODEL' and status='UNCERTAIN'",Integer.class,id)>0)return Map.of("status","UNCERTAIN");
    if(!rows.isEmpty()){var step=rows.get(0);require("MODEL".equals(step.get("kind")),409,"STEP_KIND","模型步骤不能复用工具结果");if("STARTED".equals(step.get("status"))){s.db.update("update agent_step set status='UNCERTAIN',completed_at=now() where id=?",step.get("id"));step.put("status","UNCERTAIN");}return s.camel(step);}
    require(((Number)locked.get("model_calls")).intValue()<4,429,"MODEL_BUDGET","本任务模型调用已达4次上限");
    s.db.update("insert into agent_step(id,run_id,generation,step_key,kind,input_hash,status) values(?,?,?,?,'MODEL',?,'STARTED')",UUID.randomUUID(),id,run.get("generation"),key,AnalysisService.sha(s.encode(in)));
    s.db.update("update agent_run set model_calls=model_calls+1 where id=?",id);runs.event(id,"MODEL_STARTED",key.equals("route")?"模型正在选择有限调查路径":"模型正在解释证据并识别缺口",Map.of("step",key));return Map.of("status","NEW");
   }
   require(!rows.isEmpty()&&"STARTED".equals(rows.get(0).get("status")),409,"MODEL_UNCERTAIN","模型请求已结束或结果不确定，不能自动重复");
   String status=in.path("uncertain").asBoolean()?"UNCERTAIN":"COMPLETED";JsonNode result=in.path("result");require(result.isObject()&&s.encode(result).length()<12000,400,"MODEL_RESULT","模型摘要无效");
   s.db.update("update agent_step set status=?,result=?::jsonb,completed_at=now() where id=?",status,s.encode(result),rows.get(0).get("id"));
   runs.event(id,"MODEL_FINISHED",status.equals("UNCERTAIN")?"模型结果未确认，继续确定性路径且不自动重复收费请求":"模型路径选择完成，已保存用量和协议结果",result);return Map.of("status",status);
  }));
 }
 @PostMapping("/agent-runtime/{id}/checkpoint")Object checkpoint(HttpServletRequest r,@PathVariable UUID id,@RequestBody JsonNode in){
  var g=auth(r,id);var state=in.path("state");String next=state.path("next").asText();require(Set.of("scope","route","impact","issued","sync","procedures","knowledge","proposal","finish","investigate","collect","assess","stop").contains(next)&&state.isObject()&&s.encode(state).length()<180000,400,"CHECKPOINT_INVALID","检查点无效");
  String status=in.path("status").asText("RUNNING");require(Set.of("RUNNING","WAITING_INPUT","WAITING_PLAN","WAITING_CONFIRMATION","COMPLETED","NEEDS_REPLAN","FAILED").contains(status),400,"STATE_INVALID","任务状态无效");
  require(in.path("message").asText().length()<=500,400,"MESSAGE_LIMIT","步骤说明过长");
  if(status.equals("WAITING_CONFIRMATION"))require(s.db.queryForObject("select count(*) from agent_prepared_action where run_id=? and generation=? and status='READY'",Integer.class,id,runs.row(id,false).get("generation"))==1,409,"ACTION_MISSING","缺少可确认的业务方案");
  if(status.equals("WAITING_PLAN"))require("COMPARE".equals(runs.row(id,false).get("intent"))&&s.db.queryForObject("select count(*) from agent_comparison where run_id=? and generation=? and selected_proposal_id is null",Integer.class,id,runs.row(id,false).get("generation"))==1,409,"COMPARISON_MISSING","缺少待选择的完整比较结果");
  s.tx.executeWithoutResult(tx->{
   var run=runs.row(id,true);require(g.lease().equals(run.get("lease_id"))&&"RUNNING".equals(run.get("status")),409,"RUN_FENCED","任务已被接管");
   s.db.update("update agent_run set checkpoint=?::jsonb,report=?::jsonb,status=?,lease_until=now()+interval '90 seconds',version=version+1,updated_at=now() where id=?",s.encode(state),s.encode(state.path("report")),status,id);
   runs.event(id,"CHECKPOINT",in.path("message").asText("业务步骤已完成"),Map.of("next",next,"status",status));
  });return ok(Map.of("saved",true));
 }
}
