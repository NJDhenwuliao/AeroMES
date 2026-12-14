package com.aeromes.extensions.exceptions;

import jakarta.validation.constraints.*;
import java.util.*;
import org.springframework.stereotype.Service;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

/** Case transitions never create production records or change an immutable command. */
@Service
public class ExceptionCaseService {
    final Store s; final CourseClient course;
    public ExceptionCaseService(Store s,CourseClient course){this.s=s;this.course=course;}
    public record Action(@NotNull @PositiveOrZero Long version,@NotBlank String action,@NotBlank @Size(max=500) String reason){}
    Map<String,Object> find(Actor a,UUID caseId){
        var rows=s.db.query("select * from exception_case where id=?",s::row,caseId);
        require(!rows.isEmpty(),404,"NOT_FOUND","异常不存在");
        var e=rows.get(0);s.access(a,s.command((UUID)e.get("command_id")));return e;
    }
    Map<String,Object> action(Actor a,UUID caseId,Action input){
        require(a.manager(),403,"MANAGER_REQUIRED","异常处置需要班组长或主管权限");
        var found=find(a,caseId);UUID id=(UUID)found.get("command_id");
        // Read remote state before opening a DB transaction; revalidate both local versions afterwards.
        var before=s.command(id);Object op=null;
        if("review".equals(input.action())){
            require(!Boolean.TRUE.equals(before.get("uncertain")),409,"UNCERTAIN_RESULT","历史结果不确定，不能批准重新提交");
            op=TerminalCommandService.operation(course.operations(a,(String)before.get("wo_no")),((Number)before.get("op_seq")).intValue());
            require(op!=null,409,"OPERATION_MISSING","工序已不存在");
        }
        var reviewOp=(com.fasterxml.jackson.databind.JsonNode)op;
        s.tx.executeWithoutResult(tx->{
            // Uniform lock ordering: command first, then case (also used by coordinator).
            var c=s.lock(id);s.access(a,c);
            var e=s.db.query("select * from exception_case where id=? for update",s::row,caseId).get(0);
            require(((Number)e.get("version")).longValue()==input.version(),409,"VERSION_CONFLICT","异常已被其他人更新，请刷新后操作");
            String state=(String)e.get("status"),next=state,verb=input.action();
            if("claim".equals(verb)){
                require(Set.of("OPEN","VERIFYING").contains(state)&&e.get("assignee_id")==null,409,"ALREADY_CLAIMED","异常已被认领或已关闭");
                s.db.update("update exception_case set assignee_id=?,assignee_emp=? where id=?",a.id(),a.empNo(),caseId);next="CLAIMED";
            }else{
                require(e.get("assignee_id")!=null&&((Number)e.get("assignee_id")).longValue()==a.id(),409,"ASSIGNEE_REQUIRED","请由当前认领人操作");
                switch(verb){
                    case "start" -> {require("CLAIMED".equals(state),409,"STATE_CONFLICT","当前不能开始处置");next="IN_PROGRESS";}
                    case "note" -> {}
                    case "review" -> {
                        require(!Boolean.TRUE.equals(c.get("uncertain"))&&!Set.of("SENDING","ACCEPTED","ABANDONED").contains(c.get("status")),409,"REVIEW_DENIED","该命令当前不能批准重新提交");
                        require(Objects.equals(before.get("version"),c.get("version")),409,"VERSION_CONFLICT","核对期间命令已变化，请刷新");
                        require(reviewOp.hasNonNull("revision")&&"加工中".equals(reviewOp.path("status").asText()),409,"OPERATION_NOT_RUNNING","请先在课程页面恢复工序，再核对批准");
                        s.db.update("update terminal_command set reviewed_revision=?,status='REGISTERED',version=version+1,updated_at=now(),message='已复核新版本，等待原账号提交' where id=?",reviewOp.path("revision").asLong(),id);
                        s.evidence(id,null,"REVIEW_APPROVAL",Map.of("operation",reviewOp,"reason",input.reason(),"actor",a.empNo()));next="IN_PROGRESS";
                    }
                    case "resolve" -> {
                        String resolution=resolution(c);
                        require(resolution!=null,409,"EVIDENCE_REQUIRED","先核对有效报工或撤销报工的联动，不能手工宣告成功");
                        if(!"ABANDONED".equals(resolution))require(c.get("linkage_checked_at")!=null&&java.time.Instant.parse(c.get("linkage_checked_at").toString()).isAfter(java.time.Instant.now().minusSeconds(300)),409,"EVIDENCE_EXPIRED","联动核对已过期，请重新核对再关闭");
                        s.db.update("update exception_case set resolution_code=? where id=?",resolution,caseId);
                        require(!"RESOLVED".equals(state),409,"STATE_CONFLICT","异常已经关闭");next="RESOLVED";
                    }
                    case "reopen" -> {require("RESOLVED".equals(state),409,"STATE_CONFLICT","只有已关闭异常可重开");s.db.update("update exception_case set resolution_code=null where id=?",caseId);next="IN_PROGRESS";}
                    default -> throw new ApiFailure(400,"ACTION_INVALID","不支持该处置动作");
                }
            }
            s.db.update("update exception_case set status=?,message=?,version=version+1,updated_at=now() where id=?",next,input.reason(),caseId);
            s.db.update("insert into case_action(id,case_id,actor_id,actor_emp,action,reason,before_state,after_state) values(?,?,?,?,?,?,?,?)",UUID.randomUUID(),caseId,a.id(),a.empNo(),verb,input.reason(),state,next);
        });
        return s.detail(a,id);
    }
    static String resolution(Map<String,Object> c){
        if("ABANDONED".equals(c.get("status")))return "ABANDONED";
        if(!"ACCEPTED".equals(c.get("status"))||!"OBSERVED".equals(c.get("progress_state")))return null;
        var receipt=(com.fasterxml.jackson.databind.JsonNode)c.get("receipt");boolean revoked=receipt!=null&&receipt.path("revoked").asBoolean();
        return revoked&&"REVOKED".equals(c.get("labor_state"))?"REVOCATION_CONFIRMED":!revoked&&"CONFIRMED".equals(c.get("labor_state"))?"PRODUCTION_CONFIRMED":null;
    }
    Map<String,Object> abandon(Actor a,UUID id,Action input){
        s.tx.executeWithoutResult(tx->{
            var c=s.lock(id);s.access(a,c);
            require(((Number)c.get("owner_id")).longValue()==a.id(),403,"ORIGINAL_ACTOR_REQUIRED","仅原提交人可放弃");
            require(((Number)c.get("version")).longValue()==input.version(),409,"VERSION_CONFLICT","命令已变化，请刷新");
            require(!Boolean.TRUE.equals(c.get("uncertain"))&&Set.of("REGISTERED","REJECTED","REVIEW").contains(c.get("status")),409,"ABANDON_DENIED","结果不确定或已接收命令不能放弃");
            s.db.update("update terminal_command set status='ABANDONED',message=?,version=version+1,updated_at=now() where id=?",input.reason(),id);
            s.issue(id,"ABANDONED","原提交人已放弃未入账命令");
            var e=s.caseFor(id);
            s.db.update("insert into case_action(id,case_id,actor_id,actor_emp,action,reason,before_state,after_state) values(?,?,?,?,?,?,?,?)",UUID.randomUUID(),e.get("id"),a.id(),a.empNo(),"abandon",input.reason(),e.get("status"),e.get("status"));
        });return s.detail(a,id);
    }
}
