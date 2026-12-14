package com.aeromes.board.control;
import com.aeromes.board.boundary.DataSourceAdapterBoundary;
import com.aeromes.board.domain.*;
import com.aeromes.board.mapper.*;
import com.aeromes.api.dto.*;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.sync.SyncTaskService;
import com.aeromes.common.util.SeqGenerator;
import static com.aeromes.common.util.Rules.*;
import static com.aeromes.board.control.BoardPushAppService.*;
import static com.aeromes.board.boundary.DataSourceAdapterBoundary.rows;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.math.*;
import java.time.*;
@Service @RequiredArgsConstructor public class DelayAlertAppService {
    private final DataSourceAdapterBoundary source;private final DelayAlertMapper alerts;private final ExpediteMeasureMapper measures;
    private final JdbcTemplate jdbc;private final SeqGenerator seq;private final SyncTaskService tasks;
    private final org.springframework.transaction.PlatformTransactionManager transactionManager;
    public LocalDate compareProgress(Map<String,Object> order,List<Map<String,Object>> ops) {
        double hours=0;for(Map<String,Object> op:ops){if(List.of("已完工","已终止").contains(op.get("status")))continue;
            double remaining=Math.max(0,number(op.get("planQty"))-number(op.get("doneQty")));double std=decimal(op.get("stdHours")==null?op.get("planHours"):op.get("stdHours")).doubleValue();
            String unit=Objects.toString(op.get("hourUnit"),"h/件");hours+=std*("h/件".equals(unit)?remaining:remaining>0?1:0);
            hours+=2; // 每道未完成工序计入标准排队工时，口径随预警显示。
        }
        LocalDate begin=LocalDate.now();if(order.get("planStartDate")!=null&&LocalDate.parse(order.get("planStartDate").toString()).isAfter(begin))begin=LocalDate.parse(order.get("planStartDate").toString());
        return begin.plusDays((long)Math.ceil(hours/8d));
    }
    @Transactional public Map<String,Object> generateAlert(String workshop) {
        Map<String,Object> data=source.extractRealtime(workshop,false);int created=0;
        List<Map<String,String>> skipped=new ArrayList<>();
        for(Map<String,Object> order:rows(data.get("orders"))) {
            String no=Objects.toString(order.get("woNo"));
            jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"alert:"+no);
            List<DelayAlert> active=alerts.selectList(new QueryWrapper<DelayAlert>().eq("wo_no",no).ne("status","已解除").orderByDesc("id"));
            if(List.of("已完工","已关闭","已取消").contains(order.get("status"))) {for(DelayAlert old:active){old.clear();alerts.updateById(old);}continue;}
            if(order.get("planEndDate")==null)continue;
            List<Map<String,Object>> ops=rows(data.get("operations")).stream().filter(op->no.equals(op.get("woNo"))).toList();
            if(ops.isEmpty()) {
                skipped.add(Map.of("woNo",no,"reason","缺少工序快照，无法预测交期"));
                continue;
            }
            DelayAlert row=active.isEmpty()?new DelayAlert():active.get(0);String previous=row.getAlertLevel();
            row.setWoNo(no);row.setWorkshop(Objects.toString(order.get("workshop"),null));row.setPartName(Objects.toString(order.get("partName"),Objects.toString(order.get("partNo"),"")));
            row.setPlanEnd(LocalDate.parse(order.get("planEndDate").toString()));row.setForecastEnd(compareProgress(order,ops));row.setProgressPct(decimal(order.get("actualProgress")));row.setRemainOps((int)ops.stream().filter(op->!"已完工".equals(op.get("status"))).count());
            row.setOwner(Objects.toString(order.get("workshop"),"生产主管"));row.setForecastBasis("按剩余标准工时/每日8有效工时 + 每道2小时排队估算");if(row.getCauseCategory()==null)row.setCauseCategory("进度与产能");row.generate();
            if(row.getId()==null && row.getDelayDays()<=0)continue;
            if(row.getId()==null){do{row.setAlertNo(seq.next("ALT"));}while(alerts.selectCount(new QueryWrapper<DelayAlert>().eq("alert_no",row.getAlertNo()))>0);alerts.insert(row);created++;}
            if("已生成".equals(row.getStatus())){
                boolean approved=measures.selectCount(new QueryWrapper<ExpediteMeasure>().eq("wo_no",no).eq("approve_status","已批准"))>0;
                if(approved)row.setStatus("已处理");else row.push();
                if(!Objects.equals(previous,row.getAlertLevel()))jdbc.update("insert into notification(business_key,workshop,message) values(?,?,?)",row.getAlertNo(),row.getWorkshop(),row.getWoNo()+"："+row.getAlertLevel()+"色预警，预计延期"+row.getDelayDays()+"天");
            }
            alerts.updateById(row);
            OrderAdjustmentDTO change=new OrderAdjustmentDTO();change.setCommandVersion(tasks.nextVersion());change.setWoNo(no);change.setCommandKey("risk:"+row.getAlertNo()+":"+row.getScanTime());change.setRiskLevel(row.getAlertLevel());tasks.enqueue(change.getCommandKey(),"RISK",change);
        }
        return Map.of("newAlertCount",created,"scannedAt",LocalDateTime.now(),"skippedOrders",skipped);
    }
    @Transactional public ExpediteMeasure register(ExpediteMeasure cmd) {
        DelayAlert alert=alerts.selectOne(new QueryWrapper<DelayAlert>().eq("alert_no",cmd.getAlertNo()));require(alert!=null,"预警不存在");scope(alert.getWorkshop());require(!"已解除".equals(alert.getStatus()),"预警已解除");
        require(List.of("Ⅰ级","Ⅱ级","Ⅲ级").contains(Objects.toString(cmd.getExpediteLevel(),"")),"赶工等级无效");require(zero(cmd.getRecoverDays())>=0&&zero(cmd.getExtraCost()).signum()>=0,"追回天数和额外成本不得为负");
        ExpediteMeasure row=new ExpediteMeasure();row.setAlertNo(alert.getAlertNo());row.setWoNo(alert.getWoNo());row.setWorkshop(alert.getWorkshop());row.setExpediteLevel(cmd.getExpediteLevel());row.setMeasureDesc(cmd.getMeasureDesc());row.setExtraShift(cmd.getExtraShift());row.setRecoverDays(cmd.getRecoverDays());row.setExtraCost(cmd.getExtraCost());row.setResourcePlan(cmd.getResourcePlan());row.setOwner(cmd.getOwner());row.setExpectEnd(cmd.getExpectEnd());
        do{row.setMeasureNo(seq.next("EXP"));}while(measures.selectCount(new QueryWrapper<ExpediteMeasure>().eq("measure_no",row.getMeasureNo()))>0);row.register();measures.insert(row);return row;
    }
    @Transactional public void approvePlan(String no,boolean pass,String reason) {
        jdbc.queryForList("select id from expedite_measure where measure_no=? for update",no);ExpediteMeasure row=measures.selectOne(new QueryWrapper<ExpediteMeasure>().eq("measure_no",no));require(row!=null,"措施不存在");scope(row.getWorkshop());
        jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"expedite:"+row.getWoNo());
        if(pass&&"已批准".equals(row.getApproveStatus()))return;row.approve(pass,reason);measures.updateById(row);
        if(pass){markExpedite(row,true);DelayAlert alert=alerts.selectOne(new QueryWrapper<DelayAlert>().eq("alert_no",row.getAlertNo()));if(alert!=null){alert.setStatus("已处理");alerts.updateById(alert);}}
    }
    public void markExpedite(ExpediteMeasure row,boolean enabled) {OrderAdjustmentDTO event=new OrderAdjustmentDTO();event.setCommandVersion(tasks.nextVersion());event.setWoNo(row.getWoNo());event.setCommandKey("expedite:"+row.getMeasureNo()+":"+event.getCommandVersion());event.setExpediteFlag(enabled);event.setExpediteLevel(row.getExpediteLevel());tasks.enqueue(event.getCommandKey(),"EXPEDITE",event);}
    @Transactional public void cancel(String no,String reason) {
        text(reason,"取消原因");jdbc.queryForList("select id from expedite_measure where measure_no=? for update",no);
        ExpediteMeasure row=measures.selectOne(new QueryWrapper<ExpediteMeasure>().eq("measure_no",no));require(row!=null,"措施不存在");scope(row.getWorkshop());
        jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"expedite:"+row.getWoNo());
        if("已取消".equals(row.getApproveStatus()))return;require("已批准".equals(row.getApproveStatus()),"仅已批准措施可取消");
        row.setApproveStatus("已取消");row.setRejectReason(reason);measures.updateById(row);
        List<ExpediteMeasure> active=measures.selectList(new QueryWrapper<ExpediteMeasure>().eq("wo_no",row.getWoNo()).eq("approve_status","已批准").orderByDesc("id"));
        markExpedite(active.isEmpty()?row:active.get(0),!active.isEmpty());
        if(active.isEmpty())jdbc.update("update delay_alert set status='已推送' where wo_no=? and status='已处理'",row.getWoNo());
    }
    @Transactional public void clear(String no,String reason){text(reason,"处理说明");DelayAlert row=alerts.selectOne(new QueryWrapper<DelayAlert>().eq("alert_no",no));require(row!=null,"预警不存在");scope(row.getWorkshop());row.setDelayReason(reason);row.clear();alerts.updateById(row);}
    @Scheduled(fixedDelay=300000,initialDelay=90000) public void scan(){try{new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status->generateAlert(null));}catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("预警扫描失败：{}",e.getMessage());}}
}
