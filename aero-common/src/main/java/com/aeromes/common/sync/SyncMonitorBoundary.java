package com.aeromes.common.sync;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.result.Result;
import com.aeromes.common.exception.*;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequiredArgsConstructor public class SyncMonitorBoundary {
    private final SyncTaskService tasks;
    @GetMapping("/sync/pending") public Result<List<Map<String,Object>>> pending() {
        if(!UserContext.isAdmin()&&!UserContext.hasRole("SUPERVISOR"))throw new BizException(ErrorCode.FORBIDDEN);
        return Result.ok(tasks.pending());
    }
}
