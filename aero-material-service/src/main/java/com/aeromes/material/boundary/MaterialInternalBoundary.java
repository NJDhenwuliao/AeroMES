package com.aeromes.material.boundary;
import com.aeromes.api.dto.*;
import com.aeromes.common.result.Result;
import com.aeromes.material.control.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
public class MaterialInternalBoundary {
    private final MaterialDemandAppService demandAppService;
    private final MaterialIssueAppService issueAppService;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    @GetMapping("/source") public Result<java.util.Map<String,Object>> source() {
        java.util.List<java.util.Map<String,Object>> rows=jdbc.queryForList("select i.wo_no as \"woNo\",t.material_code as \"materialCode\",t.change_qty as qty,t.op_time as \"opTime\",t.change_type as \"txnType\" from stock_transaction t left join material_issue i on t.ref_no=i.issue_no where t.deleted=0");
        return Result.ok(java.util.Map.of("transactions",rows));
    }
    @GetMapping("/feeding/ready") public Result<Boolean> feedingReady(@RequestParam String woNo) {
        Integer count=jdbc.queryForObject("select count(*) from feeding_list where wo_no=? and deleted=0",Integer.class,woNo);
        Integer missing=jdbc.queryForObject("select count(*) from feeding_list where wo_no=? and deleted=0 and coalesce(issued_qty,0)<quota_qty",Integer.class,woNo);
        return Result.ok(count!=null && count>0 && missing!=null && missing==0);
    }
    @PostMapping("/demand/expand")
    public Result<List<DemandExpandDTO>> expand(@RequestBody WoBaseDTO request) { return Result.ok(demandAppService.expandMaterialDemand(request)); }
    @PostMapping("/demand/reserve")
    public Result<Boolean> reserve(@RequestBody WoBaseDTO request) { return Result.ok(demandAppService.reserveDemand(request)); }
    @PostMapping("/stock/check")
    public Result<List<StockCheckDTO>> check(@RequestBody List<StockCheckDTO> rows) { return Result.ok(issueAppService.checkStock(rows)); }
    @GetMapping("/kit/rate")
    public Result<BigDecimal> kitRate(@RequestParam String woNo) { return Result.ok(demandAppService.queryKitRate(woNo)); }
}
