package com.aeromes.extensions.supply;
import org.springframework.stereotype.Service;
import java.util.*;
import java.util.concurrent.locks.ReentrantLock;
import static com.aeromes.extensions.supply.ApiFailure.require;
@Service public class Requirements{
 final Store s;final Commands commands;final CourseReference course;
 final ReentrantLock[] locks=new ReentrantLock[128];
 public Requirements(Store s,Commands commands,CourseReference course){this.s=s;this.commands=commands;this.course=course;Arrays.setAll(locks,i->new ReentrantLock());}
 Object material(Actor a,Inputs.Material in){a.role("PLANNER");return commands.execute(a,in.requestId(),"MATERIAL_CREATE",in,key->{
  s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"supply-material:"+in.code());
  require(s.rows("select code from material where code=?",in.code()).isEmpty(),409,"MATERIAL_EXISTS","物料编码已存在");s.db.update("insert into material(code,name,unit) values(?,?,?)",in.code(),in.name(),in.unit());return Map.of("code",in.code(),"name",in.name(),"unit",in.unit());
 });}
 Object create(Actor a,Inputs.Requirement in){
  var lock=locks[(in.requestId().hashCode()&Integer.MAX_VALUE)%locks.length];lock.lock();try{return createLocked(a,in);}finally{lock.unlock();}
 }
 Object createLocked(Actor a,Inputs.Requirement in){
  a.role("PLANNER");s.warehouse(a,in.warehouseCode());
  boolean exists=!s.rows("select id from business_command where id=?",in.requestId()).isEmpty();var source=exists?null:course.snapshot(a,in.woNo(),in.materialCode());
  return commands.execute(a,in.requestId(),"REQUIREMENT_CREATE",in,key->{
   s.db.queryForObject("select pg_advisory_xact_lock(hashtextextended(?,0))",Object.class,"supply-demand:"+in.woNo()+":"+in.materialCode());
   var warehouse=s.warehouse(a,in.warehouseCode());s.one("select * from material where code=?",in.materialCode());
   require(source!=null&&Objects.equals(source.get("order").path("workshop").asText(),warehouse.get("workshop")),409,"WAREHOUSE_SCOPE","扩展仓库必须与来源工单车间一致");
   var demand=source.get("demand");require(demand.hasNonNull("demandQty")&&in.quantity().compareTo(demand.path("demandQty").decimalValue())<=0,409,"DEMAND_LIMIT","扩展批准需求不能超过引用的工单定额；不是课程库存缺口扣减");
   require(s.rows("select id from requirement where wo_no=? and material_code=?",in.woNo(),in.materialCode()).isEmpty(),409,"REQUIREMENT_EXISTS","该工单物料已有扩展供料需求");
   UUID id=UUID.randomUUID();s.db.update("insert into requirement(id,wo_no,material_code,warehouse_code,workshop,quantity,status,source_snapshot,reason,created_by) values(?,?,?,?,?,?,'DRAFT',?::jsonb,?,?)",id,in.woNo(),in.materialCode(),in.warehouseCode(),warehouse.get("workshop"),in.quantity(),s.encode(source),in.reason(),a.id());s.audit(key,"REQUIREMENT",id,"CREATE",in.reason(),a.id());return s.camel(s.get("requirement",id,false));
  });
 }
 Object approve(Actor a,UUID id,Inputs.Action in){a.role("SUPERVISOR");return commands.execute(a,in.requestId(),"REQUIREMENT_APPROVE",Map.of("id",id,"input",in),key->{
  var row=s.get("requirement",id,true);s.scope(a,row);Store.version(row,in.version());require("DRAFT".equals(row.get("status")),409,"STATE_CONFLICT","仅草稿需求可审批");require(a.admin()||((Number)row.get("created_by")).longValue()!=a.id(),409,"SEPARATION_REQUIRED","需求创建人与审批人须分离");
  s.db.update("update requirement set status='APPROVED',approved_by=?,version=version+1 where id=?",a.id(),id);s.audit(key,"REQUIREMENT",id,"APPROVE",in.reason(),a.id());return s.camel(s.get("requirement",id,false));
 });}
}
