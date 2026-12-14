package com.aeromes.common.sync;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
@Configuration @Import(SyncMonitorBoundary.class)
public class SyncConfiguration {
    @Bean public SyncTaskService syncTaskService(JdbcTemplate jdbc,ObjectMapper json,PlatformTransactionManager manager,List<SyncHandler> handlers) {
        return new SyncTaskService(jdbc,json,new TransactionTemplate(manager),handlers);
    }
}
