package com.aeromes.extensions.supply;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.*;
import org.springframework.web.bind.annotation.*;
@RestController public class Endpoints{
 final Store s;final Commands commands;final Requirements requirements;final Procurement procurement;final Inventory stock;final Queries queries;final Migration migration;final RabbitLink rabbit;
 public Endpoints(Store s,Commands commands,Requirements requirements,Procurement procurement,Inventory stock,Queries queries,Migration migration,RabbitLink rabbit){this.s=s;this.commands=commands;this.requirements=requirements;this.procurement=procurement;this.stock=stock;this.queries=queries;this.migration=migration;this.rabbit=rabbit;}
 Actor a(HttpServletRequest r){return (Actor)r.getAttribute("actor");}Object ok(Object x){return Map.of("code",0,"data",x);}
 @GetMapping("/health")Object health(){ApiFailure.require(migration.ready,503,"STARTING","供料库迁移未完成");s.db.queryForObject("select 1",Integer.class);return Map.of("status","UP","version","0.4.7","inventoryAuthority","EXTENSION_ONLY","brokerEnabled",rabbit.enabled);}
 @GetMapping("/supply-api/warehouses")Object warehouses(HttpServletRequest r){return ok(queries.warehouses(a(r)));}
 @GetMapping("/supply-api/materials")Object materials(HttpServletRequest r){return ok(queries.materials(a(r)));}
 @PostMapping("/supply-api/materials")Object material(HttpServletRequest r,@RequestBody @Valid Inputs.Material in){return ok(requirements.material(a(r),in));}
 @GetMapping("/supply-api/dashboard")Object dashboard(HttpServletRequest r){return ok(queries.dashboard(a(r)));}
 @GetMapping("/supply-api/reconcile")Object reconcile(HttpServletRequest r){return ok(queries.reconcile(a(r)));}
 @GetMapping("/supply-api/commands/{id}")Object command(HttpServletRequest r,@PathVariable UUID id){return ok(commands.lookup(a(r),id));}
 @GetMapping("/supply-api/{kind:requirements|plans|lots|reservations|alerts}")Object list(HttpServletRequest r,@PathVariable String kind,@RequestParam(required=false)String cursor,@RequestParam(defaultValue="30")int limit,@RequestParam(required=false)String warehouse,@RequestParam(required=false)String state){return ok(queries.list(a(r),kind,cursor,limit,warehouse,state));}
 @PostMapping("/supply-api/requirements")Object requirement(HttpServletRequest r,@RequestBody @Valid Inputs.Requirement in){return ok(requirements.create(a(r),in));}
 @GetMapping("/supply-api/requirements/{id}")Object requirement(HttpServletRequest r,@PathVariable UUID id){return ok(queries.requirement(a(r),id));}
 @PostMapping("/supply-api/requirements/{id}/approve")Object approveRequirement(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid Inputs.Action in){return ok(requirements.approve(a(r),id,in));}
 @PostMapping("/supply-api/plans")Object plan(HttpServletRequest r,@RequestBody @Valid Inputs.Plan in){return ok(procurement.create(a(r),in));}
 @GetMapping("/supply-api/plans/{id}")Object plan(HttpServletRequest r,@PathVariable UUID id){queries.reader(a(r));return ok(procurement.detail(a(r),id));}
 @PostMapping("/supply-api/plans/{id}/approve")Object approvePlan(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid Inputs.Action in){return ok(procurement.approve(a(r),id,in));}
 @PostMapping("/supply-api/plans/{id}/receipts")Object receive(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid Inputs.Receipt in){return ok(procurement.receive(a(r),id,in));}
 @GetMapping("/supply-api/lots/{id}")Object lot(HttpServletRequest r,@PathVariable UUID id){return ok(queries.lot(a(r),id));}
 @GetMapping("/supply-api/lots/{id}/trace")Object lotTrace(HttpServletRequest r,@PathVariable UUID id){return ok(queries.traceLot(a(r),id));}
 @PostMapping("/supply-api/lots/{id}/inspect")Object inspect(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid Inputs.Inspect in){return ok(procurement.inspect(a(r),id,in));}
 @PostMapping("/supply-api/lots/{id}/freeze")Object freeze(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid Inputs.Action in){return ok(procurement.freeze(a(r),id,true,in));}
 @PostMapping("/supply-api/lots/{id}/unfreeze")Object unfreeze(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid Inputs.Action in){return ok(procurement.freeze(a(r),id,false,in));}
 @PostMapping("/supply-api/reservations")Object reserve(HttpServletRequest r,@RequestBody @Valid Inputs.Reserve in){return ok(stock.reserve(a(r),in));}
 @GetMapping("/supply-api/reservations/{id}")Object reservation(HttpServletRequest r,@PathVariable UUID id){queries.reader(a(r));return ok(stock.detail(a(r),id));}
 @PostMapping("/supply-api/reservations/{id}/confirm")Object confirm(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid Inputs.Action in){return ok(stock.confirm(a(r),id,in));}
 @PostMapping("/supply-api/reservations/{id}/cancel")Object cancel(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid Inputs.Action in){return ok(stock.cancel(a(r),id,in));}
 @PostMapping("/supply-api/reservations/{id}/issues")Object issue(HttpServletRequest r,@PathVariable UUID id,@RequestBody @Valid Inputs.Issue in){return ok(stock.issue(a(r),id,in));}
 @GetMapping("/supply-api/trace/work-orders/{wo}")Object trace(HttpServletRequest r,@PathVariable String wo){ApiFailure.require(wo.matches("[A-Za-z0-9_-]{1,60}"),400,"INVALID_WORK_ORDER","工单号无效");return ok(queries.traceWorkOrder(a(r),wo));}
}
