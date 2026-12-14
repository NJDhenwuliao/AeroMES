package com.aeromes.extensions.supply;
import org.springframework.boot.*;
import org.springframework.stereotype.Component;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import javax.sql.DataSource;
import java.security.MessageDigest;
import java.util.HexFormat;
@Component public class Migration implements ApplicationRunner{
 final Store s;final DataSource ds;volatile boolean ready;
 public Migration(Store s,DataSource ds){this.s=s;this.ds=ds;}
 public void run(ApplicationArguments args)throws Exception{
  if(!"aeromes_supply_db".equals(s.db.queryForObject("select current_database()",String.class)))throw new IllegalStateException("Supply database mismatch");
  for(int version=1;version<=6;version++)migrate(version);ready=true;
 }
 void migrate(int version)throws Exception{
  var script=new ClassPathResource(String.format("migrations/V%03d.sql",version));String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(script.getContentAsByteArray()));
  s.tx.executeWithoutResult(tx->{s.db.queryForObject("select pg_advisory_xact_lock(731910024)",Object.class);s.db.execute("create table if not exists supply_migration(version integer primary key,checksum varchar(64) not null,created_at timestamptz default now())");
   var rows=s.db.queryForList("select checksum from supply_migration where version=?",version);if(!rows.isEmpty()){if(!hash.equals(rows.get(0).get("checksum")))throw new IllegalStateException("Supply migration checksum changed");return;}
   ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(ds),new org.springframework.core.io.support.EncodedResource(script,java.nio.charset.StandardCharsets.UTF_8));s.db.update("insert into supply_migration(version,checksum) values(?,?)",version,hash);
  });
 }
}
