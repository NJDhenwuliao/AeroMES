package com.aeromes.extensions.supply;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import static com.aeromes.extensions.supply.ApiFailure.require;

/** Command, inventory, ledger and result commit together; rejected commands retain their original result. */
@Service public class Commands{
 final Store s;public Commands(Store s){this.s=s;}
 record Outcome(Object result,ApiFailure error){}
 JsonNode canonical(JsonNode n){
  if(n.isObject()){var o=s.json.createObjectNode();var keys=new TreeSet<String>();n.fieldNames().forEachRemaining(keys::add);for(var k:keys)o.set(k,canonical(n.get(k)));return o;}
  if(n.isArray()){var a=s.json.createArrayNode();n.forEach(x->a.add(canonical(x)));return a;}
  if(n.isNumber())return DecimalNode.valueOf(n.decimalValue().stripTrailingZeros());return n;
 }
 String hash(Object payload){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.encode(canonical(s.json.valueToTree(payload))).getBytes(StandardCharsets.UTF_8)));}catch(Exception e){throw new IllegalArgumentException(e);}}
 Object execute(Actor a,UUID id,String type,Object payload,Function<UUID,Object> work){
  String hash=hash(payload);
  Outcome outcome=s.tx.execute(status->{
   s.db.execute("set local lock_timeout='4s'");s.db.execute("set local statement_timeout='12s'");
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"supply-command:"+id);
   var old=s.rows("select * from business_command where id=?",id);
   if(!old.isEmpty()){
    var c=old.get(0);require(((Number)c.get("actor_id")).longValue()==a.id(),403,"OWNER_REQUIRED","仅原操作人可重试或核对此请求");
    require(a.global()||Objects.equals(a.workshop(),c.get("actor_scope")),403,"SCOPE_DENIED","原操作范围已变化，请联系管理人员");
    require(type.equals(c.get("command_type"))&&hash.equals(c.get("payload_hash")),409,"COMMAND_CHANGED","相同请求号不能修改对象或内容");
    if("REJECTED".equals(c.get("status")))return new Outcome(null,new ApiFailure(((Number)c.get("http_status")).intValue(),(String)c.get("error_code"),((JsonNode)c.get("result")).path("message").asText()));
    return new Outcome(c.get("result"),null);
   }
   s.db.update("insert into business_command(id,actor_id,actor_scope,command_type,payload_hash,status) values(?,?,?,?,?,'APPLIED')",id,a.id(),a.workshop(),type,hash);
   Object point=status.createSavepoint();
   try{
    Object result=work.apply(id);s.db.update("update business_command set result=?::jsonb where id=?",s.encode(result),id);status.releaseSavepoint(point);return new Outcome(result,null);
   }catch(ApiFailure e){status.rollbackToSavepoint(point);status.releaseSavepoint(point);s.db.update("update business_command set status='REJECTED',http_status=?,error_code=?,result=?::jsonb where id=?",e.status,e.code,s.encode(Map.of("message",e.getMessage())),id);return new Outcome(null,e);}
  });
  if(outcome.error()!=null)throw outcome.error();return outcome.result();
 }
 Object replay(Actor a,UUID id,String type,Object payload){
  // Caller has already checked current object authorization. Execution still owns canonical replay validation.
  if(s.rows("select id from business_command where id=?",id).isEmpty())return null;
  return execute(a,id,type,payload,key->{throw new IllegalStateException("Existing command disappeared");});
 }
 Object lookup(Actor a,UUID id){var c=s.one("select * from business_command where id=?",id);require(((Number)c.get("actor_id")).longValue()==a.id(),403,"OWNER_REQUIRED","仅原操作人可核对此请求");require(a.global()||Objects.equals(a.workshop(),c.get("actor_scope")),403,"SCOPE_DENIED","原操作范围已变化");var out=s.camel(c);out.remove("payloadHash");return out;}
}
