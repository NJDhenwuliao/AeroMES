package com.aeromes.common.sync;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.*;

/** 命令与本地业务同事务入库；接收端按业务键去重，失败持续重试。 */
@RequiredArgsConstructor
public class SyncTaskService {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final TransactionTemplate transactions;
    private final List<SyncHandler> handlers;
    /** 数据库序列在重启及同服务多实例之间单调递增。每类覆盖式投影使用固定生产服务。 */
    public Long nextVersion() { return jdbc.queryForObject("select nextval('sync_command_version')",Long.class); }
    public void enqueue(String key,String type,Object payload) {
        try { jdbc.update("insert into sync_task(task_key,task_type,payload) values(?,?,?) on conflict(task_key) do nothing", key,type,json.writeValueAsString(payload)); }
        catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalArgumentException("同步命令序列化失败",e); }
    }
    @Scheduled(fixedDelay=2000, initialDelay=8000)
    public void dispatch() {
        for (int i=0;i<30;i++) {
            Boolean found = transactions.execute(tx -> {
                List<Map<String,Object>> rows = jdbc.queryForList("select * from sync_task where status='PENDING' and next_retry<=now() order by id limit 1 for update skip locked");
                if (rows.isEmpty()) return false;
                Map<String,Object> row=rows.get(0); String type=(String)row.get("task_type");
                try {
                    SyncHandler handler=handlers.stream().filter(h->h.supports(type)).findFirst().orElseThrow(()->new IllegalStateException("未注册的同步命令："+type));
                    handler.handle(type,(String)row.get("payload"));
                    jdbc.update("update sync_task set status='DONE',completed_at=now(),last_error=null where id=?",row.get("id"));
                } catch(Exception e) {
                    String reason=Objects.toString(e.getMessage(),e.getClass().getSimpleName());
                    jdbc.update("update sync_task set attempts=attempts+1,last_error=?,next_retry=now()+interval '10 seconds' where id=?",reason.substring(0,Math.min(500,reason.length())),row.get("id"));
                }
                return true;
            });
            if (!Boolean.TRUE.equals(found)) break;
        }
    }
    public List<Map<String,Object>> pending() { return jdbc.queryForList("select task_key,task_type,attempts,last_error,created_at from sync_task where status='PENDING' order by id"); }
}
