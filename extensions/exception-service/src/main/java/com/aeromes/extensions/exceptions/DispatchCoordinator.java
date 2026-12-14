package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

/** HTTP is deliberately outside DB transactions. Lease recovery never replays a write automatically. */
@Service
public class DispatchCoordinator {
    final Store s;final CourseClient course;final long leaseSeconds;
    private final Semaphore capacity=new Semaphore(8);
    public DispatchCoordinator(Store s,CourseClient course,@Value("${ext.lease-seconds}")long leaseSeconds){this.s=s;this.course=course;this.leaseSeconds=leaseSeconds;}
    Map<String,Object> execute(Actor actor,UUID id,boolean write){
        require(capacity.tryAcquire(),429,"BUSY","提交服务繁忙，请保留原命令稍后核对");
        try{return run(actor,id,write);}finally{capacity.release();}
    }
    private Map<String,Object> run(Actor a,UUID id,boolean write){
        var c=s.command(id);s.access(a,c);
        if(write)require(((Number)c.get("owner_id")).longValue()==a.id(),403,"ORIGINAL_ACTOR_REQUIRED","生产提交必须由原账号重新登录，主管不能冒用身份");
        if("ABANDONED".equals(c.get("status")))return s.publicCommand(c);
        if(write&&"ACCEPTED".equals(c.get("status")))return s.publicCommand(c);
        UUID attempt=UUID.randomUUID();
        Map<String,Object> claimed=s.tx.execute(tx->{
            var row=s.lock(id);s.access(a,row);
            require(!"SENDING".equals(row.get("status")),409,"IN_FLIGHT","原命令正在执行或等待租约核对，请稍后");
            if(write)require(!List.of("ACCEPTED","ABANDONED").contains(row.get("status")),409,"COMMAND_FINAL","命令结果已确认，请刷新");
            int sequence=((Number)row.get("attempt_count")).intValue()+1;
            s.db.update("insert into command_attempt(id,command_id,sequence,actor_id,action,previous_uncertain) values(?,?,?,?,?,?)",attempt,id,sequence,a.id(),write?"DISPATCH":"RECONCILE",row.get("uncertain"));
            s.db.update("update terminal_command set status='SENDING',lease_id=?,lease_until=now()+(?*interval '1 second'),attempt_count=?,version=version+1,updated_at=now() where id=?",attempt,leaseSeconds,sequence,id);
            return row;
        });
        boolean previousUncertain=Boolean.TRUE.equals(claimed.get("uncertain"));
        JsonNode payload=(JsonNode)claimed.get("payload");String wo=(String)claimed.get("wo_no");
        try{
            // Receipt lookup precedes version/state validation, including for a previously accepted command.
            JsonNode receipt=course.receipt(a,wo,payload.path("requestKey").asText());
            if(receipt!=null){
                evidence(id,attempt,"RECEIPT",receipt);
                if(TerminalCommandService.matching(payload,receipt)){finish(id,attempt,"ACCEPTED",false,receipt,"已核对原报工回执，不重复报工",null,"RECEIPT_CONFIRMED");linkage(a,id,attempt,receipt);}
                else finish(id,attempt,"UNKNOWN",true,null,"同键回执内容不一致，需要人工复核","RECEIPT_MISMATCH","MISMATCH");
                return s.publicCommand(s.command(id));
            }
            evidence(id,attempt,"RECEIPT_SEARCH",Map.of("found",false,"note","本次分页未找到，不证明历史未执行"));
            if(previousUncertain){finish(id,attempt,"UNKNOWN",true,null,"历史提交结果仍不确定，未找到回执也不能换键重报","RESULT_UNKNOWN","NOT_FOUND_INCONCLUSIVE");return s.publicCommand(s.command(id));}
            JsonNode op=TerminalCommandService.operation(course.operations(a,wo),((Number)claimed.get("op_seq")).intValue());
            JsonNode order=course.order(a,wo);a.workshop(order.path("workshop").asText());
            evidence(id,attempt,"CURRENT_STATE",Map.of("operation",op==null?s.json.nullNode():op,"order",order));
            if(!write){finish(id,attempt,claimed.get("status").toString(),false,null,"已核对当前状态，尚未确认生产接收",null,"CHECKED");return s.publicCommand(s.command(id));}
            long expected=((Number)Optional.ofNullable(claimed.get("reviewed_revision")).orElse(claimed.get("observed_revision"))).longValue();
            if(op==null||!op.hasNonNull("revision")||op.path("revision").asLong()!=expected){
                finish(id,attempt,"REVIEW",false,null,"工序版本已变化，请核对差异；原始命令保持不变","VERSION_CHANGE","PRECHECK_REJECTED");return s.publicCommand(s.command(id));
            }
            if(!"加工中".equals(op.path("status").asText())||!List.of("已下达","投产中").contains(order.path("status").asText())){
                finish(id,attempt,"REJECTED",false,null,"当前工单或工序不能报工，请先由授权人员处理","BUSINESS_CONDITION","PRECHECK_REJECTED");return s.publicCommand(s.command(id));
            }
            // Persist ambiguity BEFORE the HTTP write. A crash here is conservatively UNKNOWN.
            s.tx.executeWithoutResult(tx->{
                var locked=s.lock(id);require(attempt.equals(locked.get("lease_id"))&&"SENDING".equals(locked.get("status")),409,"LEASE_LOST","任务租约已变化，未再次发送");
                s.db.update("update terminal_command set uncertain=true,dispatched=true where id=?",id);
                s.db.update("update command_attempt set outbound=true where id=?",attempt);
            });
            receipt=course.report(a,payload);
            if(!TerminalCommandService.matching(payload,receipt)){finish(id,attempt,"UNKNOWN",true,null,"响应内容与原命令不一致，需核对","RECEIPT_MISMATCH","MISMATCH");}
            else{evidence(id,attempt,"RECEIPT",receipt);finish(id,attempt,"ACCEPTED",false,receipt,"报工已接收；工时与进度分别核对",null,"ACCEPTED");linkage(a,id,attempt,receipt);}
        }catch(CourseClient.CourseFailure failure){
            boolean sent=Boolean.TRUE.equals(s.db.queryForObject("select outbound from command_attempt where id=?",Boolean.class,attempt));
            var decision=ResultPolicy.failure((String)claimed.get("status"),previousUncertain,sent,failure.code,failure.uncertain);
            finish(id,attempt,decision.status(),decision.uncertain(),null,failure.getMessage(),decision.uncertain()?"RESULT_UNKNOWN":failure.code==1002?"AUTH_REQUIRED":"BUSINESS_REJECTION",String.valueOf(failure.code));
            if(failure.code==1002)throw new ApiFailure(401,"AUTH_EXPIRED","请原账号重新登录，历史命令已保留");
            if(failure.code==1003)throw new ApiFailure(403,"COURSE_FORBIDDEN","当前身份无权核对或执行；不能据此判断历史未入账");
        }
        return s.publicCommand(s.command(id));
    }
    void evidence(UUID id,UUID attempt,String kind,Object data){s.tx.executeWithoutResult(tx->s.evidence(id,attempt,kind,data));}
    void finish(UUID id,UUID attempt,String status,boolean uncertain,JsonNode receipt,String message,String kind,String outcome){
        s.tx.executeWithoutResult(tx->{
            var row=s.lock(id);
            s.db.update("update command_attempt set completed_at=now(),outcome=?,message=?,error_code=? where id=?",outcome,Store.shorten(message),outcome,attempt);
            // Fenced completion: stale workers cannot overwrite another attempt.
            if(!attempt.equals(row.get("lease_id")))return;
            s.db.update("update terminal_command set status=?,uncertain=?,receipt=coalesce(?::jsonb,receipt),message=?,lease_id=null,lease_until=null,version=version+1,updated_at=now() where id=?",status,uncertain,receipt==null?null:s.encode(receipt),Store.shorten(message),id);
            if(kind!=null)s.issue(id,kind,message);
            else if("ACCEPTED".equals(status))s.db.update("update exception_case set status='VERIFYING',message=?,version=version+1,updated_at=now() where command_id=? and status<>'RESOLVED'","已确认报工，等待核对联动及处置关闭",id);
        });
    }
    void linkage(Actor a,UUID id,UUID attempt,JsonNode receipt){
        String labor="UNKNOWN",progress="UNKNOWN";var data=new LinkedHashMap<String,Object>();
        boolean revoked=receipt.path("revoked").asBoolean();
        if(revoked)data.put("notice","原报工已撤销，不可当作有效产出；仍需核对工时作废和进度收敛");
        {
            try{
                var rows=course.labor(a,receipt.path("woNo").asText());
                var own=rows.stream().filter(r->receipt.path("reportNo").asText().equals(r.path("sourceReport").asText())).toList();
                var hours=receipt.path("prepHours").decimalValue().add(receipt.path("runHours").decimalValue());
                boolean identity=own.size()==1&&receipt.path("empNo").equals(own.get(0).path("empNo"))&&receipt.path("woNo").equals(own.get(0).path("woNo"))&&receipt.path("opSeq").equals(own.get(0).path("opSeq"));
                labor=own.isEmpty()?"WAITING":revoked?(identity&&"已作废".equals(own.get(0).path("status").asText())?"REVOKED":"WAITING"):
                    identity&&!Set.of("已作废","已驳回").contains(own.get(0).path("status").asText())&&own.get(0).hasNonNull("validHours")&&hours.compareTo(own.get(0).path("validHours").decimalValue())==0?"CONFIRMED":"MISMATCH";
                data.put("labor",own);
            }
            catch(CourseClient.CourseFailure e){labor=e.code==1003?"NO_ACCESS":"UNKNOWN";data.put("laborError",e.getMessage());}
        }
        try{
            var order=course.order(a,receipt.path("woNo").asText());var rows=course.call(a,"GET","/order/work-order/"+course.q(receipt.path("woNo").asText())+"/operation",null);
            var projected=TerminalCommandService.operation(rows,receipt.path("opSeq").asInt());
            var authoritative=TerminalCommandService.operation(course.operations(a,receipt.path("woNo").asText()),receipt.path("opSeq").asInt());
            // Current-state convergence only: no causal per-command acknowledgement exists in the course API.
            progress=projected!=null&&authoritative!=null&&projected.hasNonNull("revision")&&authoritative.hasNonNull("revision")&&projected.path("revision").asLong()==authoritative.path("revision").asLong()&&projected.path("doneQty").asInt(-1)==authoritative.path("doneQty").asInt(-2)&&projected.path("ngQty").asInt(-1)==authoritative.path("ngQty").asInt(-2)&&projected.path("okQty").asInt(-1)==authoritative.path("okQty").asInt(-2)?"OBSERVED":"WAITING";
            data.put("authoritativeOperation",authoritative==null?s.json.nullNode():authoritative);
            data.put("order",order);data.put("projectedOperation",projected==null?s.json.nullNode():projected);
        }catch(CourseClient.CourseFailure e){data.put("progressError",e.getMessage());}
        String finalLabor=labor,finalProgress=progress;
        s.tx.executeWithoutResult(tx->{var locked=s.lock(id);s.evidence(id,attempt,"LINKAGE",data);if(!"ACCEPTED".equals(locked.get("status")))return;s.db.update("update terminal_command set labor_state=?,progress_state=?,linkage_checked_at=now(),version=version+1,updated_at=now() where id=?",finalLabor,finalProgress,id);
            if(revoked){
                var e=s.caseFor(id);boolean changed=e==null||!Boolean.TRUE.equals(((JsonNode)Optional.ofNullable(locked.get("receipt")).orElse(s.json.nullNode())).path("revoked").asBoolean())||!"REVOCATION".equals(e.get("kind"));
                if(changed)s.issue(id,"REVOCATION","原报工已撤销，请按撤销联动核对关闭");
                else if(!"REVOKED".equals(finalLabor)||!"OBSERVED".equals(finalProgress))s.issue(id,"REVOCATION","撤销联动尚未收敛，不能关闭");
            }else if(!"CONFIRMED".equals(finalLabor)||!"OBSERVED".equals(finalProgress))s.issue(id,"LINKAGE_UNCONFIRMED","报工已接收，工时或进度联动尚未确认；请勿重复报工");});
    }
    @Scheduled(fixedDelay=10000,initialDelay=10000)
    public void recoverExpired(){
        s.tx.executeWithoutResult(tx->{
            var rows=s.db.query("select * from terminal_command where status='SENDING' and lease_until<now() for update skip locked limit 30",s::row);
            for(var row:rows){UUID id=(UUID)row.get("id");boolean uncertain=Boolean.TRUE.equals(row.get("uncertain"));
                s.db.update("update command_attempt set completed_at=now(),outcome='LEASE_EXPIRED',message='执行进程中断或租约到期；未自动重发生产命令' where id=? and completed_at is null",row.get("lease_id"));
                s.db.update("update terminal_command set status=?,lease_id=null,lease_until=null,version=version+1,updated_at=now(),message='任务中断，请重新登录核对原结果' where id=?",uncertain?"UNKNOWN":"REGISTERED",id);
                s.issue(id,uncertain?"RESULT_UNKNOWN":"INTERRUPTED","任务中断，原命令保留，不自动冒用身份重发");
            }
        });
    }
}
