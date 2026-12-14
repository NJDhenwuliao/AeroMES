package com.aeromes.order.boundary;

import com.aeromes.common.result.PageResult;
import com.aeromes.common.result.Result;
import com.aeromes.order.control.PartMasterAppService;
import com.aeromes.order.domain.BomItem;
import com.aeromes.order.domain.AuditRecord;
import com.aeromes.order.domain.Part;
import com.aeromes.order.dto.PartSaveRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/part")
@RequiredArgsConstructor
public class PartEntryBoundaryController {
    private final PartMasterAppService partMasterAppService;

    @GetMapping("/page")
    public Result<PageResult<Part>> page(@RequestParam(defaultValue = "1") long page,
                                        @RequestParam(defaultValue = "20") long size,
                                        @RequestParam(required = false) String keyword,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(required = false) String categoryCode) {
        return Result.ok(partMasterAppService.queryPartPage(page, size, keyword, status, categoryCode));
    }

    @GetMapping("/{partNo}")
    public Result<Part> get(@PathVariable String partNo) { return Result.ok(partMasterAppService.getPart(partNo)); }

    @PostMapping
    public Result<Part> inputProperties(@Valid @RequestBody PartSaveRequest request) { return Result.ok(partMasterAppService.createPart(request.toEntity())); }

    @PutMapping
    public Result<Void> correctProperties(@Valid @RequestBody PartSaveRequest request) {
        partMasterAppService.updatePart(request.getPartNo(), request.toEntity(), request.isRevise());
        return Result.ok();
    }

    @PostMapping("/{partNo}/submit")
    public Result<Void> submitAudit(@PathVariable String partNo) { partMasterAppService.submitPartAudit(partNo); return Result.ok(); }

    @PostMapping("/{partNo}/publish")
    @com.aeromes.common.config.RequireRole({"SUPERVISOR"})
    public Result<Void> publish(@PathVariable String partNo) { partMasterAppService.publishPart(partNo); return Result.ok(); }

    @PostMapping("/{partNo}/freeze")
    public Result<Void> freeze(@PathVariable String partNo, @RequestBody(required = false) Map<String, String> body) {
        partMasterAppService.freezePart(partNo, body == null ? null : body.get("frozenReason"));
        return Result.ok();
    }

    @GetMapping("/category/tree")
    public Result<List<Map<String, Object>>> categories() { return Result.ok(partMasterAppService.listPartCategoryTree()); }

    @GetMapping("/{partNo}/bom")
    public Result<List<BomItem>> bom(@PathVariable String partNo) { return Result.ok(partMasterAppService.listBom(partNo)); }

    @PutMapping("/{partNo}/bom")
    public Result<Void> saveBom(@PathVariable String partNo, @Valid @RequestBody com.aeromes.order.dto.BomSaveRequest request) {
        partMasterAppService.saveBom(partNo, request);
        return Result.ok();
    }

    @PostMapping("/{partNo}/reject")
    @com.aeromes.common.config.RequireRole({"SUPERVISOR"})
    public Result<Void> reject(@PathVariable String partNo, @RequestBody Map<String, String> body) {
        partMasterAppService.rejectPart(partNo, body.get("reason"));
        return Result.ok();
    }

    @PostMapping("/{partNo}/{action:unfreeze|void}")
    public Result<Void> lifecycle(@PathVariable String partNo, @PathVariable String action) {
        partMasterAppService.changeLifecycle(partNo, action);
        return Result.ok();
    }

    @GetMapping("/{partNo}/audit")
    public Result<List<AuditRecord>> audit(@PathVariable String partNo) { return Result.ok(partMasterAppService.listAuditRecord(partNo)); }

    @GetMapping("/{partNo}/revision")
    public Result<List<Map<String, Object>>> revision(@PathVariable String partNo) { return Result.ok(partMasterAppService.listRevision(partNo)); }

    @GetMapping("/options")
    public Result<List<Part>> options() { return Result.ok(partMasterAppService.queryPartPage(1, 200, null, "已发布", null).getRecords()); }
}
