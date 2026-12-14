package com.aeromes.labor.control;
import com.aeromes.labor.domain.*;
import com.aeromes.labor.mapper.*;
import com.aeromes.labor.dto.*;
import com.aeromes.api.dto.*;
import com.aeromes.api.feign.*;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.sync.SyncTaskService;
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
@Service @RequiredArgsConstructor public class AssignmentAppService {
    private final AssignmentMapper assignments;private final WorkerMapper workers;private final JdbcTemplate jdbc;
    private final ProcessFeign process;private final OrderFeign orders;private final SyncTaskService tasks;
    @Transactional public Assignment assignWorker(AssignmentCommand cmd) {
        Assignment replay=existing(cmd);if(replay!=null)return replay;
        require(cmd.getPlanEnd().isAfter(cmd.getPlanStart()) && cmd.getPlanStart().toLocalDate().equals(cmd.getPlanEnd().toLocalDate()),"每张派工单须在同一天内，跨日请按班次拆单");
        WorkOrderView order=remote(orders.getWorkOrder(cmd.getWoNo()));scope(order.getWorkshop());require(List.of("已下达","投产中").contains(order.getStatus()),"仅已下达/投产中工单可派工");
        WoOperationView op=remote(process.operations(cmd.getWoNo())).stream().filter(x->x.getOpSeq().equals(cmd.getOpSeq())).findFirst().orElseThrow(()->new IllegalArgumentException("工序不存在"));
        require(!List.of("已完工","已终止","待检验").contains(op.getStatus()),"该工序已结束或正在检验");
        jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"assign:"+cmd.getWoNo()+":"+cmd.getOpSeq());
        Worker worker=lockWorker(cmd.getEmpNo());scope(worker.getWorkshop());
        if(worker.getWorkshop()!=null&&!worker.getWorkshop().isBlank())require(worker.getWorkshop().equals(order.getWorkshop()),"人员与工单车间不匹配");
        replay=existing(cmd);if(replay!=null)return replay;
        require(Boolean.TRUE.equals(worker.getOnDuty()),"人员不在岗");require(qualified(worker,op),"人员技能或关键工序证书不符合要求");
        if(Boolean.TRUE.equals(op.getKeyOp()))require(worker.getCertificateValidUntil()!=null&&!worker.getCertificateValidUntil().isBefore(cmd.getPlanEnd().toLocalDate()),"证书将在派工结束前到期");
        BigDecimal hours=BigDecimal.valueOf(Duration.between(cmd.getPlanStart(),cmd.getPlanEnd()).toMinutes()).divide(BigDecimal.valueOf(60),2,RoundingMode.HALF_UP);
        BigDecimal current=jdbc.queryForObject("select coalesce(sum(coalesce(planned_hours,extract(epoch from(plan_end-plan_start))/3600)),0) from assignment where emp_no=? and plan_start::date=? and status<>'已取消' and deleted=0",BigDecimal.class,cmd.getEmpNo(),cmd.getPlanStart().toLocalDate());
        require(current.add(hours).compareTo(BigDecimal.valueOf(12))<=0,"当日派工总工时超过12小时");
        if(current.add(hours).compareTo(BigDecimal.valueOf(8))>0)require(Boolean.TRUE.equals(cmd.getOvertimeApproved())&&(UserContext.isAdmin()||UserContext.hasRole("TEAM_LEADER")),"超过8小时须由班组长确认加班");
        Integer conflict=jdbc.queryForObject("select count(*) from assignment where emp_no=? and status<>'已取消' and deleted=0 and plan_start<? and plan_end>?",Integer.class,cmd.getEmpNo(),cmd.getPlanEnd(),cmd.getPlanStart());require(conflict==0,"工人派工时间冲突");
        Integer allocated=jdbc.queryForObject("select coalesce(sum(assign_qty),0) from assignment where wo_no=? and op_seq=? and status<>'已取消' and deleted=0",Integer.class,cmd.getWoNo(),cmd.getOpSeq());require(allocated+cmd.getAssignQty()<=op.getPlanQty(),"累计派工数量超过工序计划数");
        Assignment row=new Assignment();BeanUtils.copyProperties(cmd,row);row.setStatus("已派工");row.setWorkshop(order.getWorkshop());row.setPlannedHours(hours);assignments.insert(row);notifyAssignment(row,worker,false);return row;
    }
    public boolean qualified(Worker worker,WoOperationView op) {
        String skills=Objects.toString(worker.getSkills(),"");String name=Objects.toString(op.getOpName(),"");
        boolean match=Arrays.stream(skills.split("[,，]")).filter(s->!s.isBlank()).anyMatch(s->name.contains(s)||s.contains(name));
        if(!match) {
            if(name.contains("加工")||name.contains("铣")||name.contains("车")||name.contains("磨"))match=skills.matches(".*(加工|铣|车|磨|切削).* ".trim());
            else if(name.contains("检"))match=skills.matches(".*(检|三坐标|计量).* ".trim());
            else if(name.contains("下料"))match=skills.matches(".*(下料|锯切|切割).* ".trim());
            else if(name.contains("热处理")||name.contains("退火"))match=skills.matches(".*(热处理|退火).* ".trim());
        }
        return match && (!Boolean.TRUE.equals(op.getKeyOp()) || (worker.getCertificate()!=null&&!worker.getCertificate().isBlank()&&worker.getCertificateValidUntil()!=null&&!worker.getCertificateValidUntil().isBefore(LocalDate.now())));
    }
    private Assignment existing(AssignmentCommand cmd) {
        if(cmd.getRequestKey()==null||cmd.getRequestKey().isBlank())return null;
        Assignment old=assignments.selectOne(new QueryWrapper<Assignment>().eq("request_key",cmd.getRequestKey()));
        if(old==null)return null;scope(old.getWorkshop());
        require(Objects.equals(old.getWoNo(),cmd.getWoNo())&&Objects.equals(old.getEmpNo(),cmd.getEmpNo())&&Objects.equals(old.getOpSeq(),cmd.getOpSeq())&&Objects.equals(old.getAssignQty(),cmd.getAssignQty())&&Objects.equals(old.getPlanStart(),cmd.getPlanStart())&&Objects.equals(old.getPlanEnd(),cmd.getPlanEnd())&&Objects.equals(old.getShift(),cmd.getShift()),"同一请求键的派工内容不能变更");return old;
    }
    public Worker lockWorker(String empNo) {jdbc.queryForList("select id from worker where emp_no=? for update",empNo);Worker worker=workers.selectOne(new QueryWrapper<Worker>().eq("emp_no",empNo));require(worker!=null,"人员不存在");return worker;}
    public boolean assigned(String woNo,Integer opSeq,String empNo) {return assignments.selectCount(new QueryWrapper<Assignment>().eq("wo_no",woNo).eq("op_seq",opSeq).eq("emp_no",empNo).ne("status","已取消"))>0;}
    @Transactional public void cancelAssignment(Long id) {
        Assignment row=assignments.selectById(id);require(row!=null,"派工不存在");scope(row.getWorkshop());
        jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"assign:"+row.getWoNo()+":"+row.getOpSeq());Worker worker=lockWorker(row.getEmpNo());
        row=assignments.selectById(id);if("已取消".equals(row.getStatus()))return;
        Integer used=jdbc.queryForObject("select count(*) from labor_record where wo_no=? and op_seq=? and emp_no=? and deleted=0 and status<>'已作废'",Integer.class,row.getWoNo(),row.getOpSeq(),row.getEmpNo());require(used==0,"已产生工时记录，不可取消派工");row.setStatus("已取消");assignments.updateById(row);notifyAssignment(row,worker,true);
    }
    private void notifyAssignment(Assignment row,Worker worker,boolean cancelled) {AssignmentDTO event=new AssignmentDTO();BeanUtils.copyProperties(row,event);event.setAssignmentId(row.getId());event.setEmpName(worker.getEmpName());event.setCancelled(cancelled);tasks.enqueue("assignment:"+row.getId()+":"+cancelled,"ASSIGNMENT",event);}
    public List<Worker> workerLoad(LocalDate date) {List<Worker> all=workers.selectList(null);for(Worker w:all){w.setLoadedHours(jdbc.queryForObject("select coalesce(sum(coalesce(planned_hours,extract(epoch from(plan_end-plan_start))/3600)),0) from assignment where emp_no=? and plan_start::date=? and status<>'已取消' and deleted=0",BigDecimal.class,w.getEmpNo(),date));}String scope=UserContext.scopedWorkshop(null);return all.stream().filter(w->scope==null||scope.equals(w.getWorkshop())).toList();}
}
