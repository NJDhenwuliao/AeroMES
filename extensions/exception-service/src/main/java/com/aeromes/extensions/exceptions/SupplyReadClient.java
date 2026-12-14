package com.aeromes.extensions.exceptions;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
/** Only reads the caller's CURRENT warehouse grants. No service token or cross-database query. */
@Component public class SupplyReadClient {
 final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
 final Store s;final String base;
 public SupplyReadClient(Store s,@Value("${ext.supply-url:http://127.0.0.1:8094}")String base){this.s=s;ApiFailure.require(base.matches("http://127\\.0\\.0\\.1:[0-9]+"),500,"CONFIG","Supply endpoint must be loopback");this.base=base;}
 List<String> warehouses(Actor a){
  var root=read(a,"/supply-api/warehouses");
  if(!root.isArray())throw new ApiFailure(502,"SUPPLY_INVALID","供料权限响应无效");
  var result=new ArrayList<String>();for(var w:root)result.add(SupplyEnvelope.text(w,"code",40));return result;
 }
 com.fasterxml.jackson.databind.JsonNode context(Actor a,UUID lot){return read(a,"/supply-api/lots/"+lot+"/analysis-context");}
 com.fasterxml.jackson.databind.JsonNode findFactoryLots(Actor a,String code){
  return read(a,"/supply-api/workflow/factory/lots?code="+java.net.URLEncoder.encode(code,java.nio.charset.StandardCharsets.UTF_8));
 }
 com.fasterxml.jackson.databind.JsonNode factoryLot(Actor a,UUID lot){return read(a,"/supply-api/workflow/factory/lots/"+lot);}
 com.fasterxml.jackson.databind.JsonNode factoryLotImpact(Actor a,UUID lot){return read(a,"/supply-api/workflow/factory/lots/"+lot+"/impact-orders");}
 com.fasterxml.jackson.databind.JsonNode factoryOrderLots(Actor a,String wo){return read(a,"/supply-api/workflow/factory/orders/"+wo+"/lots");}
 com.fasterxml.jackson.databind.JsonNode proposal(Actor a,UUID id){return read(a,"/supply-api/reallocation-proposals/"+id);}
 com.fasterxml.jackson.databind.JsonNode comparison(Actor a,UUID id){return read(a,"/supply-api/reallocation-comparisons/"+id);}
 com.fasterxml.jackson.databind.JsonNode workflow(Actor a,UUID lot,String kind,int page){ApiFailure.require(Set.of("state","impact","issued","events").contains(kind)&&page>=0&&page<20,400,"TOOL_SCOPE","工具参数无效");return read(a,"/supply-api/workflow/lots/"+lot+"/"+kind+"?page="+page);}
 com.fasterxml.jackson.databind.JsonNode reservation(Actor a,UUID id){return read(a,"/supply-api/reservations/"+id);}
 com.fasterxml.jackson.databind.JsonNode portfolio(Actor a,String warehouse,List<UUID> ids){
  return portfolio(a,warehouse,ids,null);
 }
 com.fasterxml.jackson.databind.JsonNode portfolio(Actor a,String warehouse,List<UUID> ids,String woNo){
  ApiFailure.require(warehouse==null||warehouse.matches("[A-Za-z0-9_-]{1,40}"),400,"WAREHOUSE_INPUT","仓库编码无效");
  ApiFailure.require(woNo==null||woNo.matches("[A-Za-z0-9_-]{1,60}"),400,"WORK_ORDER_INPUT","工单号无效");
  var params=new ArrayList<String>();
  if(warehouse!=null)params.add("warehouse="+warehouse);
  if(woNo!=null)params.add("woNo="+woNo);
  for(UUID id:ids)params.add("requirementIds="+id);
  return read(a,"/supply-api/workflow/portfolio"+(params.isEmpty()?"":"?"+String.join("&",params)));
 }
 com.fasterxml.jackson.databind.JsonNode post(Actor a,String path,Object body){
  ApiFailure.require(path.matches("/supply-api/reservations/[0-9a-f-]{36}/reallocation-(proposals|comparisons)|/supply-api/reallocation-proposals/[0-9a-f-]{36}/apply"),500,"TOOL_SCOPE","写操作路径无效");
  return request(a,path,body);
 }
 private com.fasterxml.jackson.databind.JsonNode request(Actor a,String path,Object body){
  return readRequest(a,path,body);
 }
 private com.fasterxml.jackson.databind.JsonNode read(Actor a,String path){
  return readRequest(a,path,null);
 }
 private com.fasterxml.jackson.databind.JsonNode readRequest(Actor a,String path,Object body){
  try{
   var builder=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(15)).header("Authorization","Bearer "+a.token()).header("Content-Type","application/json");
   var request=(body==null?builder.GET():builder.POST(HttpRequest.BodyPublishers.ofString(s.encode(body)))).build();
   var response=http.send(request,HttpResponse.BodyHandlers.ofInputStream());
   byte[] bytes;try(var input=response.body()){bytes=input.readNBytes(262145);}
   if(response.statusCode()==401)throw new ApiFailure(401,"AUTH_REQUIRED","请重新登录");
   if(response.statusCode()==403)throw new ApiFailure(403,"SCOPE_DENIED","当前账号没有供料查询权限");
   if(response.statusCode()==404)throw new ApiFailure(404,"NOT_FOUND","批次不存在");
   var root=bytes.length<=262144?s.json.readTree(bytes):null;
   if(response.statusCode()==409&&root!=null)throw new ApiFailure(409,root.path("code").asText("BUSINESS_CONFLICT"),root.path("message").asText("业务依据已变化"));
   if(response.statusCode()!=200||root==null||root.path("code").asInt(-1)!=0||!root.hasNonNull("data"))throw new IllegalStateException();
   return root.get("data");
  }catch(ApiFailure e){throw e;}catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();throw new ApiFailure(503,"SCOPE_UNAVAILABLE","供料服务暂不可用，无法确认当前仓库权限，请稍后刷新");}
 }
}
