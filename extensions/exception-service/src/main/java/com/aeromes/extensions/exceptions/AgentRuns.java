package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import jakarta.annotation.PreDestroy;
import jakarta.validation.constraints.*;
import java.util.*;
import java.util.concurrent.*;
import java.time.*;
import java.net.URI;
import java.net.http.*;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

/** PostgreSQL owns lifecycle/checkpoints. Actor tokens and runtime capabilities are ephemeral. */
@Service public class AgentRuns {
 final Store s;final SupplyReadClient source;final Migration migration;final String python;
 final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
 final ThreadPoolExecutor workers=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4),r->{var t=new Thread(r,"agent-workflow");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
 final ConcurrentMap<UUID,Grant> grants=new ConcurrentHashMap<>();
 @org.springframework.beans.factory.annotation.Autowired(required=false) Knowledge knowledge;
 record Grant(UUID lease,String capability,Actor actor){}
 record Create(@NotNull UUID requestId,@NotNull UUID lotId,@NotBlank @Size(max=1000)String question,@Pattern(regexp="DIAGNOSE|PREPARE|COMPARE") @NotNull String intent){}
 record Transition(@NotNull UUID requestId,@Min(0)long version,UUID handle,boolean replan){}
 record Confirm(@NotNull UUID requestId,@NotNull UUID actionId,@NotBlank String planHash,@NotBlank @Size(max=500)String reason){}
 public AgentRuns(Store s,SupplyReadClient source,Migration migration,@Value("${ext.agent-url:http://127.0.0.1:8092}")String python){this.s=s;this.source=source;this.migration=migration;require(python.matches("http://127\\.0\\.0\\.1:[0-9]+"),500,"CONFIG","Agent loopback required");this.python=python;}
 Map<String,Object> row(UUID id,boolean lock){var rows=s.db.query("select * from agent_run where id=?"+(lock?" for update":""),s::row,id);require(!rows.isEmpty(),404,"NOT_FOUND","供料保障任务不存在");return rows.get(0);}
 void access(Actor a,Map<String,Object> run){require(((Number)run.get("actor_id")).longValue()==a.id(),403,"RUN_OWNER","仅任务发起人可查看和继续本任务");require(source.warehouses(a).contains(run.get("warehouse_code")),403,"SCOPE_DENIED","当前仓库授权已变化");}
 void event(UUID run,String kind,String message,Object data){s.tx.executeWithoutResult(tx->{s.db.queryForObject("select id from agent_run where id=? for update",UUID.class,run);s.db.update("insert into agent_event(run_id,kind,message,data) values(?,?,?,?::jsonb)",run,kind,message,s.encode(data));});}
 Object list(Actor a){var codes=source.warehouses(a);if(codes.isEmpty())return List.of();var args=new ArrayList<Object>();args.add(a.id());args.addAll(codes);return s.db.query("select id,lot_id,question,intent,status,message,version,created_at,updated_at from agent_run where actor_id=? and parent_run_id is null and warehouse_code in("+String.join(",",Collections.nCopies(codes.size(),"?"))+") order by created_at desc,id desc limit 30",s::row,args.toArray()).stream().map(s::camel).toList();}
 Map<String,Object> get(Actor a,UUID id){
  var r=row(id,false);access(a,r);var out=s.camel(r);out.remove("leaseId");out.remove("leaseUntil");
  out.put("steps",s.db.query("select generation,step_key,kind,status,result,started_at,completed_at from agent_step where run_id=? order by generation,started_at,id limit 100",s::row,id).stream().map(s::camel).toList());
  var actions=s.db.query("select * from agent_prepared_action where run_id=? order by generation desc limit 10",s::row,id).stream().map(s::camel).toList();
  out.put("actions",actions);out.put("questions",s.db.query("select id,question,status,report,created_at,version from agent_run where parent_run_id=? order by created_at,id limit 20",s::row,id).stream().map(s::camel).toList());
  return knowledge==null?out:s.json.convertValue(knowledge.protect(a,r.get("warehouse_code").toString(),out),Map.class);
 }
 Object create(Actor a,Create in){
  return create(a,in,null);
 }
 Object question(Actor a,UUID parent,UUID requestId,String question){var r=row(parent,false);access(a,r);require(r.get("parent_run_id")==null,400,"QUESTION_SCOPE","请在原任务中继续追问");require(question!=null&&!question.isBlank()&&question.length()<=1000,400,"QUESTION_INPUT","问题须为1到1000字");return create(a,new Create(requestId,(UUID)r.get("lot_id"),question,"DIAGNOSE"),parent);}
 Object create(Actor a,Create in,UUID parent){
  return create(a,in,parent,null);
 }
 Object create(Actor a,Create in,UUID parent,RiskFollowups.Origin origin){
  require("DIAGNOSE".equals(in.intent())||a.has("PLANNER")||a.has("TEAM_LEADER"),403,"ROLE_DENIED","仅计划员、班组长或管理员可创建换批草案任务");
  if(origin!=null){
   UUID existing=RiskFollowups.existing(s,a,origin.id(),in.intent());
   if(existing!=null)return get(a,existing);
  }
  var lot=source.workflow(a,in.lotId(),"state",0);
  if(origin!=null)origin.checkSource(lot);
  UUID result=s.tx.execute(tx->{
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"agent-create:"+in.requestId());
   var old=s.db.query("select * from agent_run where id=?",s::row,in.requestId());
   if(!old.isEmpty()){var r=old.get(0);require(((Number)r.get("actor_id")).longValue()==a.id()&&in.lotId().equals(r.get("lot_id"))&&in.question().equals(r.get("question"))&&in.intent().equals(r.get("intent"))&&Objects.equals(parent,r.get("parent_run_id"))&&Objects.equals(origin==null?null:origin.id(),r.get("risk_followup_id")),409,"RUN_CHANGED","相同请求号不能修改任务内容");return in.requestId();}
   if(origin!=null){
    var status=s.db.queryForObject("select status from supply_risk_followup where id=? for update",String.class,origin.id());
    UUID existing=RiskFollowups.existing(s,a,origin.id(),in.intent());
    if(existing!=null)return existing;
    require("OPEN".equals(status),409,"RISK_CLOSED","此轮冻结待办已关闭，请刷新");
   }
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"agent-owner:"+a.id());
   require(s.db.queryForObject("select count(*) from agent_run where actor_id=? and status in ('QUEUED','RUNNING')",Integer.class,a.id())<2,429,"RUN_BUSY","当前账号已有两个运行任务");
   require(s.db.queryForObject("select count(*) from agent_run where actor_id=? and lot_id=? and status in ('QUEUED','RUNNING')",Integer.class,a.id(),in.lotId())==0,409,"RUN_ACTIVE","此批次已有运行任务，请查看历史");
   if(parent!=null){row(parent,true);require(s.db.queryForObject("select count(*) from agent_run where parent_run_id=?",Integer.class,parent)<20,429,"QUESTION_LIMIT","每任务最多20次追问，请新建调查任务");}
   s.db.update("insert into agent_run(id,actor_id,actor_emp,lot_id,warehouse_code,question,intent,status,parent_run_id,risk_followup_id) values(?,?,?,?,?,?,?,'QUEUED',?,?)",in.requestId(),a.id(),a.empNo(),in.lotId(),lot.path("warehouseCode").asText(),in.question(),in.intent(),parent,origin==null?null:origin.id());
   event(in.requestId(),"CREATED",origin==null?"任务已登记，正在核对源状态":"用户从冻结待办启动任务，正在核对源状态",origin==null?Map.of():Map.of("riskFollowupId",origin.id(),"sourceVersion",origin.version(),"sourceEventId",origin.eventId()));
   return null;
  });
  if(result==null){launch(a,in.requestId());result=in.requestId();}
  return get(a,result);
 }
 void launch(Actor a,UUID id){
  UUID lease=UUID.randomUUID();String cap=UUID.randomUUID().toString()+UUID.randomUUID();
  int changed=s.db.update("update agent_run set status='RUNNING',lease_id=?,lease_until=now()+interval '90 seconds',version=version+1,updated_at=now() where id=? and status='QUEUED'",lease,id);
  if(changed==0)return;grants.put(id,new Grant(lease,cap,a));
  try{workers.execute(()->{
   try{
    var request=HttpRequest.newBuilder(URI.create(python+"/workflow/run")).timeout(Duration.ofSeconds(80)).header("Content-Type","application/json").header("Authorization","Run "+cap).POST(HttpRequest.BodyPublishers.ofString(s.encode(Map.of("runId",id,"leaseId",lease)))).build();
    var response=http.send(request,HttpResponse.BodyHandlers.discarding());
    if(response.statusCode()!=200)interrupt(id,lease,"编排服务未完成，请重新授权后继续");
   }catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();interrupt(id,lease,"任务执行中断，检查点已保留；可重新授权后继续");}
   finally{grants.remove(id,new Grant(lease,cap,a));}
  });}catch(RejectedExecutionException e){grants.remove(id);interrupt(id,lease,"任务队列繁忙，检查点保留，请稍后继续");}
 }
 void interrupt(UUID id,UUID lease,String message){s.tx.executeWithoutResult(tx->{if(s.db.update("update agent_run set status='NEEDS_AUTH',message=?,lease_id=null,lease_until=null,version=version+1,updated_at=now() where id=? and lease_id=? and status='RUNNING'",message,id,lease)==1){s.db.update("update agent_step set status='UNCERTAIN',completed_at=now() where run_id=? and kind='MODEL' and status='STARTED'",id);event(id,"INTERRUPTED",message,Map.of());}});}
 Grant grant(UUID id,String capability,UUID lease){var g=grants.get(id);require(g!=null&&g.lease().equals(lease)&&java.security.MessageDigest.isEqual(g.capability().getBytes(java.nio.charset.StandardCharsets.UTF_8),capability.getBytes(java.nio.charset.StandardCharsets.UTF_8)),403,"RUN_CAPABILITY","运行授权已失效，请原用户继续任务");var r=row(id,false);require("RUNNING".equals(r.get("status"))&&lease.equals(r.get("lease_id"))&&Boolean.TRUE.equals(s.db.queryForObject("select lease_until>now() from agent_run where id=?",Boolean.class,id)),409,"RUN_FENCED","任务已暂停或由后续执行接管");access(g.actor(),r);return g;}
 Object resume(Actor a,UUID id,Transition in){
  var initial=row(id,false);access(a,initial);var current=source.workflow(a,(UUID)initial.get("lot_id"),"state",0);boolean[] launch={false};
  s.tx.executeWithoutResult(tx->{
   var r=row(id,true);String hash=AnalysisService.sha("resume:"+s.encode(in));var old=s.db.queryForList("select * from agent_transition where request_id=?",in.requestId());
   if(!old.isEmpty()){var o=old.get(0);require(id.equals(o.get("run_id"))&&((Number)o.get("actor_id")).longValue()==a.id()&&hash.equals(o.get("input_hash")),409,"REQUEST_CHANGED","相同继续请求只能重试原内容");return;}
   RiskFollowups.checkRunSource(s,r,current);
   require(((Number)r.get("version")).longValue()==in.version(),409,"VERSION_CONFLICT","任务已变化，请刷新");require(Set.of("NEEDS_AUTH","WAITING_INPUT","WAITING_PLAN","WAITING_CONFIRMATION","NEEDS_REPLAN","FAILED","COMPLETED").contains(r.get("status")),409,"STATE_CONFLICT","当前任务不能继续");
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"agent-owner:"+a.id());
   require(s.db.queryForObject("select count(*) from agent_run where actor_id=? and id<>? and status in ('QUEUED','RUNNING')",Integer.class,a.id(),id)<2,429,"RUN_BUSY","当前账号已有两个运行任务");
   require(s.db.queryForObject("select count(*) from agent_run where actor_id=? and lot_id=? and id<>? and status in ('QUEUED','RUNNING')",Integer.class,a.id(),r.get("lot_id"),id)==0,409,"RUN_ACTIVE","此批次另有运行任务");
   JsonNode state=((JsonNode)r.get("checkpoint")).deepCopy();int generation=((Number)r.get("generation")).intValue();
   boolean stale=false;if(state.has("evidenceAt")){try{stale=Instant.parse(state.path("evidenceAt").asText()).isBefore(Instant.now().minusSeconds(90))||state.path("lot").path("version").asLong(-1)!=current.path("version").asLong();}catch(Exception e){stale=true;}}
   require(!stale||in.handle()==null||in.replan(),409,"STALE_EVIDENCE","候选证据超过90秒或源批次已变化，请重新取证后再选");
   require(!Set.of("WAITING_CONFIRMATION","WAITING_PLAN").contains(r.get("status"))||in.replan(),409,"REPLAN_REQUIRED","已准备方案仅可重新试算或确认");
   if(in.replan()||stale||Set.of("NEEDS_REPLAN","COMPLETED","FAILED").contains(r.get("status"))){generation++;state=s.json.createObjectNode();s.db.update("update agent_prepared_action set status='SUPERSEDED',updated_at=now() where run_id=? and status='READY'",id);}
   else if(in.handle()!=null){
    var h=s.db.queryForList("select * from agent_resource where handle=? and run_id=? and generation=? and kind='RESERVATION'",in.handle(),id,generation);require(!h.isEmpty(),403,"RESOURCE_SCOPE","所选预留不属于本任务当前候选");
    ((ObjectNode)state).put("selectedHandle",in.handle().toString());((ObjectNode)state).put("next","proposal");
   }else require(!"WAITING_INPUT".equals(r.get("status")),400,"SELECTION_REQUIRED","请选择一笔预留再继续");
   s.db.update("insert into agent_transition(request_id,run_id,actor_id,input_hash) values(?,?,?,?)",in.requestId(),id,a.id(),hash);
   s.db.update("update agent_run set status='QUEUED',checkpoint=?::jsonb,generation=?,message=null,version=version+1,updated_at=now() where id=?",s.encode(state),generation,id);
   event(id,"RESUMED",in.replan()?"用户要求重新取证和试算":"原用户重新授权，继续已保存检查点",Map.of());launch[0]=true;
  });if(launch[0])launch(a,id);return get(a,id);
 }
 Object cancel(Actor a,UUID id,Transition in){
  access(a,row(id,false));s.tx.executeWithoutResult(tx->{var r=row(id,true);String hash=AnalysisService.sha("cancel:"+s.encode(in));var prior=s.db.queryForList("select * from agent_transition where request_id=?",in.requestId());if(!prior.isEmpty()){var p=prior.get(0);require(id.equals(p.get("run_id"))&&hash.equals(p.get("input_hash"))&&((Number)p.get("actor_id")).longValue()==a.id(),409,"REQUEST_CHANGED","停止请求内容已变化");return;}require(((Number)r.get("version")).longValue()==in.version(),409,"VERSION_CONFLICT","任务已变化，请刷新");require(!Set.of("VERIFYING","COMPLETED","CANCELLED").contains(r.get("status")),409,"STATE_CONFLICT","已确认的业务执行须先核对结果");s.db.update("insert into agent_transition(request_id,run_id,actor_id,input_hash) values(?,?,?,?)",in.requestId(),id,a.id(),hash);s.db.update("update agent_run set status='CANCELLED',lease_id=null,lease_until=null,version=version+1,updated_at=now() where id=?",id);s.db.update("update agent_prepared_action set status='SUPERSEDED',updated_at=now() where run_id=? and status='READY'",id);event(id,"CANCELLED","用户停止任务；已生成的试算和历史保留",Map.of());});grants.remove(id);return get(a,id);
 }
 Object confirm(Actor a,UUID id,Confirm in){
  access(a,row(id,false));require(a.has("PLANNER")||a.has("TEAM_LEADER"),403,"ROLE_DENIED","仅计划员、班组长或管理员可确认换批");
  var action=s.tx.execute(tx->{
   var r=row(id,true);var rows=s.db.query("select * from agent_prepared_action where id=? and run_id=? for update",s::row,in.actionId(),id);require(!rows.isEmpty(),404,"ACTION_MISSING","方案确认卡不存在");var p=rows.get(0);
   require(in.planHash().equals(p.get("plan_hash")),409,"PLAN_CHANGED","确认内容与方案摘要不一致");String status=p.get("status").toString();
   if(Set.of("APPLYING","APPLIED").contains(status)){require(in.reason().trim().equals(p.get("reason")),409,"CONFIRM_CHANGED","请使用原确认原因核对结果");return p;}
   require("READY".equals(status)&&"WAITING_CONFIRMATION".equals(r.get("status"))&&Objects.equals(r.get("generation"),p.get("generation")),409,"STATE_CONFLICT","方案已变化，请重新试算");
   s.db.update("update agent_prepared_action set status='APPLYING',reason=?,updated_at=now() where id=?",in.reason().trim(),p.get("id"));p.put("reason",in.reason().trim());
   s.db.update("update agent_run set status='VERIFYING',version=version+1,updated_at=now() where id=?",id);event(id,"CONFIRMED","用户已确认具体方案，正在核对供料事务结果",Map.of("actionId",p.get("id")));return p;
  });
  if("APPLIED".equals(action.get("status")))return get(a,id);
  try{
   var result=source.post(a,"/supply-api/reallocation-proposals/"+action.get("proposal_id")+"/apply",Map.of("requestId",action.get("command_id"),"version",action.get("proposal_version"),"planHash",action.get("plan_hash"),"reason",action.get("reason")));
   s.tx.executeWithoutResult(tx->{row(id,true);if(s.db.update("update agent_prepared_action set status='APPLIED',result=?::jsonb,updated_at=now() where id=? and status='APPLYING'",s.encode(result),action.get("id"))==0)return;s.db.update("update agent_run set status='COMPLETED',report=coalesce(report,'{}'::jsonb)||?::jsonb,message='供料事务已确认，原质量状态独立保留',version=version+1,updated_at=now() where id=?",s.encode(Map.of("execution",result,"message","原未发占用已由新预留承接，已发料来源保留；质量冻结仍需源页面核对")),id);event(id,"EXECUTION_CONFIRMED","已找回供料事务回执，未重复操作库存",result);});
  }catch(ApiFailure e){
   if(e.status==409)s.tx.executeWithoutResult(tx->{row(id,true);s.db.update("update agent_prepared_action set status='REJECTED',updated_at=now() where id=?",action.get("id"));s.db.update("update agent_run set status='NEEDS_REPLAN',message=?,version=version+1,updated_at=now() where id=?",e.getMessage(),id);event(id,"REPLAN",e.getMessage(),Map.of());});
   else{event(id,"RESULT_PENDING","执行结果尚未确认，请用原确认内容核对",Map.of());throw e;}
  }return get(a,id);
 }
 @Scheduled(fixedDelay=5000,initialDelay=5000)public void recover(){if(!migration.ready)return;for(var r:s.db.query("select id,lease_id from agent_run where status='RUNNING' and lease_until<now() limit 20",s::row))interrupt((UUID)r.get("id"),(UUID)r.get("lease_id"),"执行租约已过期，请原用户重新授权继续");for(var r:s.db.query("select id from agent_run where status='QUEUED' and updated_at<now()-interval '90 seconds' limit 20",s::row)){s.tx.executeWithoutResult(tx->{if(s.db.update("update agent_run set status='NEEDS_AUTH',version=version+1,message='任务在登记后中断，请原用户继续',updated_at=now() where id=? and status='QUEUED'",r.get("id"))==1)event((UUID)r.get("id"),"INTERRUPTED","登记后的任务已恢复，等待原用户继续",Map.of());});}}
 @PreDestroy public void stop(){workers.shutdownNow();grants.clear();}
}
