package com.aeromes.order.boundary;

import com.aeromes.common.result.PageResult;
import com.aeromes.common.result.Result;
import com.aeromes.order.control.RouteAppService;
import com.aeromes.order.domain.CraftRoute;
import com.aeromes.order.domain.RouteOperation;
import com.aeromes.order.dto.RouteSaveRequest;
import com.aeromes.order.dto.RouteOperationRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/route")
@RequiredArgsConstructor
public class CraftCompileBoundaryController {
    private final RouteAppService routeAppService;
    @PostMapping("/{routeCode}/revise")
    public Result<CraftRoute> revise(@PathVariable String routeCode,@RequestBody java.util.Map<String,String> cmd){return Result.ok(routeAppService.reviseRoute(routeCode,cmd.get("versionNo"),cmd.get("reason")));}
    @GetMapping("/{routeCode}/revision")
    public Result<List<java.util.Map<String,Object>>> revisions(@PathVariable String routeCode){return Result.ok(routeAppService.revisions(routeCode));}

    @GetMapping("/page")
    public Result<PageResult<CraftRoute>> page(@RequestParam(defaultValue = "1") long page,
                                               @RequestParam(defaultValue = "20") long size,
                                               @RequestParam(required = false) String keyword,
                                               @RequestParam(required = false) String status) {
        return Result.ok(routeAppService.page(page, size, keyword, status));
    }

    @GetMapping("/{routeCode}")
    public Result<CraftRoute> get(@PathVariable String routeCode) { return Result.ok(routeAppService.get(routeCode)); }

    @PostMapping
    public Result<CraftRoute> defineOperationChain(@Valid @RequestBody RouteSaveRequest request) { return Result.ok(routeAppService.createRoute(request.toEntity())); }

    @PutMapping
    public Result<CraftRoute> update(@Valid @RequestBody RouteSaveRequest request) { return Result.ok(routeAppService.updateRoute(request.toEntity())); }

    @PostMapping("/{routeCode}/approve")
    @com.aeromes.common.config.RequireRole({"SUPERVISOR"})
    public Result<Void> approve(@PathVariable String routeCode) { routeAppService.publishRoute(routeCode); return Result.ok(); }

    @PostMapping("/{routeCode}/submit")
    public Result<Void> submit(@PathVariable String routeCode) { routeAppService.submitRoute(routeCode); return Result.ok(); }

    @PostMapping("/{routeCode}/disable")
    public Result<Void> disable(@PathVariable String routeCode) { routeAppService.disableRoute(routeCode); return Result.ok(); }

    @PostMapping("/{routeCode}/operation")
    public Result<Void> enterHours(@PathVariable String routeCode, @Valid @RequestBody RouteOperationRequest request) {
        routeAppService.addRouteOperation(routeCode, request.toEntity());
        return Result.ok();
    }

    @GetMapping("/{routeCode}/operation")
    public Result<List<RouteOperation>> operations(@PathVariable String routeCode) {
        return Result.ok(routeAppService.listRouteOperation(routeCode));
    }

    @GetMapping("/equipment/options")
    public Result<List<com.aeromes.order.domain.EquipmentResource>> equipment() { return Result.ok(routeAppService.listEquipmentResource()); }

    @PutMapping("/{routeCode}/operation/{opSeq}")
    public Result<Void> adjustParameters(@PathVariable String routeCode, @PathVariable int opSeq,
            @Valid @RequestBody RouteOperationRequest request) {
        routeAppService.adjustOperation(routeCode, opSeq, request.toEntity());
        return Result.ok();
    }

    @PostMapping("/{routeCode}/reject")
    @com.aeromes.common.config.RequireRole({"SUPERVISOR"})
    public Result<Void> reject(@PathVariable String routeCode) { routeAppService.rejectRoute(routeCode); return Result.ok(); }

    @PostMapping("/{routeCode}/discard")
    public Result<Void> discard(@PathVariable String routeCode) { routeAppService.discardRoute(routeCode); return Result.ok(); }

    @PostMapping("/{routeCode}/reopen")
    public Result<Void> reopen(@PathVariable String routeCode) { routeAppService.reopenRoute(routeCode); return Result.ok(); }
}
