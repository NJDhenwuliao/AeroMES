package com.aeromes.material.boundary;

import com.aeromes.api.dto.*;
import com.aeromes.common.result.*;
import com.aeromes.common.config.RequireRole;
import com.aeromes.material.control.MaterialDemandAppService;
import com.aeromes.material.control.MaterialIssueAppService;
import com.aeromes.material.domain.*;
import com.aeromes.material.dto.IssueCreateRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/** 对应 UML：U3 领料申请界面。边界只负责接收与返回。 */
@RestController
@RequiredArgsConstructor
@RequireRole({"WAREHOUSE", "OPERATOR", "TEAM_LEADER"})
public class MaterialIssueBoundaryController {
    private final MaterialIssueAppService issueAppService;
    private final MaterialDemandAppService demandAppService;

    @GetMapping("/issue/page")
    public Result<PageResult<MaterialIssue>> page(@RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size, @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status, @RequestParam(required = false) String warehouseCode) {
        return Result.ok(issueAppService.pageIssue(page, size, keyword, status, warehouseCode));
    }
    @GetMapping("/issue/{issueNo}")
    public Result<MaterialIssue> get(@PathVariable String issueNo) { return Result.ok(issueAppService.getIssue(issueNo)); }
    @GetMapping("/issue/{issueNo}/line")
    public Result<List<MaterialIssueLine>> lines(@PathVariable String issueNo) { return Result.ok(issueAppService.listIssueLine(issueNo)); }
    /** 对应 UML：U3 领料申请界面.填写明细()。 */
    @PostMapping("/issue")
    public Result<MaterialIssue> fillLines(@Valid @RequestBody IssueCreateRequest request) { return Result.ok(issueAppService.applyIssue(request)); }
    @PostMapping("/issue/{issueNo}/submit")
    public Result<Void> submit(@PathVariable String issueNo) { issueAppService.submitIssue(issueNo); return Result.ok(); }
    @PostMapping("/issue/{issueNo}/approve")
    @RequireRole({"WAREHOUSE"})
    public Result<Void> approve(@PathVariable String issueNo) { issueAppService.approveIssue(issueNo); return Result.ok(); }
    @PostMapping("/issue/{issueNo}/reject")
    @RequireRole({"WAREHOUSE"})
    public Result<Void> reject(@PathVariable String issueNo, @RequestBody Map<String, String> body) { issueAppService.rejectIssue(issueNo, body.get("rejectReason")); return Result.ok(); }
    @PostMapping("/issue/{issueNo}/deliver")
    @RequireRole({"WAREHOUSE"})
    public Result<Boolean> deliver(@PathVariable String issueNo, @RequestBody(required = false) IssueStockDTO request) { return Result.ok(issueAppService.confirmIssue(issueNo, request)); }
    @PostMapping("/issue/{issueNo}/close")
    @RequireRole({"WAREHOUSE"})
    public Result<Void> close(@PathVariable String issueNo) { issueAppService.closeIssue(issueNo); return Result.ok(); }
    @PutMapping("/issue/{issueNo}/quantity")
    public Result<Void> changeQuantity(@PathVariable String issueNo, @Valid @RequestBody com.aeromes.material.dto.IssueQuantityRequest request) {
        issueAppService.changeQuantity(issueNo, request);
        return Result.ok();
    }
    @GetMapping("/inventory/page")
    public Result<PageResult<InventoryItem>> inventory(@RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size, @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String warehouseCode) { return Result.ok(issueAppService.inventoryPage(page, size, keyword, warehouseCode)); }
    @GetMapping("/inventory/below-safety")
    public Result<List<InventoryItem>> belowSafety() { return Result.ok(issueAppService.belowSafety()); }
    @GetMapping("/inventory/{code}/transaction")
    public Result<List<StockTransaction>> transactions(@PathVariable String code) { return Result.ok(issueAppService.transactions(code)); }
    @GetMapping("/inventory/{code}/{warehouse}")
    public Result<InventoryItem> inventoryItem(@PathVariable String code, @PathVariable String warehouse) { return Result.ok(issueAppService.getInventory(code, warehouse)); }
    /** 对应 UML：U3 领料申请界面.选择工单()。 */
    @GetMapping("/demand/{woNo}")
    public Result<List<MaterialDemand>> selectWorkOrder(@PathVariable String woNo) { return Result.ok(demandAppService.listDemand(woNo)); }
    @GetMapping("/feeding/{woNo}")
    public Result<List<FeedingList>> feeding(@PathVariable String woNo) { return Result.ok(demandAppService.listFeedingList(woNo)); }
    @GetMapping("/shortage/{woNo}")
    public Result<List<Map<String, Object>>> shortages(@PathVariable String woNo) { return Result.ok(demandAppService.listShortage(woNo)); }
    @GetMapping("/options")
    public Result<List<String>> options() { return Result.ok(issueAppService.materialOptions()); }
    @GetMapping("/warehouse/options")
    public Result<List<String>> warehouses() { return Result.ok(issueAppService.warehouseOptions()); }
    @GetMapping("/replenish/page")
    public Result<PageResult<ReplenishAlert>> alerts(@RequestParam(defaultValue = "1") long page, @RequestParam(defaultValue = "20") long size) { return Result.ok(issueAppService.alerts(page, size)); }
}
