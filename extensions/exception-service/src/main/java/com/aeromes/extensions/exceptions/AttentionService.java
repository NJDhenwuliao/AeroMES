package com.aeromes.extensions.exceptions;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Persistent in-app reminders only; never logs in, retries production, or sends external messages. */
@Service
public class AttentionService {
    final Store s;final Migration migration;final long first,second;
    public AttentionService(Store s,Migration migration,@Value("${ext.attention-first-seconds:3600}")long first,@Value("${ext.attention-second-seconds:86400}")long second){this.s=s;this.migration=migration;this.first=Math.max(1,first);this.second=Math.max(this.first+1,second);}
    @Scheduled(fixedDelayString="${ext.attention-poll-ms:60000}",initialDelay=15000)
    public void scan(){
        if(!migration.ready)return;
        var ids=s.db.queryForList("select c.id from terminal_command c join exception_case e on e.command_id=c.id where c.uncertain and e.status<>'RESOLVED' and e.attention_level<2 and e.created_at<now()-(?*interval '1 second') order by e.created_at limit 30",UUID.class,first);
        for(var id:ids)s.tx.executeWithoutResult(tx->{
            var c=s.lock(id);if(!Boolean.TRUE.equals(c.get("uncertain")))return;
            var rows=s.db.query("select *,extract(epoch from (now()-created_at)) as age_seconds from exception_case where command_id=? for update",s::row,id);if(rows.isEmpty())return;var e=rows.get(0);
            if("RESOLVED".equals(e.get("status")))return;
            int level=((Number)e.get("age_seconds")).longValue()>=second?2:1;
            if(((Number)e.get("attention_level")).intValue()>=level)return;
            String text=level==2?"长期未确认：请主管跟进责任人与权威对账，禁止换键重报":"结果未确认已超时：请认领人跟进原回执，未认领时联系班组长";
            int added=s.db.update("insert into case_attention(id,case_id,level,message) values(?,?,?,?) on conflict(case_id,level) do nothing",UUID.randomUUID(),e.get("id"),level,text);
            if(added==0)return;
            s.db.update("update exception_case set attention_level=?,escalated_at=now(),version=version+1,updated_at=now() where id=?",level,e.get("id"));
            s.db.update("insert into case_action(id,case_id,actor_id,actor_emp,action,reason,before_state,after_state) values(?,?,0,'SYSTEM','attention',?,?,?)",UUID.randomUUID(),e.get("id"),text,e.get("status"),e.get("status"));
        });
    }
}
