package com.aeromes.labor.control;
import com.aeromes.labor.domain.*;
import com.aeromes.labor.mapper.*;
import com.aeromes.labor.dto.*;
import com.aeromes.api.dto.*;
import com.aeromes.api.feign.*;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.sync.SyncTaskService;
import com.aeromes.common.util.SeqGenerator;
import static com.aeromes.common.util.Rules.*;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.BeanUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.math.*;
import java.time.*;
@Service @RequiredArgsConstructor public class LaborSettlementAppService {
    private final LaborRecordMapper records;private final PunchRecordMapper punches;private final CostCollectionMapper costs;
    private final AssignmentAppService assignment;private final ProcessFeign process;private final OrderFeign orders;
    private final SeqGenerator seq;private final JdbcTemplate jdbc;private final SyncTaskService tasks;
    public BigDecimal calculateHours(LaborRecord record) {return record.calculateValidHours();}
    public void validateAbnormal(LaborRecord record) {
        BigDecimal hours=calculateHours(record);require(zero(record.getPrepHours()).signum()>=0&&zero(record.getRunHours()).signum()>=0&&hours.compareTo(BigDecimal.valueOf(12))<=0,"有效工时必须在0至12小时内");
        if(hours.compareTo(BigDecimal.valueOf(8))>0)text(record.getAbnormalNote(),"加班/异常说明");
        record.setRate(hours.compareTo(BigDecimal.valueOf(8))>0?BigDecimal.valueOf(1.5):BigDecimal.ONE);
    }
    private void ownership(LaborRecord record) {scope(record.getWorkshop());if(UserContext.hasRole("OPERATOR")&&!UserContext.isAdmin())require(Objects.equals(UserContext.getEmpNo(),record.getEmpNo()),"只能登记本人工时");}
    private void dailyLimit(LaborRecord record) {
        BigDecimal other=jdbc.queryForObject("select coalesce(sum(coalesce(valid_hours,0)),0) from labor_record where emp_no=? and work_date=? and status not in ('已驳回','已作废') and deleted=0 and id<>?",BigDecimal.class,record.getEmpNo(),record.getWorkDate(),record.getId()==null?-1L:record.getId());
        require(other.add(record.getValidHours()).compareTo(BigDecimal.valueOf(12))<=0,"当日累计登记工时超过12小时");
    }
    private LaborRecord lockRecord(String no) {
        LaborRecord initial=records.selectOne(new QueryWrapper<LaborRecord>().eq("labor_no",no));require(initial!=null,"工时不存在");
        assignment.lockWorker(initial.getEmpNo());
        jdbc.queryForList("select id from labor_record where labor_no=? for update",no);
        return records.selectOne(new QueryWrapper<LaborRecord>().eq("labor_no",no));
    }
    private String number() {String no;do{no=seq.next("LBR");}while(records.selectCount(new QueryWrapper<LaborRecord>().eq("labor_no",no))>0);return no;}
    @Transactional public LaborRecord registerLabor(LaborCommand cmd) {
        LaborRecord row=cmd.getLaborNo()==null?new LaborRecord():lockRecord(cmd.getLaborNo());require(row!=null,"工时不存在");
        if(row.getId()!=null){require(Objects.equals(row.getEmpNo(),cmd.getEmpNo())&&Objects.equals(row.getWoNo(),cmd.getWoNo())&&Objects.equals(row.getOpSeq(),cmd.getOpSeq()),"补正工时不能改变人员、工单或工序");ownership(row);require(List.of("待登记","已驳回").contains(row.getStatus()),"已提交工时不可再次登记");require(row.getSourceReport()==null,"报工来源工时由报工流程管理");}
        Worker worker=assignment.lockWorker(cmd.getEmpNo());WorkOrderView order=remote(orders.getWorkOrder(cmd.getWoNo()));
        BeanUtils.copyProperties(cmd,row);row.setEmpName(worker.getEmpName());row.setWorkshop(order.getWorkshop());ownership(row);
        require(!cmd.getWorkDate().isAfter(LocalDate.now()),"工时日期不能在未来");require(assignment.assigned(row.getWoNo(),row.getOpSeq(),row.getEmpNo()),"工人未派到该工序");
        WoOperationView op=remote(process.operations(cmd.getWoNo())).stream().filter(x->x.getOpSeq().equals(cmd.getOpSeq())).findFirst().orElseThrow(()->new IllegalArgumentException("工序不存在"));row.setOpName(op.getOpName());
        Integer duplicated=jdbc.queryForObject("select count(*) from labor_record where emp_no=? and wo_no=? and op_seq=? and work_date=? and source_report is not null and status<>'已作废' and deleted=0",Integer.class,row.getEmpNo(),row.getWoNo(),row.getOpSeq(),row.getWorkDate());require(duplicated==0,"当日该工序已有报工来源工时，不能重复手工登记");
        validateAbnormal(row);dailyLimit(row);row.setStatus("待登记");row.submitAudit();
        if(row.getId()==null){row.setLaborNo(number());records.insert(row);}else records.updateById(row);return row;
    }
    @Transactional public void reportLabor(LaborReportDTO event) {
        text(event.getReportNo(),"报工单号");Worker employee=assignment.lockWorker(event.getEmpNo());
        LaborRecord existing=records.selectOne(new QueryWrapper<LaborRecord>().eq("source_report",event.getReportNo()));
        if(Boolean.TRUE.equals(event.getRevoked())) {
            if(existing==null){LaborRecord tomb=new LaborRecord();BeanUtils.copyProperties(event,tomb);tomb.setLaborNo(number());tomb.setSourceReport(event.getReportNo());tomb.setStatus("已作废");tomb.setWorkDate(event.getWorkDate()==null?LocalDate.now():event.getWorkDate());tomb.setValidHours(BigDecimal.ZERO);records.insert(tomb);return;}
            if("已作废".equals(existing.getStatus()))return;
            if(List.of("已审核","已结算").contains(existing.getStatus()))includeCost(existing,true);
            existing.setStatus("已作废");records.updateById(existing);return;
        }
        if(existing!=null)return;
        LaborRecord row=new LaborRecord();BeanUtils.copyProperties(event,row);row.setEmpName(employee.getEmpName());row.setSourceReport(event.getReportNo());row.setLaborNo(number());row.setStatus("待登记");
        row.setAbnormalNote("报工同步 "+event.getReportNo());validateAbnormal(row);dailyLimit(row);
        Integer manual=jdbc.queryForObject("select count(*) from labor_record where emp_no=? and wo_no=? and op_seq=? and work_date=? and source_report is null and status not in ('已驳回','已作废') and deleted=0",Integer.class,row.getEmpNo(),row.getWoNo(),row.getOpSeq(),row.getWorkDate());require(manual==0,"已有同日同工序手工工时，请先处理重复登记");
        row.submitAudit();records.insert(row);
    }
    @Transactional public void approveLabor(String no,boolean pass,String reason) {
        LaborRecord row=lockRecord(no);scope(row.getWorkshop());
        if(pass&&List.of("已审核","已结算").contains(row.getStatus()))return;
        require("待审核".equals(row.getStatus()),"仅待审核工时可审批");
        if(!pass){text(reason,"驳回原因");row.setStatus("已驳回");row.setRejectReason(reason);records.updateById(row);return;}
        assignment.lockWorker(row.getEmpNo());validateAbnormal(row);dailyLimit(row);row.setStatus("已审核");row.setAuditedBy(UserContext.getEmpName());row.setAuditedAt(LocalDateTime.now());records.updateById(row);includeCost(row,false);
    }
    private void includeCost(LaborRecord row,boolean reverse) {
        BigDecimal rate=BigDecimal.valueOf(50);BigDecimal amount=reverse?row.getValidHours().multiply(zero(row.getRate())).multiply(rate).negate():row.includeCost(rate);
        jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"cost:"+row.getWoNo()+":"+YearMonth.from(row.getWorkDate()));
        String month=YearMonth.from(row.getWorkDate()).toString();CostCollection cost=costs.selectOne(new QueryWrapper<CostCollection>().eq("collect_month",month).eq("wo_no",row.getWoNo()));
        if(cost==null){cost=new CostCollection();cost.setCollectMonth(month);cost.setWoNo(row.getWoNo());cost.setLaborRate(rate);cost.summarizeCost(amount);costs.insert(cost);}else{cost.summarizeCost(amount);costs.updateById(cost);}
        OrderAdjustmentDTO event=new OrderAdjustmentDTO();event.setCommandKey("cost:"+row.getLaborNo()+":"+reverse);event.setWoNo(row.getWoNo());event.setLaborCostDelta(amount);event.setLaborHoursDelta(reverse?row.getValidHours().negate():row.getValidHours());tasks.enqueue(event.getCommandKey(),"ORDER_COST",event);
    }
    @Transactional public void settleLabor(String no) {
        LaborRecord row=lockRecord(no);scope(row.getWorkshop());
        if("已结算".equals(row.getStatus()))return;require("已审核".equals(row.getStatus()),"仅已审核工时可结算");
        row.setStatus("已结算");row.setSettledBy(UserContext.getEmpName());row.setSettledAt(LocalDateTime.now());records.updateById(row);
    }
    @Transactional public void voidManualLabor(String no,String reason) {
        text(reason,"作废原因");require(reason.length()<=300,"作废原因最多300字");
        LaborRecord row=lockRecord(no);scope(row.getWorkshop());
        require(row.getSourceReport()==null,"报工来源工时请撤销原报工");assignment.lockWorker(row.getEmpNo());
        if("已作废".equals(row.getStatus()))return;
        if(List.of("已审核","已结算").contains(row.getStatus()))includeCost(row,true);
        row.setStatus("已作废");row.setAbnormalNote(reason);records.updateById(row);
    }
    @Transactional public void resubmitReportLabor(String no,String note) {
        LaborRecord row=lockRecord(no);ownership(row);
        require(row.getSourceReport()!=null&&"已驳回".equals(row.getStatus()),"仅已驳回的报工工时可补正说明");text(note,"补正说明");require(note.length()<=300,"补正说明最多300字");
        assignment.lockWorker(row.getEmpNo());row.setAbnormalNote(note);validateAbnormal(row);dailyLimit(row);row.submitAudit();records.updateById(row);
    }
    @Transactional public LaborRecord clockIn(LaborCommand cmd) {
        Worker worker=assignment.lockWorker(cmd.getEmpNo());require(assignment.assigned(cmd.getWoNo(),cmd.getOpSeq(),cmd.getEmpNo()),"未派工不能打卡");
        Long opened=records.selectCount(new QueryWrapper<LaborRecord>().eq("emp_no",cmd.getEmpNo()).eq("status","待登记"));require(opened==0,"已有未完成的打卡工时");
        LaborRecord row=new LaborRecord();BeanUtils.copyProperties(cmd,row);row.setEmpName(worker.getEmpName());row.setWorkshop(remote(orders.getWorkOrder(cmd.getWoNo())).getWorkshop());ownership(row);
        row.setLaborNo(number());row.setStatus("待登记");row.setWorkDate(LocalDate.now());row.setValidHours(BigDecimal.ZERO);records.insert(row);punch(row,"开工");return row;
    }
    @Transactional public LaborRecord clockOut(String no) {
        LaborRecord row=lockRecord(no);ownership(row);require("待登记".equals(row.getStatus()),"工时已提交");
        PunchRecord start=punches.selectOne(new QueryWrapper<PunchRecord>().eq("labor_no",no).eq("punch_type","开工").orderByDesc("id").last("limit 1"));require(start!=null,"没有开工打卡");
        require(records.selectCount(new QueryWrapper<LaborRecord>().eq("emp_no",row.getEmpNo()).eq("wo_no",row.getWoNo()).eq("op_seq",row.getOpSeq()).eq("work_date",row.getWorkDate()).isNotNull("source_report").ne("status","已作废"))==0,"已有报工来源工时，不能重复计入打卡工时");
        assignment.lockWorker(row.getEmpNo());row.setPrepHours(BigDecimal.ZERO);row.setRunHours(BigDecimal.valueOf(Duration.between(start.getPunchTime(),LocalDateTime.now()).toSeconds()).divide(BigDecimal.valueOf(3600),2,RoundingMode.HALF_UP));validateAbnormal(row);dailyLimit(row);row.submitAudit();records.updateById(row);punch(row,"完工");return row;
    }
    private void punch(LaborRecord row,String type){PunchRecord punch=new PunchRecord();punch.setLaborNo(row.getLaborNo());punch.setPunchPoint(row.getWorkshop());punch.enterTime(type,LocalDateTime.now());punches.insert(punch);}
}
