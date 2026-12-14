package com.aeromes.extensions.exceptions;
import java.util.List;
public record Actor(long id,String empNo,List<String> roles,String workshop,String token){
    public boolean has(String role){return roles.contains("ADMIN")||roles.contains(role);}
    public boolean manager(){return has("TEAM_LEADER")||has("SUPERVISOR");}
    public boolean allWorkshops(){return has("ADMIN") || roles.contains("SUPERVISOR") && "全厂".equals(workshop);}
    public void workshop(String actual){ApiFailure.require(allWorkshops() || actual!=null&&actual.equals(workshop),403,"SCOPE_DENIED","不在授权车间范围内");}
}
