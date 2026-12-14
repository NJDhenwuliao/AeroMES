package com.aeromes.extensions.exceptions;

import com.fasterxml.jackson.databind.*;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

/** Real pgvector and transactions. Basis vectors test filtering/ranking, not semantic quality. */
@EnabledIfEnvironmentVariable(named="EXT_AGENT_LIVE",matches="true")
class KnowledgeLiveTest {
 static Store s;static PGSimpleDataSource ds;static String schema;Knowledge k;
 static final Actor ADMIN=new Actor(1,"EXT-KB-ADMIN",List.of("ADMIN"),"全厂","");
 static final Actor READER=new Actor(2,"EXT-KB-READER",List.of("WAREHOUSE"),"W03","");
 static final String CONTENT="# 演示😀\n换批不解除质量冻结，已发料保留原来源。";
 @BeforeAll static void setup(){ds=new PGSimpleDataSource();ds.setServerNames(new String[]{"127.0.0.1"});ds.setPortNumbers(new int[]{Integer.parseInt(System.getenv().getOrDefault("EXT_DB_PORT","5432"))});ds.setDatabaseName("aeromes_extension_db");ds.setUser("aeromes_ext");ds.setPassword(System.getenv("EXT_DB_PASSWORD"));schema="ext_kb_verify_"+UUID.randomUUID().toString().replace("-","");new JdbcTemplate(ds).execute("create schema "+schema);ds.setCurrentSchema(schema+",public");s=new Store(new JdbcTemplate(ds),new TransactionTemplate(new DataSourceTransactionManager(ds)),new ObjectMapper().findAndRegisterModules());s.tx.executeWithoutResult(tx->{for(int v=1;v<=8;v++)ScriptUtils.executeSqlScript(DataSourceUtils.getConnection(ds),new EncodedResource(new ClassPathResource(String.format("migrations/V%03d.sql",v)),java.nio.charset.StandardCharsets.UTF_8));});}
 @AfterAll static void cleanup(){if(ds!=null&&schema!=null&&schema.matches("ext_kb_verify_[0-9a-f]{32}"))new JdbcTemplate(ds).execute("drop schema "+schema+" cascade");}
 static class Source extends SupplyReadClient {Source(){super(KnowledgeLiveTest.s,"http://127.0.0.1:18094");}@Override List<String> warehouses(Actor a){return a.has("ADMIN")?List.of("EXT-WH-W03","EXT-WH-W02"):List.of("EXT-WH-W03");}}
 static class LocalKnowledge extends Knowledge {LocalKnowledge(){super(KnowledgeLiveTest.s,new Source(),new Migration(KnowledgeLiveTest.s.db,KnowledgeLiveTest.s.tx,ds),"http://127.0.0.1:18092");}@Override void launch(UUID id){capabilities.put(id,"TEST-CAP");}}
 @BeforeEach void reset(){s.db.execute("truncate kb_command,kb_audit,kb_chunk,kb_revision,kb_document cascade");k=new LocalKnowledge();}
 @AfterEach void stop(){k.stop();}
 JsonNode node(Object x){return s.json.valueToTree(x);}
 List<Double> vector(){var v=new ArrayList<Double>(Collections.nCopies(512,0.0));v.set(0,1.0);return v;}
 UUID draft(String code,String label,List<String> roles,List<String> warehouses){return UUID.fromString(node(k.draft(ADMIN,new Knowledge.Draft(UUID.randomUUID(),code,"EXT 演示",label,"demo.md",CONTENT,LocalDate.now().minusDays(1),null,roles,warehouses))).path("id").asText());}
 UUID draft(){return draft("EXT-TEST","1.0",List.of("WAREHOUSE"),List.of());}
 long version(UUID id){return ((Number)k.revision(id,false).get("version")).longValue();}
 Knowledge.Action action(UUID id){return new Knowledge.Action(UUID.randomUUID(),version(id),"EXT verified demo");}
 UUID index(UUID id){k.index(ADMIN,id,action(id));var r=k.revision(id,false);String text=r.get("content").toString();JsonNode input=node(Map.of("model",Knowledge.MODEL,"contentHash",AnalysisService.sha(text),"chunks",List.of(Map.of("start",0,"end",text.codePointCount(0,text.length()),"section","演示","content",text,"hash",AnalysisService.sha(text),"terms","换批 质量 冻结 已发料 EXT-TEST","embedding",vector()))));k.completeIndex(id,(UUID)r.get("index_lease"),"TEST-CAP",input);return s.db.queryForObject("select id from kb_chunk where revision_id=?",UUID.class,id);}
 UUID publish(){UUID id=draft();index(id);k.publish(ADMIN,id,action(id));return id;}
 JsonNode search(Actor a,String query){return node(k.search(a,"EXT-WH-W03",node(Map.of("query",query,"model",Knowledge.MODEL,"embedding",vector(),"terms",List.of("换批","冻结")))));}
 @Test void readerCannotManageKnowledge(){assertThrows(ApiFailure.class,()->k.draft(READER,new Knowledge.Draft(UUID.randomUUID(),"EXT-TEST","X","1","x.md",CONTENT,LocalDate.now(),null,List.of("WAREHOUSE"),List.of())));}
 @Test void draftRequestIdempotentAndImmutable(){UUID request=UUID.randomUUID();var in=new Knowledge.Draft(request,"EXT-SAME","X","1","x.md",CONTENT,LocalDate.now(),null,List.of("WAREHOUSE"),List.of());assertEquals(node(k.draft(ADMIN,in)),node(k.draft(ADMIN,in)));assertEquals(1,s.db.queryForObject("select count(*) from kb_revision",Integer.class));assertThrows(ApiFailure.class,()->k.draft(ADMIN,new Knowledge.Draft(request,"EXT-SAME","X","1","x.md","changed",LocalDate.now(),null,List.of("WAREHOUSE"),List.of())));}
 @Test void unindexedVersionCannotPublish(){UUID id=draft();assertThrows(ApiFailure.class,()->k.publish(ADMIN,id,action(id)));assertTrue(search(READER,"冻结").path("results").isEmpty());}
 @Test void unicodeCodepointOffsetsAndHashValidated(){UUID id=draft();index(id);assertEquals(CONTENT,k.view(ADMIN,id).get("content"));assertEquals("INDEXED",k.revision(id,false).get("status"));}
 @Test void invalidIndexCompletionRollsBackAllChunks(){UUID id=draft();k.index(ADMIN,id,action(id));var r=k.revision(id,false);JsonNode input=node(Map.of("model",Knowledge.MODEL,"contentHash",AnalysisService.sha(CONTENT),"chunks",List.of(Map.of("start",0,"end",CONTENT.codePointCount(0,CONTENT.length()),"section","X","content","FAKE","hash","wrong","terms","X","embedding",vector()))));assertThrows(ApiFailure.class,()->k.completeIndex(id,(UUID)r.get("index_lease"),"TEST-CAP",input));assertEquals(0,s.db.queryForObject("select count(*) from kb_chunk",Integer.class));}
 @Test void lateIndexLeaseCannotWriteAfterRecovery(){UUID id=draft();k.index(ADMIN,id,action(id));var r=k.revision(id,false);s.db.update("update kb_revision set index_until=now()-interval '1 second' where id=?",id);assertThrows(ApiFailure.class,()->k.indexContext(id,(UUID)r.get("index_lease"),"TEST-CAP"));}
 @Test void publishedVersionSearchableWithCitationAndNoScoreConfidence(){UUID id=publish();var result=search(READER,"EXT-TEST 冻结");assertFalse(result.path("results").isEmpty());assertEquals(id.toString(),result.path("results").get(0).path("revisionId").asText());assertTrue(result.path("results").get(0).path("citationId").asText().startsWith("K-"));assertFalse(result.path("results").get(0).has("similarity"));}
 @Test void explicitDocumentCodeRetrievedEvenWhenOutsideSemanticAndLexicalTopK(){UUID target=draft("EXT-TARGET","1",List.of("WAREHOUSE"),List.of());index(target);k.publish(ADMIN,target,action(target));for(int i=0;i<32;i++){UUID other=draft("EXT-NOISE-"+i,"1",List.of("WAREHOUSE"),List.of());index(other);k.publish(ADMIN,other,action(other));}var result=search(READER,"按EXT-TARGET回答冻结");assertEquals("EXT-TARGET",result.path("results").get(0).path("code").asText());}
 @Test void oldVersionSupersededAtomicallyAndReferencesInvalidated(){UUID old=publish();UUID chunk=s.db.queryForObject("select id from kb_chunk where revision_id=?",UUID.class,old);UUID newer=draft("EXT-TEST","2.0",List.of("WAREHOUSE"),List.of());index(newer);k.publish(ADMIN,newer,action(newer));assertEquals("SUPERSEDED",k.revision(old,false).get("status"));assertEquals(newer.toString(),search(READER,"冻结").path("results").get(0).path("revisionId").asText());var check=node(k.validate(READER,"EXT-WH-W03",node(List.of("K-"+chunk))));assertFalse(check.path("references").get(0).path("available").asBoolean());assertEquals(CONTENT,k.view(ADMIN,old).get("content"));}
 @Test void warehouseFilterAppliedBeforeVectorRanking(){UUID id=draft("EXT-PRIVATE","1",List.of("WAREHOUSE"),List.of("EXT-WH-W02"));index(id);k.publish(ADMIN,id,action(id));assertTrue(search(READER,"冻结").path("results").isEmpty());assertThrows(ApiFailure.class,()->k.view(READER,id));}
 @Test void roleFilterAppliedBeforeVectorRanking(){UUID id=draft("EXT-QC","1",List.of("QC"),List.of());index(id);k.publish(ADMIN,id,action(id));assertTrue(search(READER,"冻结").path("results").isEmpty());}
 @Test void withdrawnDocumentHiddenFromSearchAndHistory(){UUID id=publish();UUID chunk=s.db.queryForObject("select id from kb_chunk where revision_id=?",UUID.class,id);var stored=Map.of("explanation",Map.of("clauses",List.of(Map.of("text","SECRET解释","citations",List.of("K-"+chunk))),"citations",List.of(Map.of("citationId","K-"+chunk,"title","SECRET"))));k.withdraw(ADMIN,id,action(id));assertTrue(search(READER,"冻结").path("results").isEmpty());String safe=k.protect(READER,"EXT-WH-W03",stored).toString();assertFalse(safe.contains("SECRET"));assertTrue(safe.contains("UNAVAILABLE"));}
 @Test void scopeRevocationInvalidatesPreviouslyReturnedText(){UUID id=publish();var r=k.revision(id,false);UUID chunk=s.db.queryForObject("select id from kb_chunk where revision_id=?",UUID.class,id);k.scope(ADMIN,(UUID)r.get("document_id"),new Knowledge.Scope(UUID.randomUUID(),0,List.of("QC"),List.of(),"EXT revoke reader"));assertFalse(node(k.validate(READER,"EXT-WH-W03",node(List.of("K-"+chunk)))).path("references").get(0).path("available").asBoolean());assertTrue(search(READER,"冻结").path("results").isEmpty());}
 @Test void effectiveDateExcludedBeforeRanking(){UUID id=publish();s.db.update("update kb_revision set effective_from=current_date+1 where id=?",id);assertTrue(search(READER,"冻结").path("results").isEmpty());}
 @Test void expiredVersionCannotBeNewlyPublished(){UUID id=draft();index(id);s.db.update("update kb_revision set effective_from=current_date-2,effective_until=current_date-1 where id=?",id);assertThrows(ApiFailure.class,()->k.publish(ADMIN,id,action(id)));}
 @Test void publishAndWithdrawOriginalCommandsAreIdempotent(){UUID id=draft();index(id);var p=action(id);k.publish(ADMIN,id,p);k.publish(ADMIN,id,p);var w=action(id);k.withdraw(ADMIN,id,w);k.withdraw(ADMIN,id,w);assertEquals(2,s.db.queryForObject("select count(*) from kb_audit where action in ('PUBLISH','WITHDRAW')",Integer.class));}
 @Test void invalidVectorAndTsqueryCharactersRejected(){UUID id=publish();assertThrows(ApiFailure.class,()->k.search(READER,"EXT-WH-W03",node(Map.of("query","X","model",Knowledge.MODEL,"embedding",List.of(1.0),"terms",List.of()))));assertThrows(ApiFailure.class,()->k.search(READER,"EXT-WH-W03",node(Map.of("query","X","model",Knowledge.MODEL,"embedding",vector(),"terms",List.of("a');drop")))));}
 @Test void metadataChangeRequiresExplicitScopeAction(){draft();assertThrows(ApiFailure.class,()->draft("EXT-TEST","2.0",List.of("QC"),List.of()));}
 @Test void duplicateVersionHasExplicitConflictInsteadOfUncertainServerError(){draft();var error=assertThrows(ApiFailure.class,()->draft());assertEquals(409,error.status);assertEquals("KB_VERSION_EXISTS",error.code);assertEquals(1,s.db.queryForObject("select count(*) from kb_revision",Integer.class));}
 @Test void longQuestionHistoryRevalidatesMoreThanOneHundredReferences(){var refs=new ArrayList<Object>();for(int i=0;i<105;i++)refs.add(Map.of("citationId","K-"+UUID.randomUUID(),"content","MUST-HIDE"));String safe=k.protect(READER,"EXT-WH-W03",Map.of("history",refs)).toString();assertFalse(safe.contains("MUST-HIDE"));assertTrue(safe.contains("UNAVAILABLE"));}
 @Test void arbitraryIndexCapabilityCannotReadUnpublishedText(){UUID id=draft();k.index(ADMIN,id,action(id));var r=k.revision(id,false);assertThrows(ApiFailure.class,()->k.indexContext(id,(UUID)r.get("index_lease"),"WRONG"));}
 @Test void publicHistoryNeverEchoesModelGeneratedKnowledgeQueries(){
  var raw=Map.of("search",Map.of("query","MODEL-COPIED-OLD-EXCERPT","retrievedAt","2026-11-18T00:00:00Z","results",List.of()),
   "draft",Map.of("clauses",List.of(),"nextQuery","MODEL-COPIED-OLD-EXCERPT"),"question","user-entered question");
  var safe=k.protect(READER,"EXT-WH-W03",raw);
  assertFalse(safe.toString().contains("MODEL-COPIED-OLD-EXCERPT"));assertEquals("user-entered question",safe.path("question").asText());
 }
}
