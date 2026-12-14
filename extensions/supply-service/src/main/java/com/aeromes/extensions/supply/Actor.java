package com.aeromes.extensions.supply;
import java.util.*;
public record Actor(long id,String empNo,List<String> roles,String workshop,String token){
 boolean admin(){return roles.contains("ADMIN");}
 boolean has(String role){return admin()||roles.contains(role);}
 void role(String... allowed){ApiFailure.require(admin()||Arrays.stream(allowed).anyMatch(roles::contains),403,"ROLE_DENIED","当前角色不能执行此供料操作");}
 boolean global(){return admin()||"全厂".equals(workshop)&&roles.contains("SUPERVISOR");}
 void scope(String actual){ApiFailure.require(global()||actual!=null&&actual.equals(workshop),403,"SCOPE_DENIED","不在授权车间或仓库范围内");}
}
