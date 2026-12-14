package com.aeromes.extensions.supply;
import com.fasterxml.jackson.databind.*;
import org.postgresql.util.PGobject;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;
import java.sql.*;
import java.math.BigDecimal;
import static com.aeromes.extensions.supply.ApiFailure.require;

@Component public class Store{
 final JdbcTemplate db;final TransactionTemplate tx;final ObjectMapper json;
 public Store(JdbcTemplate db,TransactionTemplate tx,ObjectMapper json){this.db=db;this.tx=tx;this.json=json;}
 Map<String,Object> row(ResultSet r,int index)throws SQLException{
  var out=new LinkedHashMap<String,Object>();var m=r.getMetaData();
  for(int i=1;i<=m.getColumnCount();i++){Object v=r.getObject(i);if(v instanceof PGobject p&&Set.of("json","jsonb").contains(p.getType()))try{v=json.readTree(p.getValue());}catch(Exception e){throw new SQLException(e);}
   if(v instanceof Timestamp t)v=t.toInstant().toString();if(v instanceof java.sql.Date d)v=d.toLocalDate().toString();if(v instanceof BigDecimal n)v=n.toPlainString();out.put(m.getColumnLabel(i),v);
  }return out;
 }
 List<Map<String,Object>> rows(String sql,Object... args){return db.query(sql,this::row,args);}
 Map<String,Object> one(String sql,Object... args){var rows=rows(sql,args);require(!rows.isEmpty(),404,"NOT_FOUND","供料记录不存在");return rows.get(0);}
 Map<String,Object> get(String table,UUID id,boolean lock){require(Set.of("requirement","replenish_order","material_lot","reservation").contains(table),500,"TABLE","Internal table invalid");return one("select * from "+table+" where id=?"+(lock?" for update":""),id);}
 String encode(Object o){try{return json.writeValueAsString(o);}catch(Exception e){throw new IllegalArgumentException("Invalid data");}}
 Map<String,Object> camel(Map<String,Object> input){var out=new LinkedHashMap<String,Object>();input.forEach((k,v)->{var p=k.split("_");var b=new StringBuilder(p[0]);for(int i=1;i<p.length;i++)b.append(Character.toUpperCase(p[i].charAt(0))).append(p[i].substring(1));out.put(b.toString(),v);});return out;}
 List<Map<String,Object>> publicRows(String sql,Object... args){return rows(sql,args).stream().map(this::camel).toList();}
 Map<String,Object> warehouse(Actor a,String code){var w=one("select * from warehouse where code=?",code);boolean granted=rows("select role from warehouse_grant where emp_no=? and warehouse_code=?",a.empNo(),code).stream().anyMatch(g->a.roles().contains(g.get("role")));require(a.global()||Objects.equals(a.workshop(),w.get("workshop"))||granted,403,"SCOPE_DENIED","不在授权车间或仓库范围内");return w;}
 void scope(Actor a,Map<String,Object> obj){warehouse(a,(String)obj.get("warehouse_code"));}
 static BigDecimal qty(Map<String,Object> row,String key){return new BigDecimal(row.get(key).toString());}
 static long version(Map<String,Object> row){return ((Number)row.get("version")).longValue();}
 static void version(Map<String,Object> row,long expected){require(version(row)==expected,409,"VERSION_CONFLICT","记录已更新，请刷新核对后重新操作");}
 void ledger(UUID command,UUID balance,UUID ref,String action,BigDecimal physical,BigDecimal reserved,long actor){db.update("insert into stock_ledger(id,command_id,balance_id,ref_id,action,physical_delta,reserved_delta,actor_id) values(?,?,?,?,?,?,?,?)",UUID.randomUUID(),command,balance,ref,action,physical,reserved,actor);}
 void audit(UUID command,String type,UUID id,String action,String reason,long actor){db.update("insert into audit_action(id,command_id,subject_type,subject_id,action,reason,actor_id) values(?,?,?,?,?,?,?)",UUID.randomUUID(),command,type,id,action,reason,actor);}
 void event(String type,UUID id,long version,String event,Object payload){db.update("insert into outbox_event(id,aggregate_type,aggregate_id,aggregate_version,event_type,payload) values(?,?,?,?,?,?::jsonb)",UUID.randomUUID(),type,id,version,event,encode(payload));}
}
