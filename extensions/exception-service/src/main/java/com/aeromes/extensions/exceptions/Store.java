package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import org.postgresql.util.PGobject;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class Store {
    final JdbcTemplate db; final TransactionTemplate tx; final ObjectMapper json;
    public Store(JdbcTemplate db,TransactionTemplate tx,ObjectMapper json){this.db=db;this.tx=tx;this.json=json;}
    String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalArgumentException("JSON invalid");}}
    Map<String,Object> row(ResultSet rs,int index)throws SQLException{
        var result=new LinkedHashMap<String,Object>();var meta=rs.getMetaData();
        for(int i=1;i<=meta.getColumnCount();i++){
            Object v=rs.getObject(i);
            if(v instanceof PGobject pg&&Set.of("json","jsonb").contains(pg.getType()))try{v=json.readTree(pg.getValue());}catch(Exception e){throw new SQLException("Invalid stored JSON");}
            if(v instanceof java.sql.Timestamp t)v=t.toInstant().toString();
            result.put(meta.getColumnLabel(i),v);
        }
        return result;
    }
    Map<String,Object> command(UUID id){var rows=db.query("select * from terminal_command where id=?",this::row,id);ApiFailure.require(!rows.isEmpty(),404,"NOT_FOUND","命令不存在");return rows.get(0);}
    Map<String,Object> lock(UUID id){var rows=db.query("select * from terminal_command where id=? for update",this::row,id);ApiFailure.require(!rows.isEmpty(),404,"NOT_FOUND","命令不存在");return rows.get(0);}
    Map<String,Object> caseFor(UUID command){var rows=db.query("select * from exception_case where command_id=?",this::row,command);return rows.isEmpty()?null:rows.get(0);}
    void evidence(UUID command,UUID attempt,String kind,Object data){db.update("insert into evidence_snapshot(id,command_id,attempt_id,kind,data) values(?,?,?,?,?::jsonb)",UUID.randomUUID(),command,attempt,kind,encode(data));}
    void issue(UUID command,String kind,String message){
        db.update("insert into exception_case(id,command_id,kind,message) values(?,?,?,?) on conflict(command_id) do update set kind=excluded.kind,message=excluded.message,resolution_code=null,status=case when exception_case.status='RESOLVED' then 'OPEN' else exception_case.status end,version=exception_case.version+1,updated_at=now()",UUID.randomUUID(),command,kind,shorten(message));
    }
    static String shorten(String s){return s==null?"":s.substring(0,Math.min(590,s.length()));}
    void access(Actor a,Map<String,Object> c){
        if(a.manager()){a.workshop((String)c.get("workshop"));return;}
        ApiFailure.require(a.has("OPERATOR")&&((Number)c.get("owner_id")).longValue()==a.id(),403,"OBJECT_DENIED","仅本人提交人或授权车间管理人员可访问");
    }
    Map<String,Object> publicCommand(Map<String,Object> row){
        var result=camel(row);result.remove("leaseId");result.remove("leaseUntil");result.remove("payloadHash");
        var item=caseFor((UUID)row.get("id"));result.put("exception",item==null?null:camel(item));return result;
    }
    Map<String,Object> camel(Map<String,Object> row){var result=new LinkedHashMap<String,Object>();row.forEach((key,v)->{var parts=key.split("_");var b=new StringBuilder(parts[0]);for(int i=1;i<parts.length;i++)b.append(Character.toUpperCase(parts[i].charAt(0))).append(parts[i].substring(1));result.put(b.toString(),v);});return result;}
    Map<String,Object> detail(Actor a,UUID id){
        var c=command(id);access(a,c);var data=publicCommand(c);
        data.put("attempts",db.query("select * from command_attempt where command_id=? order by sequence desc limit 100",this::row,id).stream().map(this::camel).toList());
        data.put("evidence",db.query("select * from evidence_snapshot where command_id=? order by collected_at desc,id desc limit 40",this::row,id).stream().map(this::camel).toList());
        data.put("actions",db.query("select a.* from case_action a join exception_case e on e.id=a.case_id where e.command_id=? order by a.created_at,a.id limit 200",this::row,id).stream().map(this::camel).toList());
        data.put("attention",db.query("select a.* from case_attention a join exception_case e on e.id=a.case_id where e.command_id=? order by a.level",this::row,id).stream().map(this::camel).toList());
        data.put("analyses",db.query("select id,status,actor_id,created_at,completed_at,message,adopted_at from analysis_job where command_id=? order by created_at desc,id desc limit 10",this::row,id).stream().map(this::camel).toList());
        return data;
    }
    Map<String,Object> list(Actor a,boolean cases,String cursor,String state,int limit){
        ApiFailure.require(a.manager()||a.has("OPERATOR"),403,"ROLE_DENIED","当前角色不能访问终端异常台账");
        limit=Math.max(1,Math.min(50,limit));var args=new ArrayList<Object>();
        String scope;
        if(a.manager()&&!a.allWorkshops()){scope="c.workshop=?";args.add(a.workshop()==null?"":a.workshop());}
        else if(a.manager())scope="true";
        else{scope="c.owner_id=?";args.add(a.id());}
        String prefix=cases?"e":"c",time=cases?"created_at":"received_at";
        String sql="select "+(cases?"e.id as case_id,e.kind,e.status as case_status,e.version as case_version,e.assignee_emp,e.assignee_id,e.attention_level,e.resolution_code,e.created_at as case_created_at,":"")+"c.* from terminal_command c "+(cases?"join exception_case e on e.command_id=c.id ":"")+"where "+scope;
        if(cases&&"ATTENTION".equals(state))sql+=" and e.attention_level>0 and e.status<>'RESOLVED' and c.uncertain";
        else if(state!=null&&!state.isBlank()){sql+=" and "+prefix+".status=?";args.add(state);}
        if(cursor!=null&&!cursor.isBlank()){
            try{String[] pair=new String(Base64.getUrlDecoder().decode(cursor),java.nio.charset.StandardCharsets.UTF_8).split("\\|",2);OffsetDateTime.parse(pair[0]);UUID.fromString(pair[1]);
                sql+=" and ("+prefix+"."+time+","+prefix+".id)<(?::timestamptz,?::uuid)";args.add(pair[0]);args.add(pair[1]);
            }catch(Exception e){throw new ApiFailure(400,"CURSOR_INVALID","分页游标无效");}
        }
        sql+=" order by "+prefix+"."+time+" desc,"+prefix+".id desc limit ?";args.add(limit+1);
        var rows=db.query(sql,this::row,args.toArray());boolean more=rows.size()>limit;if(more)rows=rows.subList(0,limit);
        String next=null;
        if(more&&!rows.isEmpty()){var last=rows.get(rows.size()-1);next=Base64.getUrlEncoder().withoutPadding().encodeToString((last.get(cases?"case_created_at":"received_at")+"|"+last.get(cases?"case_id":"id")).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        var result=new LinkedHashMap<String,Object>();result.put("records",rows.stream().map(r->{var safe=camel(r);safe.remove("leaseId");safe.remove("leaseUntil");safe.remove("payloadHash");return safe;}).toList());result.put("nextCursor",next);return result;
    }
}
