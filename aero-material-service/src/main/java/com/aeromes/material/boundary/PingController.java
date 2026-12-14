package com.aeromes.material.boundary;

import com.aeromes.common.context.UserContext;
import com.aeromes.common.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 骨架连通性检查
 * <p>
 * 网关路由通、Nacos 注册通、用户上下文透传通，本接口就能返回结果。
 * 正式业务接口落地后可保留，用于健康检查与联调。
 */
@Tag(name = "00 骨架自检")
@RestController
public class PingController {

    @Operation(summary = "服务连通性检查")
    @GetMapping("/ping")
    public Result<Map<String, Object>> ping() {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("service", "material");
        data.put("port", 8082);
        data.put("time", LocalDateTime.now().toString());
        data.put("user", UserContext.getEmpName());
        data.put("roles", UserContext.get().getRoles());
        return Result.ok(data, "pong from material");
    }
}
