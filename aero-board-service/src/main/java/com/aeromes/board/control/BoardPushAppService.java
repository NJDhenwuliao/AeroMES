package com.aeromes.board.control;
import com.aeromes.board.boundary.DataSourceAdapterBoundary;
import com.aeromes.board.domain.*;
import com.aeromes.board.mapper.*;
import com.aeromes.common.context.UserContext;
import static com.aeromes.common.util.Rules.*;
import static com.aeromes.board.boundary.DataSourceAdapterBoundary.rows;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import java.math.*;
import java.time.*;

@Service @RequiredArgsConstructor public class BoardPushAppService {
    private final DataSourceAdapterBoundary source;private final BoardViewMapper views;private final BoardItemMapper items;
    private final StringRedisTemplate redis;private final ObjectMapper json;private final JdbcTemplate jdbc;
    public Map<String,Object> getProgressBoard(String viewCode,String workshop,String period) {
        String effective=UserContext.scopedWorkshop(workshop);PeriodRange range=PeriodRange.parse(period);
        String key="board:v2:"+viewCode+":"+Objects.toString(effective,"ALL")+":"+range.from()+":"+range.to();
        String hit=redis.opsForValue().get(key);if(hit!=null)try{return json.readValue(hit,Map.class);}catch(Exception ignored){}
        Map<String,Object> data=summarizeItems(viewCode,effective,range);try{redis.opsForValue().set(key,json.writeValueAsString(data),Duration.ofSeconds(1));}catch(Exception e){throw new IllegalStateException(e);}return data;
    }
    public Map<String,Object> summarizeItems(String viewCode,String workshop,PeriodRange range) {
        BoardView view=views.selectOne(new QueryWrapper<BoardView>().eq("view_code",viewCode));require(view!=null,"看板视图不存在");
        Map<String,Object> all=source.extractRealtime(workshop,false);List<Map<String,Object>> orders=rows(all.get("orders")).stream().filter(o->range.contains(o.get("planEndDate"))).toList();
        Map<String,Object> data=new LinkedHashMap<>();data.put("orders",orders);data.put("collectedAt",all.get("collectedAt"));
        data.put("total",orders.size());data.put("running",orders.stream().filter(o->"投产中".equals(o.get("status"))).count());
        data.put("otd",getOtdStat(all,range));
        Map<String,Long> workshopCounts=new TreeMap<>();for(Map<String,Object> o:orders)workshopCounts.merge(Objects.toString(o.get("workshop"),"未分配"),1L,Long::sum);data.put("workshops",workshopCounts);
        Map<String,Long> months=new TreeMap<>();for(Map<String,Object> o:rows(all.get("orders")))if(o.get("planEndDate")!=null)months.merge(o.get("planEndDate").toString().substring(0,7),1L,Long::sum);data.put("months",months);
        List<Map<String,Object>> trend=new ArrayList<>();for(int d=2;d>=0;d--){LocalDate day=LocalDate.now().minusDays(d);long count=rows(all.get("reports")).stream().filter(r->!Boolean.TRUE.equals(r.get("revoked"))&&r.get("reportTime")!=null&&r.get("reportTime").toString().startsWith(day.toString())).mapToLong(r->number(r.get("reportQty"))).sum();trend.add(Map.of("date",day.toString(),"qty",count));}data.put("trend",trend);
        for(Map<String,Object> o:orders)pushItems(viewCode,"工单",Objects.toString(o.get("woNo")),"progress",decimal(o.get("actualProgress")));
        for(var entry:workshopCounts.entrySet())pushItems(viewCode,"车间",entry.getKey(),"orders",BigDecimal.valueOf(entry.getValue()));
        for(var entry:months.entrySet())pushItems(viewCode,"月份",entry.getKey(),"orders",BigDecimal.valueOf(entry.getValue()));
        return view.render(data);
    }
    public void pushItems(String code,String dimension,String value,String metric,BigDecimal number) {
        BoardItem item=new BoardItem();item.setViewCode(code);item.setDimension(dimension);item.setDimensionValue(value);item.setMetricKey(metric);item.setItemNo(code+"-"+UUID.randomUUID().toString().substring(0,8));item.summarize(number);item.push();
        jdbc.update("insert into board_item(item_no,view_code,dimension,dimension_value,metric_key,metric_value,refresh_time,status) values(?,?,?,?,?,?,?,?) on conflict(view_code,dimension,dimension_value,metric_key) do update set metric_value=excluded.metric_value,refresh_time=excluded.refresh_time,status=excluded.status",item.getItemNo(),code,dimension,value,metric,number,item.getRefreshTime(),item.getStatus());
    }
    public Map<String,Object> getOtdStat(Map<String,Object> all,PeriodRange range) {
        List<Map<String,Object>> due=rows(all.get("orders")).stream().filter(o->range.contains(o.get("planEndDate"))&&!Boolean.TRUE.equals(o.get("expediteFlag"))&&!"已取消".equals(o.get("status"))&&LocalDate.parse(o.get("planEndDate").toString()).isBefore(LocalDate.now().plusDays(1))).toList();
        long ontime=due.stream().filter(o->List.of("已完工","已关闭").contains(o.get("status"))&&o.get("actualEndDate")!=null&&!LocalDate.parse(o.get("actualEndDate").toString()).isAfter(LocalDate.parse(o.get("planEndDate").toString()))).count();
        Map<String,Object> result=new LinkedHashMap<>();result.put("dueCount",due.size());result.put("onTimeCount",ontime);result.put("otdRate",due.isEmpty()?null:BigDecimal.valueOf(ontime*100d/due.size()).setScale(2,RoundingMode.HALF_UP));result.put("target",92);result.put("orders",due);return result;
    }
    public Map<String,Object> otd(String workshop,String period) {return getOtdStat(source.extractRealtime(workshop,false),PeriodRange.parse(period));}
    public Map<String,Object> overview(String workshop,String period) {Map<String,Object> board=getProgressBoard("BV-01",workshop,period);Map<String,Object> result=new LinkedHashMap<>(board);result.putAll((Map<String,Object>)board.get("otd"));return result;}
    @Scheduled(fixedDelay=300000,initialDelay=60000) public void triggerPeriod() {try{jdbc.update("update board_item set status='已过期' where refresh_time<localtimestamp-interval '10 minutes' and status='已发布'");getProgressBoard("BV-01",null,YearMonth.now().toString());}catch(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).warn("看板周期刷新失败：{}",e.getMessage());}}
    public static long number(Object o){return o instanceof Number n?n.longValue():0;}
    public static BigDecimal decimal(Object o){return o==null?BigDecimal.ZERO:new BigDecimal(o.toString());}
}
