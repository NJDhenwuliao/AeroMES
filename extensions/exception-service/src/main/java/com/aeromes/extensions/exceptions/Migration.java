package com.aeromes.extensions.exceptions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import javax.sql.DataSource;

/** Versioned, checksum-verified migration in the extension database only. */
@Component
public class Migration implements ApplicationRunner {
    volatile boolean ready;
    private final JdbcTemplate jdbc; private final TransactionTemplate tx; private final DataSource source;
    public Migration(JdbcTemplate jdbc,TransactionTemplate tx,DataSource source){this.jdbc=jdbc;this.tx=tx;this.source=source;}
    public void run(ApplicationArguments args)throws Exception {
        if(!"aeromes_extension_db".equals(jdbc.queryForObject("select current_database()",String.class)))throw new IllegalStateException("Extension database name mismatch");
        for(int version=1;version<=12;version++)migrate(version);
        ready=true;
    }
    private void migrate(int version)throws Exception{
        var resource=new ClassPathResource(String.format("migrations/V%03d.sql",version));
        String checksum=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(resource.getContentAsByteArray()));
        tx.executeWithoutResult(s->{
            jdbc.queryForObject("select pg_advisory_xact_lock(731910021)",Object.class);
            jdbc.execute("create table if not exists extension_migration(version integer primary key,checksum varchar(64) not null,applied_at timestamptz default now())");
            var rows=jdbc.queryForList("select checksum from extension_migration where version=?",version);
            if(!rows.isEmpty()){if(!checksum.equals(rows.get(0).get("checksum")))throw new IllegalStateException("Migration checksum mismatch");return;}
            ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(source),new org.springframework.core.io.support.EncodedResource(resource,StandardCharsets.UTF_8));
            jdbc.update("insert into extension_migration(version,checksum) values(?,?)",version,checksum);
        });
    }
}
