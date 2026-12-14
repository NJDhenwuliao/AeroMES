package com.aeromes.extensions.supply;
import com.auth0.jwt.JWT;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;

@Configuration
public class Security implements WebMvcConfigurer,HandlerInterceptor {
    private final Algorithm algorithm;
    public Security(@Value("${supply.jwt-secret}")String secret){algorithm=Algorithm.HMAC256(secret);}
    public void addInterceptors(InterceptorRegistry registry){registry.addInterceptor(this).addPathPatterns("/supply-api/**");}
    public boolean preHandle(HttpServletRequest req,HttpServletResponse res,Object handler){
        String origin=req.getHeader("Origin");
        if(origin!=null)ApiFailure.require(origin.matches("http://(127\\.0\\.0\\.1|localhost):(5175|8094)"),403,"ORIGIN_DENIED","外部来源不允许");
        String header=req.getHeader("Authorization");
        if(header==null||!header.startsWith("Bearer "))throw new ApiFailure(401,"AUTH_REQUIRED","请使用课程账号重新登录");
        String token=header.substring(7);
        try{
            var jwt=JWT.require(algorithm).build().verify(token);
            var roles=jwt.getClaim("roles").asList(String.class);Long id=jwt.getClaim("uid").asLong();
            String empNo=jwt.getClaim("empNo").asString();
            ApiFailure.require(id!=null&&id>0&&empNo!=null&&!empNo.isBlank()&&roles!=null&&!roles.contains("INTERNAL")&&jwt.getExpiresAt()!=null,401,"AUTH_INVALID","无效用户令牌");
            req.setAttribute("actor",new Actor(id,jwt.getClaim("empNo").asString(),roles,jwt.getClaim("workshop").asString(),token));
            res.setHeader("Cache-Control","no-store");return true;
        }catch(JWTVerificationException e){throw new ApiFailure(401,"AUTH_EXPIRED","登录失效，请原账号重新登录");}
    }
}
