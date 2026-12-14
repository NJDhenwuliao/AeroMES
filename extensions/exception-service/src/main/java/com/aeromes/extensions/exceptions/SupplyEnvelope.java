package com.aeromes.extensions.exceptions;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.fasterxml.jackson.core.JsonParser;
import java.security.MessageDigest;
import java.util.*;
import java.time.Instant;
import java.nio.charset.StandardCharsets;

/** Validates the versioned external contract before any projection is changed. */
final class SupplyEnvelope {
 static final ObjectMapper JSON=new ObjectMapper(com.fasterxml.jackson.core.JsonFactory.builder().streamReadConstraints(com.fasterxml.jackson.core.StreamReadConstraints.builder().maxNestingDepth(32).maxStringLength(8192).maxNumberLength(64).build()).build()).enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
 static final int MAX_BODY=262144;
 static class Invalid extends RuntimeException{Invalid(String code){super(code);}}
 final JsonNode root,data;final UUID id,aggregate;final String type,aggregateType,hash;final long version;final Instant occurred;
 SupplyEnvelope(byte[] bytes){
  try{
   if(bytes.length>MAX_BODY)throw new Invalid("BODY_TOO_LARGE");
   root=JSON.readTree(bytes);if(root==null||!root.isObject())throw new Invalid("INVALID_JSON");
   id=uuid(root,"eventId");aggregate=uuid(root,"aggregateId");type=text(root,"eventType",50);aggregateType=text(root,"aggregateType",30);
   if(!"aeromes-supply".equals(text(root,"source",50)))throw new Invalid("UNKNOWN_SOURCE");
   if(!root.path("schemaVersion").isIntegralNumber()||!root.path("schemaVersion").canConvertToInt()||root.path("schemaVersion").intValue()!=1)throw new Invalid("UNKNOWN_SCHEMA");
   version=number(root,"aggregateVersion");occurred=Instant.parse(text(root,"occurredAt",60));data=root.path("data");
   if(!data.isObject())throw new Invalid("INVALID_DATA");
   Set<String> allowed=switch(aggregateType){case "RECEIPT"->Set.of("RECEIVED");case "LOT"->Set.of("QUALITY_DECIDED","LOT_FROZEN","LOT_UNFROZEN");case "RESERVATION"->Set.of("RESERVATION_CREATED","RESERVATION_COMMITTED","CANCELLED","EXPIRED");case "ISSUE"->Set.of("MATERIAL_ISSUED");case "SUPPLY_ALERT"->Set.of("SUPPLY_ALERT_SNAPSHOT");case "REPLACEMENT"->Set.of("RESERVATION_REPLACED");default->Set.of();};
   if(!allowed.contains(type))throw new Invalid("UNKNOWN_EVENT_TYPE");
   if(type.equals("SUPPLY_ALERT_SNAPSHOT")){
    if(!uuid(data,"alertId").equals(aggregate)||number(data,"version")!=version)throw new Invalid("SNAPSHOT_VERSION_MISMATCH");
    uuid(data,"lotId");text(data,"materialCode",40);text(data,"warehouseCode",40);text(data,"workshop",100);text(data,"supplierLot",60);text(data,"reason",500);
    if(!"QUALITY_FREEZE".equals(text(data,"kind",30))||!Set.of("OPEN","RELEASED").contains(text(data,"status",20)))throw new Invalid("INVALID_ALERT_STATE");
   }
   if(type.equals("RESERVATION_REPLACED")){
    if(version!=0||!uuid(data,"replacementId").equals(aggregate)||uuid(data,"sourceReservationId").equals(uuid(data,"targetReservationId")))throw new Invalid("INVALID_REPLACEMENT_ID");
    uuid(data,"proposalId");text(data,"warehouseCode",40);text(data,"materialCode",40);text(data,"woNo",60);
    if(!Set.of("kg","件","m").contains(text(data,"unit",10)))throw new Invalid("INVALID_UNIT");
    var quantity=new java.math.BigDecimal(text(data,"quantity",24));if(quantity.signum()<=0||quantity.scale()>4||quantity.precision()-quantity.scale()>14)throw new Invalid("INVALID_QUANTITY");
    for(String key:List.of("sourceLotIds","targetLotIds")){var lots=data.path(key);if(!lots.isArray()||lots.isEmpty()||lots.size()>50)throw new Invalid("INVALID_LOTS");var ids=new HashSet<UUID>();for(var lot:lots){var wrapper=JSON.createObjectNode();wrapper.set("id",lot);if(!ids.add(uuid(wrapper,"id")))throw new Invalid("DUPLICATE_LOT");}}
   }
   hash=digest(canonical(root).toString().getBytes(StandardCharsets.UTF_8));
  }catch(Invalid e){throw e;}catch(Exception e){throw new Invalid("INVALID_ENVELOPE");}
 }
 static String text(JsonNode n,String key,int max){JsonNode v=n.path(key);if(!v.isTextual()||v.textValue().isBlank()||v.textValue().length()>max)throw new Invalid("INVALID_"+key.toUpperCase(Locale.ROOT));return v.textValue();}
 static UUID uuid(JsonNode n,String k){String s=text(n,k,36);try{UUID id=UUID.fromString(s);if(!id.toString().equalsIgnoreCase(s))throw new IllegalArgumentException();return id;}catch(Exception e){throw new Invalid("INVALID_UUID");}}
 static long number(JsonNode n,String k){var v=n.path(k);if(!v.isIntegralNumber()||!v.canConvertToLong()||v.longValue()<0)throw new Invalid("INVALID_VERSION");return v.longValue();}
 static JsonNode canonical(JsonNode n){
  if(n.isObject()){var out=JSON.createObjectNode();var keys=new TreeSet<String>();n.fieldNames().forEachRemaining(keys::add);keys.forEach(k->out.set(k,canonical(n.get(k))));return out;}
  if(n.isArray()){var out=JSON.createArrayNode();n.forEach(x->out.add(canonical(x)));return out;}
  if(n.isNumber())return DecimalNode.valueOf(n.decimalValue().stripTrailingZeros());return n;
 }
 static String digest(byte[] body){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));}catch(Exception e){throw new IllegalStateException(e);}}
 static String bodyHash(byte[] body){try{return new SupplyEnvelope(body).hash;}catch(Invalid e){return digest(body);}}
}
