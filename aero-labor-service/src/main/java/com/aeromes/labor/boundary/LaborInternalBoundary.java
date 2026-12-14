package com.aeromes.labor.boundary;
import com.aeromes.labor.control.*;
import com.aeromes.labor.mapper.*;
import com.aeromes.api.dto.*;
import com.aeromes.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequestMapping("/internal") @RequiredArgsConstructor public class LaborInternalBoundary {
    private final LaborSettlementAppService app;private final AssignmentAppService assignment;private final LaborRecordMapper records;private final CostCollectionMapper costs;
    @PostMapping("/report-labor") public Result<Boolean> reportLabor(@RequestBody LaborReportDTO event){app.reportLabor(event);return Result.ok(true);}
    @GetMapping("/assigned") public Result<Boolean> assigned(@RequestParam String woNo,@RequestParam Integer opSeq,@RequestParam String empNo){return Result.ok(assignment.assigned(woNo,opSeq,empNo));}
    @GetMapping("/source") public Result<Map<String,Object>> source(){return Result.ok(Map.of("labor",records.selectList(null),"cost",costs.selectList(null)));}
}
