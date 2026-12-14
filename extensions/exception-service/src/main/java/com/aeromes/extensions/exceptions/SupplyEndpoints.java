package com.aeromes.extensions.exceptions;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import static com.aeromes.extensions.exceptions.ApiFailure.require;
@RestController public class SupplyEndpoints {
 final Store s;final RabbitLink rabbit;final SupplyReadClient source;
 public SupplyEndpoints(Store s,RabbitLink rabbit,SupplyReadClient source){this.s=s;this.rabbit=rabbit;this.source=source;}
 Actor actor(HttpServletRequest r){return (Actor)r.getAttribute("actor");}
 Actor admin(HttpServletRequest r){var a=actor(r);require(a.allWorkshops(),403,"ROLE_DENIED","消息诊断仅向管理员及全厂主管开放");return a;}
 Object ok(Object x){return Map.of("code",0,"data",x);}
 @GetMapping("/ext/reservation-replacements")Object replacements(HttpServletRequest r,@RequestParam UUID lotId){
  var codes=source.warehouses(actor(r));var args=new ArrayList<Object>(codes);args.add(s.encode(List.of(lotId)));
  return ok(s.db.query("select * from reservation_replacement_projection where "+(codes.isEmpty()?"false":"warehouse_code in ("+String.join(",",Collections.nCopies(codes.size(),"?"))+")")+" and source_lot_ids @> ?::jsonb order by occurred_at desc,id desc limit 30",s::row,args.toArray()).stream().map(s::camel).toList());
 }
 @GetMapping("/ext/supply-alerts")Object list(HttpServletRequest r,@RequestParam(required=false)String state,@RequestParam(required=false)String cursor,@RequestParam(defaultValue="30")int limit){
  // Authorization is fetched BEFORE opening a database transaction, and never falls back to a wider scope.
  var codes=source.warehouses(actor(r));var args=new ArrayList<Object>(codes);limit=Math.max(1,Math.min(limit,50));
  require(state==null||state.isBlank()||Set.of("OPEN","RELEASED").contains(state),400,"INVALID_STATE","供料异常筛选无效");
  String sql="select * from supply_alert_projection where "+(codes.isEmpty()?"false":"warehouse_code in ("+String.join(",",Collections.nCopies(codes.size(),"?"))+")");
  if(state!=null&&!state.isBlank()){sql+=" and source_status=?";args.add(state);}
  if(cursor!=null&&!cursor.isBlank())try{var p=new String(Base64.getUrlDecoder().decode(cursor),StandardCharsets.UTF_8).split("\\|",2);Instant.parse(p[0]);UUID.fromString(p[1]);sql+=" and (source_occurred_at,alert_id)<(?::timestamptz,?::uuid)";args.add(p[0]);args.add(p[1]);}catch(Exception e){throw new ApiFailure(400,"INVALID_CURSOR","分页游标无效");}
  args.add(limit+1);var rows=s.db.query(sql+" order by source_occurred_at desc,alert_id desc limit ?",s::row,args.toArray());boolean more=rows.size()>limit;if(more)rows=rows.subList(0,limit);String next=null;
  if(more){var last=rows.get(rows.size()-1);next=Base64.getUrlEncoder().withoutPadding().encodeToString((last.get("source_occurred_at")+"|"+last.get("alert_id")).getBytes(StandardCharsets.UTF_8));}
  var out=new LinkedHashMap<String,Object>();out.put("records",rows.stream().map(s::camel).toList());out.put("nextCursor",next);out.put("asOf",Instant.now().toString());out.put("messagingEnabled",rabbit.enabled);out.put("connection",rabbit.state);return ok(out);
 }
 @GetMapping("/ext/messaging")Object summary(HttpServletRequest r,@RequestParam(required=false)String state){
  admin(r);require(state==null||Set.of("RETRY","PROCESSING","DEAD","RESOLVED","ARCHIVED").contains(state),400,"INVALID_STATE","消息状态无效");
  String fields="id,event_id,status,attempt_count,cycle_attempts,next_attempt_at,version,last_error,dead_copy_sent_at,created_at,updated_at";
  return ok(Map.of("enabled",rabbit.enabled,"connection",rabbit.state,"counts",s.db.query("select status as state,count(*) as count from message_failure group by status",s::row),
   "inbox",s.db.query("select outcome,count(*) as count from message_inbox group by outcome",s::row),
   "records",s.db.query("select "+fields+" from message_failure"+(state==null?"":" where status=?")+" order by created_at desc,id desc limit 50",s::row,state==null?new Object[]{}:new Object[]{state}).stream().map(s::camel).toList(),"limit",50));
 }
 @GetMapping("/ext/messaging/{id}")Object detail(HttpServletRequest r,@PathVariable UUID id){
  admin(r);var rows=s.db.query("select id,event_id,status,attempt_count,cycle_attempts,next_attempt_at,version,last_error,dead_copy_sent_at,created_at,updated_at from message_failure where id=?",s::row,id);require(!rows.isEmpty(),404,"NOT_FOUND","失败消息不存在");
  var out=s.camel(rows.get(0));out.put("attempts",s.db.query("select sequence,started_at,finished_at,outcome,error from message_consume_attempt where failure_id=? order by sequence desc limit 50",s::row,id).stream().map(s::camel).toList());
  out.put("actions",s.db.query("select request_id,actor_id,expected_version,action,reason,created_at from message_replay_action where failure_id=? order by created_at desc limit 50",s::row,id).stream().map(s::camel).toList());return ok(out);
 }
 record Replay(@NotNull UUID requestId,@Min(0)long version,@NotBlank @Size(max=500)String reason){}
 @PostMapping("/ext/messaging/{id}/{action:replay|archive}")Object replay(HttpServletRequest r,@PathVariable UUID id,@PathVariable String action,@Valid @RequestBody Replay in){
  var a=admin(r);return ok(s.tx.execute(tx->{
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"exception-message-replay:"+in.requestId());
   var old=s.db.query("select * from message_replay_action where request_id=?",s::row,in.requestId());
   if(!old.isEmpty()){var o=old.get(0);require(id.equals(o.get("failure_id"))&&((Number)o.get("actor_id")).longValue()==a.id()&&((Number)o.get("expected_version")).longValue()==in.version()&&action.equals(o.get("action"))&&in.reason().trim().equals(o.get("reason")),409,"REPLAY_CHANGED","相同请求号须由原操作人重试原内容");return o.get("result");}
   var rows=s.db.query("select * from message_failure where id=? for update",s::row,id);require(!rows.isEmpty(),404,"NOT_FOUND","失败消息不存在");var f=rows.get(0);
   require("DEAD".equals(f.get("status")),409,"STATE_CONFLICT","仅死信可人工重放或归档");require(((Number)f.get("version")).longValue()==in.version(),409,"VERSION_CONFLICT","记录已变化，请刷新后核对");
   require(!action.equals("replay")||!"BODY_TOO_LARGE".equals(f.get("last_error")),409,"BODY_TOO_LARGE","超长原文仅保留摘要证据，不能重放");
   String status=action.equals("replay")?"RETRY":"ARCHIVED";
   s.db.update("update message_failure set status=?,cycle_attempts=0,next_attempt_at=now(),version=version+1,updated_at=now() where id=?",status,id);
   var result=Map.of("id",id,"status",status,"version",in.version()+1);
   s.db.update("insert into message_replay_action(request_id,failure_id,actor_id,expected_version,action,reason,result) values(?,?,?,?,?,?,?::jsonb)",in.requestId(),id,a.id(),in.version(),action,in.reason().trim(),s.encode(result));return result;
  }));
 }
}
