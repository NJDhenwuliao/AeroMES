package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.validation.constraints.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.stereotype.Service;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

/** Model may prepare alternatives; only the original human selects and confirms a bound plan. */
@Service public class AgentComparisons {
 final AgentRuns runs;final Store s;final SupplyReadClient source;
 public AgentComparisons(AgentRuns runs){this.runs=runs;this.s=runs.s;this.source=runs.source;}
 record Selection(@NotNull UUID requestId,@Min(0)long version,@NotNull UUID handle,@NotBlank @Size(max=64)String planHash){}
 JsonNode prepare(Actor a,Map<String,Object> run,UUID reservation,String key){
  require("COMPARE".equals(run.get("intent")),403,"COMPARISON_INTENT","本任务没有准备比较方案的授权");UUID id=(UUID)run.get("id");
  var detail=source.reservation(a,reservation);boolean linked=false;for(var line:detail.path("lines"))if(line.path("lotId").asText().equals(run.get("lot_id").toString()))linked=true;require(linked,403,"RESOURCE_SCOPE","所选预留不再关联任务批次");
  UUID command=UUID.nameUUIDFromBytes((id+":"+run.get("generation")+":comparison").getBytes(StandardCharsets.UTF_8));var old=s.db.query("select result from agent_step where run_id=? and generation=? and step_key=?",s::row,id,run.get("generation"),key).get(0).get("result");
  JsonNode input=old instanceof JsonNode node&&node.has("comparisonInput")?node.path("comparisonInput"):s.json.valueToTree(Map.of("requestId",command,"version",detail.path("version").asLong()));
  if(old==null)s.db.update("update agent_step set result=?::jsonb where run_id=? and generation=? and step_key=? and status='STARTED'",s.encode(Map.of("comparisonInput",input)),id,run.get("generation"),key);
  var created=source.post(a,"/supply-api/reservations/"+reservation+"/reallocation-comparisons",input);UUID comparison=UUID.fromString(created.path("id").asText());var result=(ObjectNode)source.comparison(a,comparison);
  s.tx.executeWithoutResult(tx->{var locked=runs.row(id,true);require(Objects.equals(locked.get("lease_id"),run.get("lease_id"))&&"RUNNING".equals(locked.get("status")),409,"RUN_FENCED","运行已停止");s.db.update("insert into agent_comparison(run_id,generation,comparison_id,reservation_id) values(?,?,?,?) on conflict(run_id,generation) do nothing",id,run.get("generation"),comparison,reservation);
   for(var option:result.path("options")){UUID object=UUID.fromString(option.path("id").asText());UUID handle=UUID.randomUUID();s.db.update("insert into agent_resource(handle,run_id,generation,kind,object_id) values(?,?,?,'PROPOSAL',?) on conflict(run_id,generation,kind,object_id) do nothing",handle,id,run.get("generation"),object);handle=s.db.queryForObject("select handle from agent_resource where run_id=? and generation=? and kind='PROPOSAL' and object_id=?",UUID.class,id,run.get("generation"),object);((ObjectNode)option).put("handle",handle.toString());}
  });return result;
 }
 Object select(Actor a,UUID id,Selection in){
  var run=runs.row(id,false);runs.access(a,run);require("COMPARE".equals(run.get("intent")),409,"COMPARISON_INTENT","仅比较任务可选择方案");require(a.has("PLANNER")||a.has("TEAM_LEADER"),403,"ROLE_DENIED","仅计划员、班组长或管理员可选择方案");String hash=AnalysisService.sha("select-plan:"+s.encode(in));
  if(replayed(a,id,in.requestId(),hash))return runs.get(a,id);
  var resources=s.db.queryForList("select object_id from agent_resource where handle=? and run_id=? and generation=? and kind='PROPOSAL'",in.handle(),id,run.get("generation"));require(!resources.isEmpty(),403,"RESOURCE_SCOPE","方案句柄不属于本任务当前轮次");UUID proposal=(UUID)resources.get(0).get("object_id");
  var groups=s.db.queryForList("select * from agent_comparison where run_id=? and generation=?",id,run.get("generation"));require(!groups.isEmpty(),409,"COMPARISON_MISSING","比较结果已变化，请重新试算");UUID group=(UUID)groups.get(0).get("comparison_id");var current=source.comparison(a,group);JsonNode chosen=null;for(var option:current.path("options"))if(option.path("id").asText().equals(proposal.toString()))chosen=option;
  require(chosen!=null&&chosen.path("planHash").asText().equals(in.planHash()),409,"PLAN_CHANGED","所选具体方案与摘要不一致");JsonNode plan=chosen;
  s.tx.executeWithoutResult(tx->{var locked=runs.row(id,true);if(replayed(a,id,in.requestId(),hash))return;require(((Number)locked.get("version")).longValue()==in.version()&&"WAITING_PLAN".equals(locked.get("status"))&&Objects.equals(run.get("generation"),locked.get("generation")),409,"VERSION_CONFLICT","比较结果或任务已变化，请刷新");
   require("READY".equals(plan.path("effectiveStatus").asText()),409,"PLAN_UNAVAILABLE","所选方案已过期、变化或条件不足，请重新比较");
   UUID action=UUID.nameUUIDFromBytes((id+":"+locked.get("generation")+":action").getBytes(StandardCharsets.UTF_8));UUID command=UUID.nameUUIDFromBytes((action+":apply").getBytes(StandardCharsets.UTF_8));
   s.db.update("insert into agent_prepared_action(id,run_id,generation,reservation_id,proposal_id,plan_hash,proposal_version,command_id,status) values(?,?,?,?,?,?,?,?,'READY')",action,id,locked.get("generation"),groups.get(0).get("reservation_id"),proposal,plan.path("planHash").asText(),plan.path("version").asLong(),command);
   s.db.update("update agent_comparison set selected_proposal_id=? where run_id=? and generation=?",proposal,id,locked.get("generation"));var state=(ObjectNode)((JsonNode)locked.get("checkpoint")).deepCopy();state.set("proposal",plan);state.put("next","stop");state.put("status","WAITING_CONFIRMATION");
   var report=state.path("report").isObject()?(ObjectNode)state.path("report"):s.json.createObjectNode();report.put("message","用户已选择具体方案，仍需核对原因并确认执行");report.put("selectedStrategy",plan.path("strategy").asText());state.set("report",report);
   s.db.update("insert into agent_transition(request_id,run_id,actor_id,input_hash) values(?,?,?,?)",in.requestId(),id,a.id(),hash);s.db.update("update agent_run set checkpoint=?::jsonb,report=?::jsonb,status='WAITING_CONFIRMATION',version=version+1,updated_at=now() where id=?",s.encode(state),s.encode(report),id);runs.event(id,"PLAN_SELECTED","用户选择了具体换批方案；尚未执行库存事务",Map.of("proposalId",proposal,"strategy",plan.path("strategy").asText()));
  });return runs.get(a,id);
 }
 boolean replayed(Actor a,UUID id,UUID request,String hash){var prior=s.db.queryForList("select * from agent_transition where request_id=?",request);if(prior.isEmpty())return false;var p=prior.get(0);require(id.equals(p.get("run_id"))&&((Number)p.get("actor_id")).longValue()==a.id()&&hash.equals(p.get("input_hash")),409,"REQUEST_CHANGED","方案选择请求的原内容不能改变");return true;}
}
