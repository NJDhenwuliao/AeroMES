package com.aeromes.board.control;
import com.aeromes.board.boundary.DataSourceAdapterBoundary;
import com.aeromes.board.domain.*;
import com.aeromes.board.mapper.*;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.util.SeqGenerator;
import static com.aeromes.common.util.Rules.*;
import static com.aeromes.board.control.BoardPushAppService.*;
import static com.aeromes.board.boundary.DataSourceAdapterBoundary.rows;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.math.*;
import java.time.*;
@Service @RequiredArgsConstructor public class QualityStatisticsAppService {
    private final DataSourceAdapterBoundary source;private final QualityStatMapper statistics;private final DefectSummaryMapper defects;private final SeqGenerator seq;private final JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    @Transactional public List<QualityStat> calculatePassRate(String period,String workshop) {
        YearMonth month;try{month=YearMonth.parse(period==null||period.isBlank()?YearMonth.now().toString():period);}catch(Exception e){throw new com.aeromes.common.exception.BizException(com.aeromes.common.exception.ErrorCode.PARAM_INVALID,"质量统计周期格式应为YYYY-MM");}
        String effective=UserContext.scopedWorkshop(workshop);Map<String,Object> data=source.extractRealtime(effective,false);PeriodRange range=new PeriodRange(month.atDay(1),month.atEndOfMonth());
        List<Map<String,Object>> inspections=rows(data.get("inspections")).stream().filter(i->range.contains(i.get("inspectTime"))).toList();
        Map<String,String> orderWorkshops=new HashMap<>();for(Map<String,Object> order:rows(data.get("orders")))orderWorkshops.put(order.get("woNo").toString(),Objects.toString(order.get("workshop"),"未分配"));
        Set<String> groups=new TreeSet<>(orderWorkshops.values());if(effective==null||effective.isBlank())groups.add("全厂");else groups.add(effective);
        List<QualityStat> output=new ArrayList<>();for(String group:groups) {
            List<Map<String,Object>> list=inspections.stream().filter(i->"全厂".equals(group)||group.equals(orderWorkshops.get(i.get("woNo")))).toList();
            jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"quality:"+month+":"+group);
            QualityStat stat=statistics.selectOne(new QueryWrapper<QualityStat>().eq("stat_period",month.toString()).eq("workshop",group));
            if(stat!=null&&"已归档".equals(stat.getStatus())){output.add(stat);continue;}
            if(stat==null){stat=new QualityStat();stat.setStatPeriod(month.toString());stat.setWorkshop(group);do{stat.setStatNo(seq.next("QS"));}while(statistics.selectCount(new QueryWrapper<QualityStat>().eq("stat_no",stat.getStatNo()))>0);}
            int input=0,accepted=0,rework=0,scrap=0,firstInput=0,firstOK=0;boolean anomaly=false;
            for(Map<String,Object> row:list) {
                int qty=(int)number(row.get("inspectedQty")),ng=(int)number(row.get("ngQty"));
                // 历史检验未记录投入数，列为异常待判，不能用计划数推造分母。
                if(qty<=0||ng<0||ng>qty){anomaly=true;continue;}
                input+=qty;accepted+=qty-ng;if("返工".equals(row.get("result"))||"返修".equals(row.get("result")))rework+=ng;if("报废".equals(row.get("result")))scrap+=ng;
                if(!Boolean.TRUE.equals(row.get("reinspection"))){firstInput+=qty;firstOK+=qty-ng;}
            }
            stat.summarize(input,accepted,rework,scrap);stat.calculatePassRate();stat.setFirstInputQty(firstInput);stat.setFirstOkQty(firstOK);stat.setFirstPassRate(firstInput==0?null:BigDecimal.valueOf(firstOK*100d/firstInput).setScale(2,RoundingMode.HALF_UP));stat.setStatus(anomaly?"异常待判":"已汇总");
            try{stat.setSourceJson(json.writeValueAsString(list));}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalArgumentException("检验来源快照保存失败",e);}
            if(stat.getId()==null)statistics.insert(stat);else statistics.updateById(stat);summarizeDefects(stat,list);output.add(stat);
        }
        return output;
    }
    public void summarizeDefects(QualityStat stat,List<Map<String,Object>> inspections) {
        jdbc.update("delete from defect_summary where stat_no=?",stat.getStatNo());Map<String,Integer> totals=new TreeMap<>();
        for(Map<String,Object> row:inspections)if(number(row.get("ngQty"))>0)totals.merge(Objects.toString(row.get("defectItem"),"未分类"),(int)number(row.get("ngQty")),Integer::sum);
        int all=totals.values().stream().mapToInt(Integer::intValue).sum();int index=0;for(var entry:totals.entrySet()) {DefectSummary defect=new DefectSummary();defect.setStatNo(stat.getStatNo());defect.setDefectCode("DF-"+(++index));defect.setDefectName(entry.getKey());defect.accumulateDefect(entry.getValue());defect.setRatio(all==0?BigDecimal.ZERO:BigDecimal.valueOf(entry.getValue()*100d/all).setScale(2,RoundingMode.HALF_UP));defects.insert(defect);}
    }
    @Transactional public void auditData(String no,boolean archive,String note) {
        QualityStat initial=statistics.selectOne(new QueryWrapper<QualityStat>().eq("stat_no",no));require(initial!=null,"统计不存在");scope(initial.getWorkshop());
        jdbc.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"quality:"+initial.getStatPeriod()+":"+initial.getWorkshop());
        jdbc.queryForList("select id from quality_stat where stat_no=? for update",no);
        QualityStat stat=statistics.selectOne(new QueryWrapper<QualityStat>().eq("stat_no",no));
        require(!"已归档".equals(stat.getStatus()),"已归档统计不可再次修改");text(note,"审核说明");require(note.length()<=300,"审核说明最多300字");
        stat.setAuditNote(note);stat.setAuditedBy(UserContext.getEmpName());stat.setAuditedAt(LocalDateTime.now());
        if("异常待判".equals(stat.getStatus())){text(note,"异常审核说明");stat.setStatus("已汇总");jdbc.update("insert into notification(business_key,workshop,message) values(?,?,?)",no,stat.getWorkshop(),"统计异常审核："+note);}
        if(archive)stat.report();statistics.updateById(stat);
    }
    public List<Map<String,Object>> originals(String no) {
        QualityStat stat=statistics.selectOne(new QueryWrapper<QualityStat>().eq("stat_no",no));require(stat!=null,"统计不存在");scope(stat.getWorkshop());
        if(stat.getSourceJson()!=null)try{return json.readValue(stat.getSourceJson(),new com.fasterxml.jackson.core.type.TypeReference<List<Map<String,Object>>>(){});}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new IllegalArgumentException("检验来源快照读取失败",e);}
        PeriodRange range=PeriodRange.parse(stat.getStatPeriod());return rows(source.extractRealtime("全厂".equals(stat.getWorkshop())?null:stat.getWorkshop(),false).get("inspections")).stream().filter(row->range.contains(row.get("inspectTime"))).toList();
    }
}
