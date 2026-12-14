package com.aeromes.process.control;
import com.aeromes.process.domain.*;
import com.aeromes.process.mapper.*;
import com.aeromes.api.dto.*;
import com.aeromes.api.feign.OrderFeign;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.sync.SyncTaskService;
import com.aeromes.common.util.SeqGenerator;
import static com.aeromes.common.util.Rules.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.math.*;
import java.time.*;

@Service @RequiredArgsConstructor public class ResourceOccupancyAppService {
    private final ResourceOccupancyMapper occupancy;
    private final OccupancyPlanMapper plans;
    private final EquipmentLedgerMapper equipment;
    private final ToolingLedgerMapper tooling;
    private final ProductionScheduleMapper schedules;
    private final OrderFeign orders;
    private final SeqGenerator seq;
    private final JdbcTemplate jdbc;
    private final SyncTaskService tasks;
    public List<ResourceOccupancy> checkTimeConflict(String type,String code,LocalDateTime start,LocalDateTime end) {
        require(start!=null && end!=null && end.isAfter(start),"占用时间无效");
        LambdaQueryWrapper<ResourceOccupancy> query=new LambdaQueryWrapper<ResourceOccupancy>().eq(ResourceOccupancy::getResourceCode,code)
            .in(ResourceOccupancy::getStatus,List.of("待确认","已登记","使用中")).lt(ResourceOccupancy::getStartTime,end).gt(ResourceOccupancy::getEndTime,start);
        if(type!=null&&!type.isBlank()) {if("设备".equals(type))query.eq(ResourceOccupancy::getResourceType,type);else query.in(ResourceOccupancy::getResourceType,List.of("工装","量具"));}
        List<ResourceOccupancy> candidates=occupancy.selectList(query);
        OccupancyPlan plan=new OccupancyPlan();return candidates.stream().filter(row->plan.checkConflict(start,end,row.getStartTime(),row.getEndTime())).toList();
    }
    @Transactional public ResourceOccupancy registerOccupancy(ResourceOccupancy command) {
        text(command.getResourceCode(),"资源编码"); text(command.getWoNo(),"工单号");
        require(List.of("设备","工装","量具").contains(Objects.toString(command.getResourceType(),"")),"资源类型无效");
        WorkOrderView order=remote(orders.getWorkOrder(command.getWoNo())); require(order!=null,"工单不存在"); scope(order.getWorkshop());
        require(List.of("已下达","投产中").contains(order.getStatus()),"仅已下达或投产中工单可占用资源");
        WoOperationView op=remote(orders.listOperations(command.getWoNo())).stream().filter(x->Objects.equals(x.getOpSeq(),command.getOpSeq())).findFirst().orElseThrow(()->new IllegalArgumentException("工序不存在"));
        lockEquipmentCapacity(command.getResourceType(),command.getResourceCode());
        require(checkTimeConflict(command.getResourceType(),command.getResourceCode(),command.getStartTime(),command.getEndTime()).isEmpty(),"资源时间段冲突");
        if("设备".equals(command.getResourceType())) {
            EquipmentLedger eq=equipment.selectOne(new LambdaQueryWrapper<EquipmentLedger>().eq(EquipmentLedger::getEquipmentCode,command.getResourceCode()));
            require(eq!=null && !"停用".equals(eq.getAvailStatus()) && !"校准停用".equals(eq.getRunState()),"设备不可用");
            require(Objects.equals(eq.getWorkshop(),order.getWorkshop()),"设备与工单车间不匹配");
            if(op.getEquipmentType()!=null && !op.getEquipmentType().isBlank()) require(Objects.equals(op.getEquipmentType(),eq.getEquipmentType()),"设备类型与工序要求不匹配");
            eq.queryOccupancy();
        } else {
            ToolingLedger tool=tooling.selectOne(new LambdaQueryWrapper<ToolingLedger>().eq(ToolingLedger::getToolingCode,command.getResourceCode()));
            require(tool!=null && !List.of("检定中","停用").contains(Objects.toString(tool.getStatus(),"")),"工装不可用");
            if(Boolean.TRUE.equals(op.getKeyOp()) || "量具".equals(command.getResourceType())) require(tool.getCalValidUntil()!=null && !tool.getCalValidUntil().isBefore(command.getEndTime().toLocalDate()),"关键工装/量具检定已过期或将在占用期间到期");
        }
        command.setId(null); command.setDeleted(0);
        do { command.setOccupancyNo(seq.next("OCC")); } while(occupancy.selectCount(new LambdaQueryWrapper<ResourceOccupancy>().eq(ResourceOccupancy::getOccupancyNo,command.getOccupancyNo()))>0);
        command.setOperator(UserContext.getEmpName()); command.setConflict(false); command.submit(); command.confirm(); occupancy.insert(command);
        OccupancyPlan plan=new OccupancyPlan();plan.setOccupancyNo(command.getOccupancyNo());plan.setWoNo(command.getWoNo());plan.setEquipmentCode(command.getResourceCode());
        plan.changeSlot(command.getStartTime().toLocalTime()+"-"+command.getEndTime().toLocalTime());plan.setOccupyCapacity(BigDecimal.valueOf(Duration.between(command.getStartTime(),command.getEndTime()).toMinutes()/60d));plan.setPurpose(command.getOccupyType());plans.insert(plan);
        OrderAdjustmentDTO event=new OrderAdjustmentDTO();event.setCommandVersion(tasks.nextVersion());event.setCommandKey("occupy:"+command.getOccupancyNo());event.setWoNo(command.getWoNo());event.setOccupySlot(command.getStartTime()+" ~ "+command.getEndTime());tasks.enqueue(event.getCommandKey(),"ORDER_ADJUST",event);
        if(!command.getStartTime().isAfter(LocalDateTime.now()) && command.getEndTime().isAfter(LocalDateTime.now())) activate(command.getWoNo(),command.getOpSeq());
        return command;
    }
    public void lockEquipmentCapacity(String type,String code) { jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"resource:"+("设备".equals(type)?"设备":"工装量具")+":"+code); }
    @Transactional public void activateOccupancy(String no) {
        ResourceOccupancy row=occupancy.selectOne(new LambdaQueryWrapper<ResourceOccupancy>().eq(ResourceOccupancy::getOccupancyNo,no));require(row!=null,"占用单不存在");
        WorkOrderView order=remote(orders.getWorkOrder(row.getWoNo()));scope(order.getWorkshop());require(List.of("已下达","投产中").contains(order.getStatus()),"工单已暂停或结束");
        require("已登记".equals(row.getStatus()),"仅已登记占用可开始使用");
        LocalDateTime now=LocalDateTime.now();require(!row.getStartTime().isAfter(now)&&row.getEndTime().isAfter(now),"当前时间不在预约时段内");
        activate(row.getWoNo(),row.getOpSeq());
    }
    @Transactional public void releaseOccupancy(String no) {
        ResourceOccupancy row=occupancy.selectOne(new LambdaQueryWrapper<ResourceOccupancy>().eq(ResourceOccupancy::getOccupancyNo,no)); require(row!=null,"占用单不存在");
        scope(remote(orders.getWorkOrder(row.getWoNo())).getWorkshop()); lockEquipmentCapacity(row.getResourceType(),row.getResourceCode());
        row=occupancy.selectById(row.getId()); if("已释放".equals(row.getStatus())) return; row.setReleasedAt(LocalDateTime.now());row.release();occupancy.updateById(row); releaseLedger(row);
    }
    private void releaseLedger(ResourceOccupancy row) {
        if("设备".equals(row.getResourceType())) {
            Integer live=jdbc.queryForObject("select count(*) from resource_occupancy where resource_type='设备' and resource_code=? and status='使用中' and deleted=0",Integer.class,row.getResourceCode());
            if(live==0&&row.getActualStartTime()!=null) jdbc.update("update equipment_ledger set avail_status='可用',run_state='空闲',current_wo=null,current_operator=null where equipment_code=?",row.getResourceCode());
            // 当日已实际使用秒数 / 当日已过去秒数；历史种子缺少实际起止时刻，不加入分子。
            jdbc.update("update equipment_ledger set util_rate=least(100,round((select coalesce(sum(greatest(0,extract(epoch from (least(coalesce(released_at,localtimestamp),localtimestamp)-greatest(actual_start_time,current_date::timestamp))))),0) from resource_occupancy where resource_type='设备' and resource_code=? and actual_start_time is not null and deleted=0 and coalesce(released_at,localtimestamp)>current_date::timestamp)*100/greatest(1,extract(epoch from(localtimestamp-current_date::timestamp))),2)) where equipment_code=?",row.getResourceCode(),row.getResourceCode());
        } else {
            Integer live=jdbc.queryForObject("select count(*) from resource_occupancy where resource_type<>'设备' and resource_code=? and status='使用中' and deleted=0",Integer.class,row.getResourceCode());
            if(row.getActualStartTime()!=null)jdbc.update("update tooling_ledger set use_count=coalesce(use_count,0)+1 where tooling_code=?",row.getResourceCode());
            if(live==0&&row.getActualStartTime()!=null)jdbc.update("update tooling_ledger set status='待领用',wo_no=null,holder=null where tooling_code=?",row.getResourceCode());
        }
    }
    public void releaseOperation(String woNo,int opSeq) {
        for(ResourceOccupancy row:occupancy.selectList(new LambdaQueryWrapper<ResourceOccupancy>().eq(ResourceOccupancy::getWoNo,woNo).eq(ResourceOccupancy::getOpSeq,opSeq).in(ResourceOccupancy::getStatus,List.of("已登记","使用中")))) {
            lockEquipmentCapacity(row.getResourceType(),row.getResourceCode());row=occupancy.selectById(row.getId());
            if(!List.of("已登记","使用中").contains(row.getStatus()))continue;
            row.setReleasedAt(LocalDateTime.now());row.release();occupancy.updateById(row);releaseLedger(row);
        }
    }
    public void activate(String woNo,int opSeq) {
        LocalDateTime now=LocalDateTime.now();
        for(ResourceOccupancy row:occupancy.selectList(new LambdaQueryWrapper<ResourceOccupancy>().eq(ResourceOccupancy::getWoNo,woNo).eq(ResourceOccupancy::getOpSeq,opSeq).eq(ResourceOccupancy::getStatus,"已登记").le(ResourceOccupancy::getStartTime,now).gt(ResourceOccupancy::getEndTime,now))) {
            lockEquipmentCapacity(row.getResourceType(),row.getResourceCode());row=occupancy.selectById(row.getId());if(!"已登记".equals(row.getStatus()))continue;
            Integer live=jdbc.queryForObject("select count(*) from resource_occupancy where resource_code=? and status='使用中' and deleted=0 and (resource_type='设备')=?",Integer.class,row.getResourceCode(),"设备".equals(row.getResourceType()));
            require(live==0,"资源仍在使用，请先释放前一占用单");row.setActualStartTime(now);row.setStatus("使用中");occupancy.updateById(row);
            if("设备".equals(row.getResourceType())) {
                jdbc.update("update wo_operation set equipment_code=? where wo_no=? and op_seq=?",row.getResourceCode(),woNo,opSeq);
                EquipmentLedger eq=equipment.selectOne(new LambdaQueryWrapper<EquipmentLedger>().eq(EquipmentLedger::getEquipmentCode,row.getResourceCode()));eq.lockCapacity(woNo);equipment.updateById(eq);
            } else {
                jdbc.update("update wo_operation set tooling_code=? where wo_no=? and op_seq=?",row.getResourceCode(),woNo,opSeq);
                jdbc.update("update tooling_ledger set status='已领用',holder=?,wo_no=? where tooling_code=?",row.getOperator(),woNo,row.getResourceCode());
            }
        }
        for(ResourceOccupancy live:occupancy.selectList(new LambdaQueryWrapper<ResourceOccupancy>().eq(ResourceOccupancy::getWoNo,woNo).eq(ResourceOccupancy::getOpSeq,opSeq).eq(ResourceOccupancy::getStatus,"使用中"))) {
            if("设备".equals(live.getResourceType()))jdbc.update("update wo_operation set equipment_code=? where wo_no=? and op_seq=?",live.getResourceCode(),woNo,opSeq);
            else jdbc.update("update wo_operation set tooling_code=? where wo_no=? and op_seq=?",live.getResourceCode(),woNo,opSeq);
        }
    }
    @Transactional public void adjustSchedule(OrderAdjustmentDTO event) {
        require(event.getWoNo()!=null,"排产工单不能为空");
        if(event.getCommandKey()!=null && jdbc.update("insert into applied_command(command_key) values(?) on conflict do nothing",event.getCommandKey())==0)return;
        if(event.getCommandVersion()!=null && jdbc.update("insert into schedule_revision(wo_no,revision) values(?,?) on conflict(wo_no) do update set revision=excluded.revision where schedule_revision.revision<excluded.revision",event.getWoNo(),event.getCommandVersion())==0)return;
        ProductionSchedule plan=new ProductionSchedule();plan.setWoNo(event.getWoNo());plan.setPlanVersion("V"+System.currentTimeMillis());plan.adjustSchedule(Boolean.TRUE.equals(event.getExpediteFlag())?"赶工优先："+event.getExpediteLevel():"恢复常规优先级");schedules.insert(plan);
    }
}
