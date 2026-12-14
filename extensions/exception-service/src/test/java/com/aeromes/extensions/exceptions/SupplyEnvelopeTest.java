package com.aeromes.extensions.exceptions;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;
class SupplyEnvelopeTest {
 byte[] valid(){var id=UUID.randomUUID().toString();return ("""
 {"eventId":"%s","source":"aeromes-supply","schemaVersion":1,"aggregateType":"SUPPLY_ALERT","aggregateId":"%s","aggregateVersion":1,"eventType":"SUPPLY_ALERT_SNAPSHOT","occurredAt":"2026-11-14T00:00:00Z","data":{"alertId":"%s","lotId":"%s","kind":"QUALITY_FREEZE","status":"OPEN","reason":"质检冻结","version":1,"materialCode":"M1","warehouseCode":"W1","workshop":"机加","supplierLot":"L1"}}
 """).formatted(UUID.randomUUID(),id,id,UUID.randomUUID()).getBytes(StandardCharsets.UTF_8);}
 byte[] replace(byte[] b,String a,String c){return new String(b,StandardCharsets.UTF_8).replace(a,c).getBytes(StandardCharsets.UTF_8);}
 @Test void canonicalHashIgnoresJsonFieldOrder()throws Exception{var b=valid();var e=new SupplyEnvelope(b);var root=SupplyEnvelope.JSON.readTree(b);var reversed=SupplyEnvelope.JSON.createObjectNode();var keys=new ArrayList<String>();root.fieldNames().forEachRemaining(keys::add);Collections.reverse(keys);keys.forEach(k->reversed.set(k,root.get(k)));assertEquals(e.hash,new SupplyEnvelope(reversed.toString().getBytes(StandardCharsets.UTF_8)).hash);}
 @Test void rejectsUnknownSchemaAndDuplicateJsonFields(){var b=valid();assertThrows(SupplyEnvelope.Invalid.class,()->new SupplyEnvelope(replace(b,"\"schemaVersion\":1","\"schemaVersion\":2")));assertThrows(SupplyEnvelope.Invalid.class,()->new SupplyEnvelope(replace(b,"\"schemaVersion\":1","\"schemaVersion\":1,\"schemaVersion\":1")));}
 @Test void snapshotMustMatchEnvelopeVersion(){assertThrows(SupplyEnvelope.Invalid.class,()->new SupplyEnvelope(replace(valid(),"\"aggregateVersion\":1","\"aggregateVersion\":2")));}
 @Test void rejectsTruncatedOversizedNegativeOrFractionalVersion(){assertThrows(SupplyEnvelope.Invalid.class,()->new SupplyEnvelope("{".getBytes()));assertThrows(SupplyEnvelope.Invalid.class,()->new SupplyEnvelope(new byte[262145]));assertThrows(SupplyEnvelope.Invalid.class,()->new SupplyEnvelope(replace(valid(),"\"aggregateVersion\":1","\"aggregateVersion\":-1")));assertThrows(SupplyEnvelope.Invalid.class,()->new SupplyEnvelope(replace(valid(),"\"aggregateVersion\":1","\"aggregateVersion\":1.5")));}
 @Test void malformedHashIsStableAndDistinct(){assertEquals(SupplyEnvelope.bodyHash("{".getBytes()),SupplyEnvelope.bodyHash("{".getBytes()));assertNotEquals(SupplyEnvelope.bodyHash("{".getBytes()),SupplyEnvelope.bodyHash("[".getBytes()));}
}
