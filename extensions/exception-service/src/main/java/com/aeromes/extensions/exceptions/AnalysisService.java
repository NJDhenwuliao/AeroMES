package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import jakarta.validation.constraints.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

/** Durable analysis jobs. Tokens stay only in the bounded worker closure and are never persisted. */
@Service
public class AnalysisService {
    final Store s;final CourseClient course;final Migration migration;final String agentUrl;
    final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    final ThreadPoolExecutor workers=new ThreadPoolExecutor(2,2,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(4),r->{var t=new Thread(r,"exception-analysis");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    public record Request(@NotNull UUID requestId,@NotNull @Size(max=1000)String question){}
    public record Adoption(@NotNull @PositiveOrZero Long caseVersion,@NotBlank @Size(max=500)String text){}
    public AnalysisService(Store s,CourseClient course,Migration migration,@Value("${ext.agent-url:http://127.0.0.1:8092}")String agentUrl){
        require(agentUrl.matches("http://127\\.0\\.0\\.1:[0-9]+"),500,"CONFIG","Agent must use fixed loopback endpoint");this.s=s;this.course=course;this.migration=migration;this.agentUrl=agentUrl;
    }
    static String sha(String value){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}}
    Map<String,Object> job(UUID id){var rows=s.db.query("select * from analysis_job where id=?",s::row,id);require(!rows.isEmpty(),404,"NOT_FOUND","分析任务不存在");return rows.get(0);}
    Map<String,Object> get(Actor a,UUID id){
        var j=job(id);var c=s.command((UUID)j.get("command_id"));s.access(a,c);var e=s.caseFor((UUID)c.get("id"));
        var data=s.camel(j);data.put("stale",stale(j,c,e));return data;
    }
    boolean stale(Map<String,Object> j,Map<String,Object> c,Map<String,Object> e){
        return !Objects.equals(j.get("command_version"),c.get("version"))||!Objects.equals(j.get("case_version"),e==null?null:e.get("version"))||Instant.parse(j.get("created_at").toString()).isBefore(Instant.now().minusSeconds(600));
    }
    Map<String,Object> create(Actor a,UUID command,Request request){
        boolean[] added={false};
        s.tx.executeWithoutResult(tx->{
            var c=s.lock(command);s.access(a,c);
            var old=s.db.query("select * from analysis_job where id=?",s::row,request.requestId());
            if(!old.isEmpty()){
                var row=old.get(0);require(command.equals(row.get("command_id"))&&((Number)row.get("actor_id")).longValue()==a.id()&&request.question().equals(row.get("question")),409,"ANALYSIS_CHANGED","相同分析请求号不能修改对象或问题");return;
            }
            require(!"SENDING".equals(c.get("status")),409,"IN_FLIGHT","命令正在提交或核对，请稍后分析");
            s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"analysis-actor:"+a.id());
            require(s.db.queryForObject("select count(*) from analysis_job where command_id=? and status in ('QUEUED','RUNNING')",Integer.class,command)==0,409,"ANALYSIS_ACTIVE","此命令已有分析任务，请查看历史任务");
            require(s.db.queryForObject("select count(*) from analysis_job where actor_id=? and status in ('QUEUED','RUNNING')",Integer.class,a.id())<2,429,"ANALYSIS_BUSY","当前账号分析任务较多，请稍后");
            var e=s.caseFor(command);var snapshot=capture(c,e);
            s.db.update("insert into analysis_job(id,command_id,actor_id,command_version,case_version,question,status,snapshot) values(?,?,?,?,?,?,'QUEUED',?::jsonb)",request.requestId(),command,a.id(),c.get("version"),e==null?null:e.get("version"),request.question(),s.encode(snapshot));added[0]=true;
        });
        if(added[0])try{workers.execute(()->analyze(a,request.requestId()));}catch(RejectedExecutionException busy){fail(request.requestId(),"分析队列繁忙，请稍后新建分析");}
        return get(a,request.requestId());
    }
    ObjectNode fields(Map<String,Object> row,String... keys){var node=s.json.createObjectNode();for(var key:keys)node.set(key,s.json.valueToTree(row.get(key)));return node;}
    ObjectNode capture(Map<String,Object> c,Map<String,Object> e){
        var snapshot=s.json.createObjectNode();snapshot.put("promptVersion","exception-v0.3.1");snapshot.put("collectedAt",Instant.now().toString());
        var evidence=snapshot.putArray("evidence");
        var command=fields(c,"id","wo_no","op_seq","status","uncertain","dispatched","observed_revision","reviewed_revision","payload","receipt","labor_state","progress_state","linkage_checked_at","version");
        evidence.addObject().put("id","E1").put("tool","get_command_evidence").put("status","ok").set("data",command);
        evidence.addObject().put("id","E2").put("tool","get_case_evidence").put("status","ok").set("data",e==null?s.json.nullNode():fields(e,"id","kind","status","assignee_emp","version","created_at","attention_level","resolution_code"));
        evidence.addObject().put("id","E3").put("tool","get_attempt_evidence").put("status","ok").set("data",s.json.valueToTree(s.db.query("select sequence,action,outcome,outbound,previous_uncertain,message,started_at,completed_at from command_attempt where command_id=? order by sequence desc limit 10",s::row,c.get("id"))));
        var links=s.db.query("select kind,data,collected_at from evidence_snapshot where command_id=? and kind in ('LINKAGE','CURRENT_STATE','REVIEW_APPROVAL') order by collected_at desc,id desc limit 3",s::row,c.get("id"));
        evidence.addObject().put("id","E4").put("tool","get_linkage_evidence").put("status","ok").set("data",s.json.valueToTree(links));
        return snapshot;
    }
    void analyze(Actor actor,UUID id){
        try{
            if(s.db.update("update analysis_job set status='RUNNING' where id=? and status='QUEUED'",id)==0)return;
            var j=job(id);var c=s.command((UUID)j.get("command_id"));var snapshot=((ObjectNode)j.get("snapshot")).deepCopy();
            var evidence=(com.fasterxml.jackson.databind.node.ArrayNode)snapshot.get("evidence");
            var current=evidence.addObject().put("id","E5").put("tool","get_current_operation");
            try{
                var op=TerminalCommandService.operation(course.operations(actor,(String)c.get("wo_no")),((Number)c.get("op_seq")).intValue());
                require(op!=null,409,"OPERATION_MISSING","工序不存在");current.put("status","ok").set("data",op);
            }catch(CourseClient.CourseFailure failure){if(failure.code==1002||failure.code==1003)throw failure;current.put("status","error").put("error","当前工序读取失败，不能确认实时版本");}
            var material=evidence.addObject().put("id","E6").put("tool","get_material_evidence");
            try{material.put("status","ok").set("data",course.call(actor,"GET","/material/feeding/"+course.q((String)c.get("wo_no")),null));}
            catch(CourseClient.CourseFailure failure){if(failure.code==1002||failure.code==1003)throw failure;material.put("status","error").put("error","领料凭证暂不可用，不能确认缺料原因");}
            snapshot.set("procedures",procedures(c,(String)j.get("question")));snapshot.put("question",(String)j.get("question"));
            String encoded=s.encode(snapshot),hash=sha(encoded);
            s.db.update("update analysis_job set snapshot=?::jsonb,snapshot_hash=? where id=? and status='RUNNING'",encoded,hash,id);
            var req=HttpRequest.newBuilder(URI.create(agentUrl+"/exception-analyze")).timeout(Duration.ofSeconds(55)).header("Content-Type","application/json").header("Authorization","Bearer "+actor.token()).POST(HttpRequest.BodyPublishers.ofString(s.encode(Map.of("jobId",id)))).build();
            var response=http.send(req,HttpResponse.BodyHandlers.ofInputStream());
            byte[] bytes;try(var input=response.body()){bytes=input.readNBytes(262145);}
            require(response.statusCode()==200&&bytes.length<=262144,502,"AGENT_UNAVAILABLE","Python分析未完成，原命令未改变");
            JsonNode result=s.json.readTree(bytes);validate(snapshot,result);
            s.db.update("update analysis_job set status='COMPLETED',result=?::jsonb,completed_at=now(),message='分析完成，请核对证据并审核草案' where id=? and status='RUNNING'",s.encode(result),id);
        }catch(Exception failure){if(failure instanceof InterruptedException)Thread.currentThread().interrupt();fail(id,"分析未完成，请重新登录或检查服务后重试；生产和异常状态未改变");}
    }
    JsonNode procedures(Map<String,Object> c,String question){
        String tag=Boolean.TRUE.equals(c.get("uncertain"))?"UNKNOWN":c.get("receipt") instanceof JsonNode n&&n.path("revoked").asBoolean()?"REVOKED":Objects.toString(c.get("status"));
        var list=s.db.query("select code,version,title,content,effective_from,active from operating_procedure where active and effective_from<=current_date and (applies_to @> ?::jsonb or applies_to @> '[\"LINKAGE\"]'::jsonb or applies_to @> '[\"MATERIAL\"]'::jsonb) order by case when applies_to @> ?::jsonb then 0 else 1 end,ts_rank(to_tsvector('simple',keywords||' '||content),websearch_to_tsquery('simple',?)) desc,code limit 3",s::row,s.encode(List.of(tag)),s.encode(List.of(tag)),question.isBlank()?tag:question);
        var result=s.json.createArrayNode();for(var row:list){var n=result.addObject();n.put("id",row.get("code")+"@"+row.get("version"));n.setAll(fields(row,"code","version","title","content","effective_from"));n.put("demo",true);}return result;
    }
    void validate(JsonNode snapshot,JsonNode result){
        require(result.isObject()&&Set.of("rules","llm").contains(result.path("mode").asText())&&result.path("promptVersion").asText().equals(snapshot.path("promptVersion").asText()),502,"AGENT_INVALID","分析响应格式不符合约定");
        require(result.path("draft").isTextual()&&result.path("draft").asText().length()<=500,502,"AGENT_INVALID","草案长度不符合约定");
        var refs=new HashSet<String>();snapshot.path("evidence").forEach(n->refs.add(n.path("id").asText()));snapshot.path("procedures").forEach(n->refs.add(n.path("id").asText()));
        for(String group:List.of("facts","hypotheses","actions","unknowns")){
            var rows=result.path(group);require(rows.isArray()&&rows.size()<=20,502,"AGENT_INVALID","分析分组不符合约定");
            for(var row:rows){require(row.path("text").isTextual()&&row.path("text").asText().length()<=800&&row.path("evidence").isArray()&&row.path("evidence").size()>0,502,"AGENT_INVALID","分析缺少依据");for(var ref:row.path("evidence"))require(refs.contains(ref.asText()),502,"AGENT_INVALID","分析引用了不存在的证据");}
        }
    }
    void fail(UUID id,String message){s.db.update("update analysis_job set status='FAILED',completed_at=now(),message=? where id=? and status in ('QUEUED','RUNNING')",message,id);}
    Map<String,Object> context(Actor a,UUID id){var j=job(id);s.access(a,s.command((UUID)j.get("command_id")));require(((Number)j.get("actor_id")).longValue()==a.id()&&"RUNNING".equals(j.get("status"))&&j.get("snapshot_hash")!=null,403,"CONTEXT_DENIED","分析上下文仅允许当前任务发起人读取");return Map.of("snapshot",j.get("snapshot"),"snapshotHash",j.get("snapshot_hash"));}
    Map<String,Object> adopt(Actor a,UUID id,Adoption input){
        require(a.manager(),403,"MANAGER_REQUIRED","草案需由授权管理人员审核");var initial=job(id);UUID command=(UUID)initial.get("command_id");s.access(a,s.command(command));
        if(initial.get("adopted_at")!=null){require(((Number)initial.get("adopted_by")).longValue()==a.id()&&input.text().equals(initial.get("adopted_text")),409,"ALREADY_ADOPTED","此分析已采用，请查看原记录");return get(a,id);}
        require("COMPLETED".equals(initial.get("status")),409,"ANALYSIS_NOT_READY","分析尚未完成");
        var snapshot=(JsonNode)initial.get("snapshot");JsonNode recorded=null;for(var e:snapshot.path("evidence"))if("E5".equals(e.path("id").asText())&&"ok".equals(e.path("status").asText()))recorded=e.path("data");
        require(recorded!=null&&recorded.hasNonNull("revision"),409,"LIVE_EVIDENCE_REQUIRED","没有实时工序依据，请重新分析后审核");
        var c=s.command(command);var current=TerminalCommandService.operation(course.operations(a,(String)c.get("wo_no")),((Number)c.get("op_seq")).intValue());
        require(current!=null&&current.path("revision").asLong(-1)==recorded.path("revision").asLong(-2),409,"ANALYSIS_STALE","生产工序已变化，请重新分析；草案未保存");
        s.tx.executeWithoutResult(tx->{
            var locked=s.lock(command);s.access(a,locked);var j=s.db.query("select * from analysis_job where id=? for update",s::row,id).get(0);var e=s.caseFor(command);
            if(j.get("adopted_at")!=null){require(((Number)j.get("adopted_by")).longValue()==a.id()&&input.text().equals(j.get("adopted_text")),409,"ALREADY_ADOPTED","此分析已采用，请查看原处置记录");return;}
            require(!stale(j,locked,e),409,"ANALYSIS_STALE","分析依据或异常版本已变化，请重新分析");
            require(e!=null&&((Number)e.get("version")).longValue()==input.caseVersion()&&!"RESOLVED".equals(e.get("status")),409,"VERSION_CONFLICT","异常已更新或关闭，请刷新");
            require(e.get("assignee_id")!=null&&((Number)e.get("assignee_id")).longValue()==a.id(),409,"ASSIGNEE_REQUIRED","请先认领后重新分析，由当前认领人审核");
            s.db.update("update exception_case set message=?,version=version+1,updated_at=now() where id=?",input.text(),e.get("id"));
            s.db.update("insert into case_action(id,case_id,actor_id,actor_emp,action,reason,before_state,after_state,analysis_id) values(?,?,?,?,'analysis_note',?,?,?,?)",UUID.randomUUID(),e.get("id"),a.id(),a.empNo(),input.text(),e.get("status"),e.get("status"),id);
            s.db.update("update analysis_job set adopted_at=now(),adopted_by=?,adopted_text=? where id=?",a.id(),input.text(),id);
        });return get(a,id);
    }
    @Scheduled(fixedDelay=30000,initialDelay=30000)public void recover(){if(migration.ready)s.db.update("update analysis_job set status='INTERRUPTED',completed_at=now(),message='分析进程中断或执行超时；未自动重试模型请求' where status in ('QUEUED','RUNNING') and created_at<now()-interval '3 minutes'");}
    @PreDestroy public void stop(){workers.shutdownNow();}
}
