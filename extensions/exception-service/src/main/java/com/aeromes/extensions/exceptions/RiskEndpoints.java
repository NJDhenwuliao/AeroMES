package com.aeromes.extensions.exceptions;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

@RestController
public class RiskEndpoints {
    private final RiskFollowups risks;
    public RiskEndpoints(RiskFollowups risks) { this.risks=risks; }

    @GetMapping("/ext/supply-risks")
    Object list(HttpServletRequest r, @RequestParam(defaultValue="OPEN") String state,
                @RequestParam(required=false) String cursor, @RequestParam(defaultValue="20") int limit) {
        return Map.of("code",0,"data",risks.list((Actor)r.getAttribute("actor"),state,cursor,limit));
    }

    record Start(@NotNull UUID requestId,@NotNull @Pattern(regexp="DIAGNOSE|COMPARE") String intent) {}

    @PostMapping("/ext/supply-risks/{id}/agent-runs")
    Object start(HttpServletRequest r, @PathVariable UUID id, @Valid @RequestBody Start input) {
        return Map.of("code",0,"data",risks.start((Actor)r.getAttribute("actor"),id,input.requestId(),input.intent()));
    }
}
