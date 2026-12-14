package com.aeromes.extensions.exceptions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class Endpoints {
    final Store s;final TerminalCommandService commands;final DispatchCoordinator coordinator;final ExceptionCaseService cases;final Migration migration;
    public Endpoints(Store s,TerminalCommandService commands,DispatchCoordinator coordinator,ExceptionCaseService cases,Migration migration){this.s=s;this.commands=commands;this.coordinator=coordinator;this.cases=cases;this.migration=migration;}
    Actor actor(HttpServletRequest r){return (Actor)r.getAttribute("actor");}
    Map<String,Object> ok(Object value){return Map.of("code",0,"data",value);}
    @GetMapping("/health") public Object health(){ApiFailure.require(migration.ready,503,"STARTING","扩展数据库迁移尚未完成");s.db.queryForObject("select 1",Integer.class);return Map.of("status","UP","version","0.4.8","automaticProductionReplay",false);}
    @PutMapping("/ext/terminal/commands/{id}") public Object register(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid CommandRequest input){return ok(commands.register(actor(r),id,input));}
    @GetMapping("/ext/terminal/commands") public Object commands(HttpServletRequest r,@RequestParam(required=false)String cursor,@RequestParam(required=false)String state,@RequestParam(defaultValue="30")int limit){return ok(s.list(actor(r),false,cursor,state,limit));}
    @GetMapping("/ext/terminal/commands/{id}") public Object detail(HttpServletRequest r,@PathVariable UUID id){return ok(s.detail(actor(r),id));}
    @PostMapping("/ext/terminal/commands/{id}/dispatch") public Object dispatch(HttpServletRequest r,@PathVariable UUID id){return ok(coordinator.execute(actor(r),id,true));}
    @PostMapping("/ext/terminal/commands/{id}/reconcile") public Object reconcile(HttpServletRequest r,@PathVariable UUID id){return ok(coordinator.execute(actor(r),id,false));}
    @PostMapping("/ext/terminal/commands/{id}/abandon") public Object abandon(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid ExceptionCaseService.Action input){return ok(cases.abandon(actor(r),id,input));}
    @GetMapping("/ext/exceptions") public Object cases(HttpServletRequest r,@RequestParam(required=false)String cursor,@RequestParam(required=false)String state,@RequestParam(defaultValue="30")int limit){return ok(s.list(actor(r),true,cursor,state,limit));}
    @GetMapping("/ext/exceptions/{id}") public Object caseDetail(HttpServletRequest r,@PathVariable UUID id){var e=cases.find(actor(r),id);return ok(s.detail(actor(r),(UUID)e.get("command_id")));}
    @PostMapping("/ext/exceptions/{id}/actions") public Object action(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid ExceptionCaseService.Action input){return ok(cases.action(actor(r),id,input));}
}
