package com.aeromes.extensions.exceptions;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Reuses connections. No automatic retry of production POST and no arbitrary URL tool. */
@Component
public class CourseClient {
    private final HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final String base;private final ObjectMapper json;
    public CourseClient(@Value("${ext.course-url}")String base,ObjectMapper json){
        ApiFailure.require(base.matches("http://127\\.0\\.0\\.1:[0-9]+/api"),500,"CONFIG","Course endpoint must be loopback /api");this.base=base;this.json=json;
    }
    public static class CourseFailure extends RuntimeException{
        final int code;final boolean uncertain;
        CourseFailure(int code,boolean uncertain,String message){super(message);this.code=code;this.uncertain=uncertain;}
    }
    JsonNode call(Actor actor,String method,String path,JsonNode payload){
        return exchange(actor,method,path,payload,0);
    }
    JsonNode factorySource(Actor actor,String encodedWorkshop){
        return exchange(actor,"GET","/board/data/source"+(encodedWorkshop.isEmpty()?"":"?"+encodedWorkshop),null,16*1024*1024);
    }
    JsonNode factoryDelivery(Actor actor,String encodedQuery){
        return exchange(actor,"GET","/board/quality/otd?"+encodedQuery,null,8*1024*1024);
    }
    private JsonNode exchange(Actor actor,String method,String path,JsonNode payload,int maxBytes){
        try{
            var builder=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(8)).header("Authorization","Bearer "+actor.token()).header("Content-Type","application/json");
            if(method.equals("POST"))builder.POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)));else builder.GET();
            JsonNode result;
            if(maxBytes>0){
                var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofInputStream());
                try(var stream=response.body()){
                    if(response.statusCode()>=500)throw new CourseFailure(5000,true,"课程服务暂不可用，结果需核对");
                    byte[] body=stream.readNBytes(maxBytes+1);
                    if(body.length>maxBytes)throw new CourseFailure(5000,true,"源数据超过分析上限");
                    result=json.readTree(body);
                }
            }else{
                var response=http.send(builder.build(),HttpResponse.BodyHandlers.ofString());
                if(response.statusCode()>=500)throw new CourseFailure(5000,true,"课程服务暂不可用，结果需核对");
                result=json.readTree(response.body());
            }
            if(!result.has("code"))throw new CourseFailure(5000,true,"课程响应格式无法确认");
            int code=result.path("code").asInt();
            if(code!=0)throw new CourseFailure(code,code>=5000,result.path("msg").asText("课程校验拒绝"));
            return result.get("data");
        }catch(CourseFailure e){throw e;}catch(Exception e){if(e instanceof InterruptedException)Thread.currentThread().interrupt();throw new CourseFailure(5000,true,"网络未确认结果，请保留原请求号核对");}
    }
    String q(String s){return URLEncoder.encode(s,StandardCharsets.UTF_8);}
    JsonNode order(Actor a,String wo){return call(a,"GET","/order/work-order/"+q(wo),null);}
    JsonNode operations(Actor a,String wo){return call(a,"GET","/process/operation?woNo="+q(wo),null);}
    List<JsonNode> page(Actor a,String path){
        var all=new ArrayList<JsonNode>();
        for(int p=1;p<=20;p++){
            var data=call(a,"GET",path+"&size=200&page="+p,null);
            if(data==null||!data.path("records").isArray()||!data.path("total").canConvertToLong())throw new CourseFailure(5000,true,"分页响应不完整，不能确认历史结果");
            data.path("records").forEach(all::add);
            if(p*200>=data.path("total").asLong())return all;
        }
        throw new CourseFailure(5000,true,"凭证超过核对上限，不能确认无记录，请人工复核");
    }
    JsonNode receipt(Actor a,String wo,String key){for(var r:page(a,"/process/report/page?woNo="+q(wo)))if(key.equals(r.path("requestKey").asText()))return r;return null;}
    List<JsonNode> labor(Actor a,String wo){return page(a,"/labor/record/page?woNo="+q(wo));}
    JsonNode pending(Actor a){return call(a,"GET","/process/sync/pending",null);}
    JsonNode report(Actor a,JsonNode payload){return call(a,"POST","/process/report",payload);}
}
