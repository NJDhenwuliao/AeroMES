package com.aeromes.process.boundary;
import com.aeromes.api.dto.WoOperationView;
import com.aeromes.common.result.Result;
import com.aeromes.process.control.OperationQueryAppService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.List;
@RestController
@RequiredArgsConstructor
public class OperationQueryBoundaryController {
    private final OperationQueryAppService queryAppService;
    @GetMapping("/operation/active-options")
    public Result<List<WoOperationView>> activeOptions(@RequestParam(required = false) String woNo) { return Result.ok(queryAppService.listOperations(woNo)); }
}
