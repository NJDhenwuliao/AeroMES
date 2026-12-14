package com.aeromes.order.boundary;
import com.aeromes.common.result.Result;
import com.aeromes.order.control.AuthAppService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.*;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthBoundaryController {
    private final AuthAppService authAppService;
    @PostMapping("/login")
    public Result<Map<String, Object>> login(@Valid @RequestBody LoginRequest request) { return Result.ok(authAppService.login(request.getEmpNo(), request.getPassword())); }
    @Data
    public static class LoginRequest {
        @NotBlank @Size(max = 40) private String empNo;
        @NotBlank @Size(max = 100) private String password;
    }
}
