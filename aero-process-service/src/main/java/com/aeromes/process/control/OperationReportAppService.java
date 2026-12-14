package com.aeromes.process.control;
import com.aeromes.process.domain.*;
import com.aeromes.process.mapper.*;
import com.aeromes.process.dto.*;
import com.aeromes.api.dto.*;
import com.aeromes.api.feign.*;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.sync.SyncTaskService;
import com.aeromes.common.util.SeqGenerator;
import static com.aeromes.common.util.Rules.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.BeanUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.math.*;
import java.time.*;

@Service @RequiredArgsConstructor
public class OperationReportAppService {
    private final WoOperationMapper operations;
    private final ReportRecordMapper reports;
    private final InspectionRecordMapper inspections;
    private final OperationLogMapper logs;
    private final OrderFeign orders;
    private final MaterialFeign materials;
    private final LaborFeign labor;
    private final JdbcTemplate jdbc;
    private final SyncTaskService tasks;
    private final SeqGenerator seq;
    private final ResourceOccupancyAppService occupancy;

    @Transactional public List<WoOperation> listOperations(String woNo) {
        text(woNo,"工单号"); WorkOrderView order=remote(orders.getWorkOrder(woNo)); require(order!=null,"工单不存在"); scope(order.getWorkshop());
        jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"execution:"+woNo);
        List<WoOperation> local=operations.selectList(new LambdaQueryWrapper<WoOperation>().eq(WoOperation::getWoNo,woNo).orderByAsc(WoOperation::getOpSeq));
        if(!local.isEmpty()) return local;
        for(WoOperationView view:remote(orders.listOperations(woNo))) {
            WoOperation op=new WoOperation(); BeanUtils.copyProperties(view,op); op.setWorkshop(order.getWorkshop()); op.setRevision(0L);
            op.setTransferred("已完工".equals(op.getStatus())); op.setInspectionQty(0); op.setReworkPending(0);
            operations.insert(op);
        }
        return operations.selectList(new LambdaQueryWrapper<WoOperation>().eq(WoOperation::getWoNo,woNo).orderByAsc(WoOperation::getOpSeq));
    }
    private WoOperation lock(OperationCommand cmd) {
        listOperations(cmd.getWoNo()); WoOperation op=operations.lock(cmd.getWoNo(),cmd.getOpSeq()); require(op!=null,"工序不存在"); scope(op.getWorkshop()); return op;
    }
    private void operator(WoOperation op) {
        if(UserContext.isAdmin() || UserContext.hasRole("TEAM_LEADER") || UserContext.hasRole("SUPERVISOR")) return;
        require(Boolean.TRUE.equals(remote(labor.assigned(op.getWoNo(),op.getOpSeq(),UserContext.getEmpNo()))),"当前工人未被派到该工序");
    }
    public void validateCraftReady(WoOperation op) {
        WorkOrderView order=remote(orders.getWorkOrder(op.getWoNo()));
        require(List.of("已下达","投产中").contains(order.getStatus()),"工单尚未下达或已暂停");
        List<WoOperation> before=operations.selectList(new LambdaQueryWrapper<WoOperation>().eq(WoOperation::getWoNo,op.getWoNo()).lt(WoOperation::getOpSeq,op.getOpSeq()).orderByDesc(WoOperation::getOpSeq));
        if(!before.isEmpty()) {
            WoOperation prev=before.get(0); require("已完工".equals(prev.getStatus()) && Boolean.TRUE.equals(prev.getTransferred()),"前道工序尚未完工并转下道");
            op.setPlanQty(prev.getOkQty());
        }
        require(Boolean.TRUE.equals(remote(materials.feedingReady(op.getWoNo()))),"物料尚未按定额发放完成");
        require(zero(op.getPlanQty())>0,"无可加工数量");
        require(op.queryStdHours()!=null && op.queryStdHours().signum()>0,"工序未配置标准工时");
    }
    @Transactional public void startOperation(OperationCommand cmd) {
        WoOperation op=lock(cmd); operator(op); validateCraftReady(op); op.start(); occupancy.activate(op.getWoNo(),op.getOpSeq()); save(op,"开工",0,null);
    }
    @Transactional public ReportRecord reportOperation(ReportCommand cmd) { return generateReportRecord(cmd); }
    @Transactional public ReportRecord generateReportRecord(ReportCommand cmd) {
        WoOperation op=lock(cmd); operator(op);
        if(cmd.getRequestKey()!=null && !cmd.getRequestKey().isBlank()) {
            ReportRecord existing=reports.selectOne(new LambdaQueryWrapper<ReportRecord>().eq(ReportRecord::getRequestKey,cmd.getRequestKey()));
            if(existing!=null) {
                String requestedEmp=cmd.getEmpNo()==null||cmd.getEmpNo().isBlank()?UserContext.getEmpNo():cmd.getEmpNo();
                require(Objects.equals(existing.getEmpNo(),requestedEmp)&&Objects.equals(existing.getDisposition(),cmd.getDisposition())&&Objects.equals(existing.getDefectItem(),cmd.getDefectItem()),"同一请求键的报工人员或处置内容不能变更");
                require(existing.getWoNo().equals(cmd.getWoNo()) && existing.getOpSeq().equals(cmd.getOpSeq()) && Objects.equals(existing.getReportQty(),cmd.getReportQty()) && Objects.equals(existing.getNgQty(),cmd.getNgQty()) && zero(existing.getPrepHours()).compareTo(zero(cmd.getPrepHours()))==0 && zero(existing.getRunHours()).compareTo(zero(cmd.getRunHours()))==0,"同一请求键的报工内容不能变更");
                return existing;
            }
        }
        BigDecimal hours=zero(cmd.getPrepHours()).add(zero(cmd.getRunHours())); require(hours.compareTo(BigDecimal.valueOf(12))<=0,"单次工时不能超过12小时");
        require(List.of("已下达","投产中").contains(remote(orders.getWorkOrder(op.getWoNo())).getStatus()),"工单已暂停或结束，不能报工");
        int ng=zero(cmd.getNgQty()), qty=zero(cmd.getReportQty()); require(qty>0&&ng>=0&&ng<=qty,"报工数须大于零，不良数须在0至报工数之间");require(zero(cmd.getPrepHours()).signum()>=0&&zero(cmd.getRunHours()).signum()>=0,"工时不得为负");
        if(ng>0) { require(List.of("返工","返修","报废","让步接收").contains(Objects.toString(cmd.getDisposition(),"")),"不良品必须指定处置方式"); text(cmd.getDefectItem(),"不良项"); }
        String employee=cmd.getEmpNo();
        if(employee==null || employee.isBlank()) employee=UserContext.getEmpNo();
        if(!Objects.equals(employee,UserContext.getEmpNo())) require(UserContext.isAdmin()||UserContext.hasRole("TEAM_LEADER"),"仅班组长可代报工");
        require(Boolean.TRUE.equals(remote(labor.assigned(op.getWoNo(),op.getOpSeq(),employee))),"报工工号必须为该工序已派工人员");
        // 返工再次报工消耗返工待处理数，不再次增加原始投入量。
        boolean rework=zero(op.getReworkPending())>0;
        if(rework) {
            require("加工中".equals(op.getStatus()) && qty<=op.getReworkPending(),"返工数量越界");
            op.setReworkPending(op.getReworkPending()-qty); op.setOkQty(zero(op.getOkQty())+qty-ng); op.setNgQty(zero(op.getNgQty())-(qty-ng));
            op.setActualHours(zero(op.getActualHours()).add(hours)); op.setInspectionQty(zero(op.getInspectionQty())+qty);
            if(op.getReworkPending()==0) op.setStatus("待检验");
        } else op.report(qty,qty-ng,ng,hours);
        ReportRecord row=new ReportRecord(); BeanUtils.copyProperties(cmd,row); row.setId(null);
        do { row.setReportNo(seq.next("REP")); } while(reports.selectCount(new LambdaQueryWrapper<ReportRecord>().eq(ReportRecord::getReportNo,row.getReportNo()))>0);
        row.setEmpNo(employee); row.setReporter(UserContext.getEmpName()); row.setWorkshop(op.getWorkshop()); row.setReinspection(rework);
        row.setWorkDate(LocalDate.now()); row.setOkQty(qty-ng); row.setNgQty(ng); row.submit(); reports.insert(row);
        LaborReportDTO event=new LaborReportDTO(); BeanUtils.copyProperties(row,event); event.setEmpName(row.getReporter()); event.setOpName(op.getOpName());
        tasks.enqueue("labor:"+row.getReportNo(),"REPORT_LABOR",event);
        if("待检验".equals(op.getStatus()))occupancy.releaseOperation(op.getWoNo(),op.getOpSeq()); save(op,"报工",qty,row.getReportNo()); return row;
    }
    @Transactional public void completeOperation(OperationCommand cmd) {
        WoOperation op=lock(cmd); operator(op);
        if("待检验".equals(op.getStatus()))return;
        require("加工中".equals(op.getStatus()) && zero(op.getDoneQty())==op.getPlanQty(),"数量未完成，不能提交完工检验");
        op.setStatus("待检验"); save(op,"提交检验",0,null);
    }
    @Transactional public void holdOperation(OperationCommand cmd) {
        WoOperation op=lock(cmd); operator(op); require("加工中".equals(op.getStatus()),"仅加工中工序可挂起"); text(cmd.getHoldReason(),"挂起原因");
        op.setStatus("已挂起"); op.setHoldReason(cmd.getHoldReason()); save(op,"挂起",0,cmd.getHoldReason());
    }
    @Transactional public void resumeOperation(OperationCommand cmd) {
        WoOperation op=lock(cmd); operator(op); require("已挂起".equals(op.getStatus()),"仅已挂起工序可恢复");
        WorkOrderView order=remote(orders.getWorkOrder(op.getWoNo())); require(!"暂停".equals(order.getStatus()),"请先恢复工单"); op.setStatus("加工中"); op.setHoldReason(""); save(op,"恢复",0,null);
    }
    public void decideTransfer(WoOperation op) { require("已完工".equals(op.getStatus()) && zero(op.getReworkPending())==0,"工序未完工或仍需返工"); }
    @Transactional public void transferOperation(OperationCommand cmd) {
        WoOperation op=lock(cmd); operator(op); decideTransfer(op); if(Boolean.TRUE.equals(op.getTransferred())) return;
        require(List.of("已下达","投产中","已完工").contains(remote(orders.getWorkOrder(op.getWoNo())).getStatus()),"工单已暂停或关闭，不能转序");
        op.transferToNext(); save(op,"转下道",op.getOkQty(),null);
    }
    @Transactional public InspectionRecord inspect(InspectionCommand cmd) {
        WoOperation op=lock(cmd); require("待检验".equals(op.getStatus()),"仅待检验工序可以录入检验");
        require(List.of("已下达","投产中").contains(remote(orders.getWorkOrder(op.getWoNo())).getStatus()),"工单已暂停或结束，不能提交检验");
        if(Boolean.TRUE.equals(op.getKeyOp()) || "让步接收".equals(cmd.getResult())) require(UserContext.isAdmin()||UserContext.hasRole("QC"),"关键工序及让步接收须由质量检验员签认");
        int quantity=zero(op.getInspectionQty()); require(quantity>0,"没有待检验批次"); require(cmd.getNgQty()!=null&&cmd.getNgQty()>=0&&cmd.getNgQty()<=quantity,"不良数须在0至待检数量之间");
        require(List.of("自检","互检","专检","首件","终检","巡检").contains(Objects.toString(cmd.getInspectType(),"")),"检验类型无效");
        require(List.of("合格","返工","返修","报废","让步接收").contains(cmd.getResult()),"检验结论无效");
        if(Boolean.TRUE.equals(op.getKeyOp())) require(List.of("专检","首件","终检").contains(cmd.getInspectType()),"关键工序须专检、首件或终检签认");
        InspectionRecord row=new InspectionRecord(); BeanUtils.copyProperties(cmd,row); row.setWorkshop(op.getWorkshop());
        do { row.setInspectNo(seq.next("INS")); } while(inspections.selectCount(new LambdaQueryWrapper<InspectionRecord>().eq(InspectionRecord::getInspectNo,row.getInspectNo()))>0);
        row.setInspectedQty(quantity); row.setInspector(UserContext.getEmpName()); row.setInspectTime(LocalDateTime.now());
        row.setReinspection(inspections.selectCount(new LambdaQueryWrapper<InspectionRecord>().eq(InspectionRecord::getWoNo,op.getWoNo()).eq(InspectionRecord::getOpSeq,op.getOpSeq()))>0);
        if("合格".equals(cmd.getResult())) { require(cmd.getNgQty()==0 && zero(op.getNgQty())==0,"存在不良品，须选择返工、报废或让步处置"); row.judgePass(); }
        else { require(cmd.getNgQty()>0,"不良处置数量必须大于零"); text(cmd.getDefectItem(),"缺陷项"); }
        // 当前批次检验结论作为最终数量权威，先从原报工结果中替换本批不良数。
        if(!"合格".equals(cmd.getResult())) { op.setNgQty(cmd.getNgQty()); op.setOkQty(op.getDoneQty()-cmd.getNgQty()); }
        if(List.of("返工","返修").contains(cmd.getResult())) {
            row.judgeRework();row.setResult(cmd.getResult()); op.setReworkPending(cmd.getNgQty()); op.setStatus("加工中");
        } else {
            if("报废".equals(cmd.getResult())) {
                require(UserContext.isAdmin()||UserContext.hasRole("QC"),"报废检验须由质量检验员签认");
                List<Map<String,Object>> approvals=jdbc.queryForList("select leader_emp_no,ng_qty from scrap_approval where wo_no=? and op_seq=? and revision=?",op.getWoNo(),op.getOpSeq(),op.getRevision());
                require(!approvals.isEmpty()&&((Number)approvals.get(0).get("ng_qty")).intValue()==cmd.getNgQty(),"请班组长先确认当前批次的报废数量");
                require(!Objects.equals(approvals.get(0).get("leader_emp_no"),UserContext.getEmpNo()),"报废确认与质量检验须由不同人员签认");
            }
            if("让步接收".equals(cmd.getResult())) { op.setOkQty(op.getDoneQty()); op.setNgQty(0); }
            op.setStatus(op.getOkQty()==0?"已终止":"已完工"); op.setEndTime(LocalDateTime.now());
        }
        row.setDisposition(cmd.getResult()); inspections.insert(row); op.setInspectionQty(0); occupancy.releaseOperation(op.getWoNo(),op.getOpSeq()); save(op,"检验",quantity,cmd.getResult()); return row;
    }
    @Transactional public void approveScrap(ScrapApprovalCommand cmd) {
        WoOperation op=lock(cmd);require("待检验".equals(op.getStatus()),"仅待检验批次可确认报废");
        require(cmd.getNgQty()!=null&&cmd.getNgQty()>0&&cmd.getNgQty()<=zero(op.getInspectionQty()),"报废数量超出待检批次");text(cmd.getReason(),"报废原因");
        jdbc.update("insert into scrap_approval(wo_no,op_seq,revision,ng_qty,leader_emp_no,leader_name,reason) values(?,?,?,?,?,?,?) on conflict(wo_no,op_seq,revision) do update set ng_qty=excluded.ng_qty,leader_emp_no=excluded.leader_emp_no,leader_name=excluded.leader_name,reason=excluded.reason,approved_at=now()",op.getWoNo(),op.getOpSeq(),op.getRevision(),cmd.getNgQty(),UserContext.getEmpNo(),UserContext.getEmpName(),cmd.getReason());
        OperationLog log=new OperationLog();log.setWoNo(op.getWoNo());log.setOpSeq(op.getOpSeq());log.setAction("班组长确认报废");log.setQty(cmd.getNgQty());log.setOperator(UserContext.getEmpName());log.setOpTime(LocalDateTime.now());log.setRemark(cmd.getReason());logs.insert(log);
    }
    @Transactional public void revoke(String reportNo,String reason) {
        text(reason,"撤销原因"); ReportRecord row=reports.selectOne(new LambdaQueryWrapper<ReportRecord>().eq(ReportRecord::getReportNo,reportNo)); require(row!=null,"报工不存在");
        OperationCommand cmd=new OperationCommand(); cmd.setWoNo(row.getWoNo()); cmd.setOpSeq(row.getOpSeq()); WoOperation op=lock(cmd);
        require(!Boolean.TRUE.equals(op.getTransferred()) && inspections.selectCount(new LambdaQueryWrapper<InspectionRecord>().eq(InspectionRecord::getWoNo,row.getWoNo()).eq(InspectionRecord::getOpSeq,row.getOpSeq()))==0,"已检验或转序的报工不能撤销");
        if(Boolean.TRUE.equals(row.getRevoked())) return;
        row.revoke(); reports.updateById(row); op.setDoneQty(op.getDoneQty()-row.getReportQty()); op.setOkQty(op.getOkQty()-row.getOkQty()); op.setNgQty(op.getNgQty()-row.getNgQty());
        op.setActualHours(zero(op.getActualHours()).subtract(zero(row.getPrepHours())).subtract(zero(row.getRunHours()))); op.setInspectionQty(zero(op.getInspectionQty())-row.getReportQty()); op.setStatus("加工中");
        LaborReportDTO event=new LaborReportDTO(); BeanUtils.copyProperties(row,event); event.setRevoked(true); tasks.enqueue("labor-revoke:"+reportNo,"REPORT_LABOR",event); save(op,"撤销报工",row.getReportQty(),reason);
    }
    public void save(WoOperation op,String action,int qty,String remark) {
        op.setRevision(Optional.ofNullable(op.getRevision()).orElse(0L)+1); operations.updateById(op);
        OperationLog log=new OperationLog(); log.setWoNo(op.getWoNo()); log.setOpSeq(op.getOpSeq()); log.setAction(action); log.setQty(qty); log.setOperator(UserContext.getEmpName()); log.setOpTime(LocalDateTime.now()); log.setRemark(remark); logs.insert(log);
        List<WoOperationView> snapshot=operations.selectList(new LambdaQueryWrapper<WoOperation>().eq(WoOperation::getWoNo,op.getWoNo()).orderByAsc(WoOperation::getOpSeq)).stream().map(row->{WoOperationView v=new WoOperationView(); BeanUtils.copyProperties(row,v);return v;}).toList();
        tasks.enqueue("progress:"+op.getWoNo()+":"+op.getOpSeq()+":"+op.getRevision(),"ORDER_PROGRESS",snapshot);
    }
    @Transactional public void assignment(AssignmentDTO event) {
        OperationCommand cmd=new OperationCommand();cmd.setWoNo(event.getWoNo());cmd.setOpSeq(event.getOpSeq());WoOperation op=lock(cmd);
        jdbc.update("insert into operation_assignment(assignment_id,wo_no,op_seq,emp_no,emp_name,assign_qty,cancelled) values(?,?,?,?,?,?,?) on conflict(assignment_id) do update set cancelled=operation_assignment.cancelled or excluded.cancelled",event.getAssignmentId(),event.getWoNo(),event.getOpSeq(),event.getEmpNo(),event.getEmpName(),event.getAssignQty(),event.getCancelled());
        List<Map<String,Object>> active=jdbc.queryForList("select emp_no,emp_name from operation_assignment where wo_no=? and op_seq=? and not cancelled order by assignment_id",event.getWoNo(),event.getOpSeq());
        op.setAssigneeId(String.join(",",active.stream().map(x->Objects.toString(x.get("emp_no"),"")).toList())); op.setAssigneeName(String.join(",",active.stream().map(x->Objects.toString(x.get("emp_name"),"")).toList())); save(op,"派工同步",0,null);
    }
}
