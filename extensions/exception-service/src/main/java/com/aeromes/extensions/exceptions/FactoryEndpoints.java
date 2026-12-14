package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
public class FactoryEndpoints {
    private final FactoryInquiries inquiries;
    private final FactoryRecovery recovery;

    public FactoryEndpoints(FactoryInquiries inquiries, FactoryRecovery recovery) {
        this.inquiries = inquiries;
        this.recovery = recovery;
    }

    @PostMapping("/ext/factory-recovery")
    Object compare(HttpServletRequest request, @Valid @RequestBody FactoryRecovery.Input input) {
        return ok(recovery.compare(actor(request), input));
    }

    @PostMapping("/ext/factory-inquiries")
    Object start(HttpServletRequest request, @Valid @RequestBody FactoryInquiries.Create input) {
        return ok(inquiries.start(actor(request), input));
    }

    @GetMapping("/ext/factory-inquiries")
    Object history(HttpServletRequest request, @RequestParam UUID conversationId) {
        return ok(inquiries.history(actor(request), conversationId));
    }

    @GetMapping("/ext/factory-inquiries/{id}")
    Object detail(HttpServletRequest request, @PathVariable UUID id) {
        return ok(inquiries.get(actor(request), id));
    }

    @GetMapping("/factory-runtime/{id}")
    Object context(@PathVariable UUID id, @RequestHeader("Authorization") String grant) {
        return ok(inquiries.context(id, grant));
    }

    @PostMapping("/factory-runtime/{id}/tool")
    Object tool(@PathVariable UUID id, @RequestHeader("Authorization") String grant, @RequestBody JsonNode input) {
        return ok(inquiries.tool(id, grant, input));
    }

    private Actor actor(HttpServletRequest request) {
        return (Actor) request.getAttribute("actor");
    }

    private Map<String, Object> ok(Object value) {
        return Map.of("code", 0, "data", value);
    }
}
