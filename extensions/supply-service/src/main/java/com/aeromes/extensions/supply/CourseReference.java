package com.aeromes.extensions.supply;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.aeromes.extensions.supply.ApiFailure.require;
@Component public class CourseReference{
 final Store s;final String url;final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
 public CourseReference(Store s,@Value("${supply.course-url}")String url){require(url.matches("http://127\\.0\\.0\\.1:[0-9]+/api"),500,"CONFIG","Course endpoint must use fixed loopback URL");this.s=s;this.url=url;}
 JsonNode get(Actor a,String path){try{
  var response=http.send(HttpRequest.newBuilder(URI.create(url+path)).timeout(Duration.ofSeconds(8)).header("Authorization","Bearer "+a.token()).GET().build(),HttpResponse.BodyHandlers.ofInputStream());
  byte[] bytes;try(var in=response.body()){bytes=in.readNBytes(1048577);}require(bytes.length<=1048576,502,"REFERENCE_LIMIT","来源数据超出上限");var body=s.json.readTree(bytes);
  int code=body.path("code").asInt(-1);require(response.statusCode()==200&&code==0,code==1002?401:code==1003?403:502,"COURSE_REFERENCE","课程需求暂不可读取或无权限，请稍后核对");return body.path("data");
 }catch(ApiFailure e){throw e;}catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();throw new ApiFailure(502,"COURSE_REFERENCE","课程来源读取失败；未写入供料需求");}}
 Map<String,JsonNode> snapshot(Actor a,String wo,String material){String key=URLEncoder.encode(wo,StandardCharsets.UTF_8);var order=get(a,"/order/work-order/"+key);require(wo.equals(order.path("woNo").asText()),502,"REFERENCE_MISMATCH","来源工单不匹配");var demands=get(a,"/material/demand/"+key);
  for(var d:demands)if(material.equals(d.path("materialCode").asText())&&wo.equals(d.path("woNo").asText()))return Map.of("order",order,"demand",d);
  throw new ApiFailure(409,"DEMAND_MISSING","课程工单中没有此物料需求，请先展开需求");
 }
}
