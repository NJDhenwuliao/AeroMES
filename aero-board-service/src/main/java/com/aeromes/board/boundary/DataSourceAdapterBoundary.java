package com.aeromes.board.boundary;
import com.aeromes.api.dto.WorkOrderView;
import com.aeromes.api.feign.*;
import com.aeromes.common.result.Result;
import com.aeromes.common.context.UserContext;
import static com.aeromes.common.util.Rules.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequiredArgsConstructor public class DataSourceAdapterBoundary {
    private final OrderFeign orders;private final ProcessFeign process;private final LaborFeign labor;private final MaterialFeign material;private final ObjectMapper json;
    public Map<String,Object> extractRealtime(String workshop,boolean includeAccounting) {
        String effective=UserContext.scopedWorkshop(workshop);
        List<WorkOrderView> orderRows=remote(orders.workOrders()).stream().filter(w->effective==null||effective.isBlank()||effective.equals(w.getWorkshop())).toList();
        Set<String> allowed=new HashSet<>(orderRows.stream().map(WorkOrderView::getWoNo).toList());
        Map<String,Object> result=new LinkedHashMap<>();result.put("orders",orderRows.stream().map(this::convertFormat).toList());
        Map<String,Object> execution=remote(process.source());
        Map<String,Map<String,Object>> operationRows=new LinkedHashMap<>();
        for(var operation:remote(orders.listOperations(null))) {
            if(allowed.contains(operation.getWoNo()))operationRows.put(operation.getWoNo()+":"+operation.getOpSeq(),convertFormat(operation));
        }
        for(Map<String,Object> operation:rows(execution.get("operations")))if(allowed.contains(operation.get("woNo")))operationRows.put(operation.get("woNo")+":"+operation.get("opSeq"),operation);
        result.put("operations",new ArrayList<>(operationRows.values()));
        for(String key:List.of("reports","inspections")) result.put(key,rows(execution.get(key)).stream().filter(r->allowed.contains(r.get("woNo"))).toList());
        result.put("equipment",rows(execution.get("equipment")).stream().filter(r->effective==null||effective.isBlank()||effective.equals(r.get("workshop"))).toList());
        if(includeAccounting){Map<String,Object> account=remote(labor.source());for(String key:List.of("labor","cost"))result.put(key,rows(account.get(key)).stream().filter(r->allowed.contains(r.get("woNo"))).toList());Map<String,Object> stock=remote(material.source());result.put("material",rows(stock.get("transactions")).stream().filter(r->allowed.contains(r.get("woNo"))).toList());}
        result.put("collectedAt",java.time.LocalDateTime.now().toString());return result;
    }
    @SuppressWarnings("unchecked") public Map<String,Object> convertFormat(Object value) {return json.convertValue(value,Map.class);}
    @SuppressWarnings("unchecked") public static List<Map<String,Object>> rows(Object value) {return value==null?List.of():(List<Map<String,Object>>)value;}
    @GetMapping("/data/source") public Result<Map<String,Object>> extract(@RequestParam(required=false) String workshop){return Result.ok(extractRealtime(workshop,true));}
}
