package com.aeromes.order.control;
import com.aeromes.order.domain.*;
import com.aeromes.order.mapper.*;
import com.aeromes.api.dto.*;
import static com.aeromes.common.util.Rules.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.beans.BeanUtils;
import java.util.*;
import java.math.*;
import java.time.*;

@Service @RequiredArgsConstructor
public class ExecutionProjectionService {
    private final WorkOrderMapper orders;
    private final WoOperationMapper operations;
    private final WorkOrderAppService app;
    private final JdbcTemplate jdbc;
    private final PartMapper parts;
    public List<WorkOrderView> workOrders() {
        return orders.selectList(new LambdaQueryWrapper<WorkOrder>().orderByDesc(WorkOrder::getId)).stream().filter(order->order.fetchByPeriod(LocalDate.of(1900,1,1),LocalDate.of(9999,12,31))).map(order->{
            WorkOrderView view=new WorkOrderView(); BeanUtils.copyProperties(order,view);
            Part part=parts.selectOne(new LambdaQueryWrapper<Part>().eq(Part::getPartNo,order.getPartNo()));if(part!=null)view.setPartName(part.queryPartInfo().getPartName());
            view.setActualProgress(order.compareProgress());return view;
        }).toList();
    }
    @Transactional public void applyProgress(List<WoOperationView> rows) {
        require(rows!=null && !rows.isEmpty(),"工序快照不能为空");
        String woNo=rows.get(0).getWoNo(); WorkOrder order=orders.lockByWoNo(woNo); require(order!=null,"工单不存在");
        for(WoOperationView row:rows) {
            require(Objects.equals(woNo,row.getWoNo()),"快照必须属于同一工单");
            WoOperation op=operations.selectOne(new LambdaQueryWrapper<WoOperation>().eq(WoOperation::getWoNo,woNo).eq(WoOperation::getOpSeq,row.getOpSeq()));
            require(op!=null && row.getRevision()!=null,"无效工序快照");
            if (row.getRevision()<=Optional.ofNullable(op.getRevision()).orElse(0L)) continue;
            op.setStatus(row.getStatus()); op.setDoneQty(row.getDoneQty()); op.setOkQty(row.getOkQty()); op.setNgQty(row.getNgQty());
            op.setActualHours(row.getActualHours()); op.setRevision(row.getRevision()); op.setStartTime(row.getStartTime()); op.setEndTime(row.getEndTime());
            op.setAssigneeId(row.getAssigneeId()); op.setAssigneeName(row.getAssigneeName()); op.setHoldReason(row.getHoldReason()); operations.updateById(op);
        }
        List<WoOperation> all=app.operations(woNo);
        require(!all.isEmpty(),"工单没有工序快照，无法计算进度");
        boolean complete=all.stream().allMatch(op->"已完工".equals(op.getStatus()));
        boolean started=all.stream().anyMatch(op->op.getStartTime()!=null);
        double progress=all.stream().mapToDouble(op->Math.min(1d,zero(op.getDoneQty())/(double)order.getPlanQty())).average().orElse(0)*100;
        order.setActualProgress(BigDecimal.valueOf(progress).setScale(2,RoundingMode.HALF_UP));
        WoOperation last=all.get(all.size()-1);
        int accepted=List.of("已完工","已终止").contains(last.getStatus())?zero(last.getOkQty()):0;
        int delta=accepted-zero(order.getDoneQty());
        if(delta>=0) order.accumulateDoneQty(delta); else order.setDoneQty(accepted);
        order.setCurrentOpSeq(all.stream().filter(op->!"已完工".equals(op.getStatus())).map(WoOperation::getOpSeq).findFirst().orElse(last.getOpSeq()));
        if(!List.of("已关闭","已取消","暂停").contains(order.getStatus())) {
            if(complete) { order.setStatus("已完工"); if(order.getActualEndDate()==null) order.setActualEndDate(all.stream().map(WoOperation::getEndTime).filter(Objects::nonNull).max(Comparator.naturalOrder()).map(LocalDateTime::toLocalDate).orElse(LocalDate.now())); order.setActualProgress(BigDecimal.valueOf(100)); }
            else if(started) order.setStatus("投产中");
        }
        orders.updateById(order);
    }
    @Transactional public void adjustment(OrderAdjustmentDTO command) {
        text(command.getCommandKey(),"命令键"); WorkOrder order=orders.lockByWoNo(command.getWoNo()); require(order!=null,"工单不存在");
        if(jdbc.update("insert into applied_command(command_key) values(?) on conflict do nothing",command.getCommandKey())==0) return;
        if(command.getExpediteFlag()!=null && fresh(order.getWoNo(),"expedite",command.getCommandVersion())) {
            if(command.getExpediteFlag()) { if(!Boolean.TRUE.equals(order.getExpediteFlag())) order.setOriginalPriority(order.getPriority()); order.setPriority("极高"); }
            else order.setPriority(Objects.toString(order.getOriginalPriority(),"中"));
            order.setExpediteFlag(command.getExpediteFlag()); order.setExpediteLevel(command.getExpediteFlag()?command.getExpediteLevel():"");
        }
        if(command.getRiskLevel()!=null && fresh(order.getWoNo(),"risk",command.getCommandVersion())) order.setRiskLevel(command.getRiskLevel());
        if(command.getOccupySlot()!=null && fresh(order.getWoNo(),"occupancy",command.getCommandVersion())) order.bindOccupancy(command.getOccupySlot());
        order.setLaborCost(zero(order.getLaborCost()).add(zero(command.getLaborCostDelta())));
        order.setApprovedHours(zero(order.getApprovedHours()).add(zero(command.getLaborHoursDelta())));
        orders.updateById(order);
    }
    private boolean fresh(String woNo,String topic,Long revision) {
        require(revision!=null,"同步命令缺少版本");
        return jdbc.update("insert into adjustment_revision(wo_no,topic,revision) values(?,?,?) on conflict(wo_no,topic) do update set revision=excluded.revision where adjustment_revision.revision<excluded.revision",woNo,topic,revision)>0;
    }
}
