package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Service;
import static com.aeromes.extensions.exceptions.ApiFailure.require;

@Service
public class TerminalCommandService {
    private final Store store;private final CourseClient course;
    private final ReentrantLock[] registrationLocks=new ReentrantLock[256];
    public TerminalCommandService(Store store,CourseClient course){this.store=store;this.course=course;Arrays.setAll(registrationLocks,i->new ReentrantLock());}
    ObjectNode canonical(CommandRequest.Payload p,UUID id){
        require(p.ngQty()<=p.reportQty()&&p.prepHours().add(p.runHours()).compareTo(BigDecimal.valueOf(12))<=0,400,"QUANTITY_INVALID","数量或工时越界");
        if(p.ngQty()>0)require(Set.of("返工","返修","报废","让步接收").contains(Objects.toString(p.disposition(),""))&&p.defectItem()!=null&&!p.defectItem().isBlank(),400,"DEFECT_REQUIRED","不良处置和缺陷项必填");
        ObjectNode n=store.json.createObjectNode();
        n.put("woNo",p.woNo());n.put("opSeq",p.opSeq());n.put("empNo",p.empNo());n.put("reportQty",p.reportQty());n.put("ngQty",p.ngQty());
        n.put("prepHours",p.prepHours().stripTrailingZeros());n.put("runHours",p.runHours().stripTrailingZeros());
        if(p.disposition()==null)n.putNull("disposition");else n.put("disposition",p.disposition());
        if(p.defectItem()==null)n.putNull("defectItem");else n.put("defectItem",p.defectItem());
        n.put("requestKey","terminal:"+id);return n;
    }
    Map<String,Object> register(Actor a,UUID id,CommandRequest request){
        var lock=registrationLocks[(id.hashCode()&Integer.MAX_VALUE)%registrationLocks.length];
        lock.lock();try{return registerLocked(a,id,request);}finally{lock.unlock();}
    }
    private Map<String,Object> registerLocked(Actor a,UUID id,CommandRequest request){
        require(a.has("OPERATOR")||a.has("TEAM_LEADER"),403,"ROLE_DENIED","仅工人、班组长或管理员可登记报工");
        require(a.empNo().equals(request.payload().empNo())||a.has("TEAM_LEADER"),403,"DELEGATION_DENIED","不能冒用其他工号报工");
        ObjectNode payload=canonical(request.payload(),id);
        String hash;
        try{hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(store.encode(payload).getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalStateException(e);}
        var existing=store.db.queryForList("select id from terminal_command where id=?",id);
        if(!existing.isEmpty())return checkReplay(a,id,hash,request);
        JsonNode order=course.order(a,request.payload().woNo());String workshop=order.path("workshop").asText();a.workshop(workshop);
        JsonNode op=operation(course.operations(a,request.payload().woNo()),request.payload().opSeq());
        require(op!=null,404,"OPERATION_MISSING","工序不存在");
        // Original actor assignment will also be checked atomically by the production service at dispatch.
        var assignments=course.page(a,"/labor/assignment/page?woNo="+course.q(request.payload().woNo()));
        require(request.priorSubmission()||assignments.stream().anyMatch(r->r.path("opSeq").asInt()==request.payload().opSeq()&&r.path("empNo").asText().equals(request.payload().empNo())&&!r.path("status").asText().equals("已取消")),403,"ASSIGNMENT_REQUIRED","报工人员没有该工序有效派工");
        String finalHash=hash;
        store.tx.executeWithoutResult(tx->{
            int added=store.db.update("insert into terminal_command(id,owner_id,owner_emp,reported_for,device_id,wo_no,op_seq,workshop,captured_at,observed_revision,payload,payload_hash,snapshot) values(?,?,?,?,?,?,?,?,?,?,?::jsonb,?,?::jsonb) on conflict(id) do nothing",id,a.id(),a.empNo(),request.payload().empNo(),request.deviceId(),request.payload().woNo(),request.payload().opSeq(),workshop,request.capturedAt(),request.observedRevision(),store.encode(payload),finalHash,store.encode(op));
            if(added>0){
                store.evidence(id,null,"REGISTRATION",Map.of("operation",op,"order",order,"note","登记时实时快照；离线采集版本另存observedRevision"));
                if(request.priorSubmission()){
                    store.db.update("update terminal_command set prior_submission=true,dispatched=true,uncertain=true,status='UNKNOWN',message='旧版终端曾尝试提交，仅允许核对原回执' where id=?",id);
                    store.issue(id,"RESULT_UNKNOWN","从旧版迁入的历史命令，不能据查无记录重发");
                }
            }
        });
        return checkReplay(a,id,hash,request);
    }
    private Map<String,Object> checkReplay(Actor a,UUID id,String hash,CommandRequest r){
        var c=store.command(id);require(((Number)c.get("owner_id")).longValue()==a.id(),403,"OWNER_REQUIRED","不能替其他账号登记相同命令");
        require(r.priorSubmission()==Boolean.TRUE.equals(c.get("prior_submission"))&&hash.equals(c.get("payload_hash"))&&r.deviceId().equals(c.get("device_id"))&&r.observedRevision().longValue()==((Number)c.get("observed_revision")).longValue()&&r.capturedAt().toInstant().equals(OffsetDateTime.parse(c.get("captured_at").toString()).toInstant()),409,"COMMAND_CONTENT_CHANGED","同一命令号的原始内容不能修改");
        return store.publicCommand(c);
    }
    static JsonNode operation(JsonNode rows,int seq){if(rows!=null&&rows.isArray())for(var row:rows)if(row.path("opSeq").asInt()==seq)return row;return null;}
    static boolean matching(JsonNode payload,JsonNode receipt){
        if(receipt==null||receipt.isNull())return false;
        for(String key:List.of("woNo","opSeq","empNo","reportQty","ngQty","requestKey"))if(!payload.path(key).equals(receipt.path(key)))return false;
        for(String key:List.of("prepHours","runHours"))if(!receipt.hasNonNull(key)||!receipt.path(key).isNumber()||payload.path(key).decimalValue().compareTo(receipt.path(key).decimalValue())!=0)return false;
        for(String key:List.of("disposition","defectItem"))if(!Objects.equals(nullable(payload.get(key)),nullable(receipt.get(key))))return false;
        return receipt.hasNonNull("reportNo");
    }
    static String nullable(JsonNode n){return n==null||n.isNull()||n.asText().isBlank()?null:n.asText();}
}
