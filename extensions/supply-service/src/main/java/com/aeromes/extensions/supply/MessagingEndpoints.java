package com.aeromes.extensions.supply;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static com.aeromes.extensions.supply.ApiFailure.require;
@RestController public class MessagingEndpoints {
 final Store s;final RabbitLink rabbit;
 public MessagingEndpoints(Store s,RabbitLink rabbit){this.s=s;this.rabbit=rabbit;}
 Actor admin(HttpServletRequest r){var a=(Actor)r.getAttribute("actor");require(a.global(),403,"ROLE_DENIED","消息诊断仅向管理员及全厂主管开放");return a;}
 Object ok(Object o){return Map.of("code",0,"data",o);}
 record Replay(@NotNull UUID requestId,@Min(0)long version,@NotBlank @Size(max=500)String reason){}
 @GetMapping("/supply-api/messaging")Object summary(HttpServletRequest r,@RequestParam(required=false)String state){
  admin(r);require(state==null||Set.of("PENDING","IN_FLIGHT","SENT","DEAD").contains(state),400,"INVALID_STATE","消息状态无效");
  return ok(Map.of("enabled",rabbit.enabled,"connection",rabbit.state,"counts",s.publicRows("select publish_state as state,count(*) as count,min(created_at) as oldest_at from outbox_event group by publish_state"),
   "records",state==null?s.publicRows("select id,event_type,aggregate_type,aggregate_id,aggregate_version,publish_state,attempt_count,cycle_attempts,next_attempt_at,last_error,created_at,published_at,version from outbox_event order by created_at desc,id desc limit 50"):
   s.publicRows("select id,event_type,aggregate_type,aggregate_id,aggregate_version,publish_state,attempt_count,cycle_attempts,next_attempt_at,last_error,created_at,published_at,version from outbox_event where publish_state=? order by created_at desc,id desc limit 50",state),"limit",50));
 }
 @GetMapping("/supply-api/messaging/{id}")Object detail(HttpServletRequest r,@PathVariable UUID id){
  admin(r);var e=s.one("select id,event_type,aggregate_type,aggregate_id,aggregate_version,publish_state,attempt_count,cycle_attempts,next_attempt_at,last_error,created_at,published_at,version from outbox_event where id=?",id);var out=s.camel(e);
  out.put("attempts",s.publicRows("select sequence,started_at,finished_at,outcome,error from message_publish_attempt where event_id=? order by sequence desc limit 50",id));
  out.put("actions",s.publicRows("select request_id,actor_id,reason,expected_version,created_at from message_replay_action where event_id=? order by created_at desc limit 50",id));return ok(out);
 }
 @PostMapping("/supply-api/messaging/{id}/replay")Object replay(HttpServletRequest r,@PathVariable UUID id,@Valid @RequestBody Replay in){
  var a=admin(r);return ok(s.tx.execute(tx->{
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"supply-message-replay:"+in.requestId());
   var old=s.rows("select * from message_replay_action where request_id=?",in.requestId());
   if(!old.isEmpty()){var o=old.get(0);require(Objects.equals(o.get("event_id"),id)&&((Number)o.get("actor_id")).longValue()==a.id()&&((Number)o.get("expected_version")).longValue()==in.version()&&Objects.equals(o.get("reason"),in.reason().trim()),409,"REPLAY_CHANGED","相同请求号须由原操作人重试原内容");return o.get("result");}
   var e=s.one("select * from outbox_event where id=? for update",id);require("DEAD".equals(e.get("publish_state")),409,"STATE_CONFLICT","仅已停止自动重试的消息可人工重放");Store.version(e,in.version());
   s.db.update("update outbox_event set publish_state='PENDING',cycle_attempts=0,next_attempt_at=now(),version=version+1 where id=?",id);
   var result=Map.of("id",id,"publishState","PENDING","version",in.version()+1);
   s.db.update("insert into message_replay_action(request_id,event_id,actor_id,expected_version,reason,result) values(?,?,?,?,?,?::jsonb)",in.requestId(),id,a.id(),in.version(),in.reason().trim(),s.encode(result));return result;
  }));
 }
}
