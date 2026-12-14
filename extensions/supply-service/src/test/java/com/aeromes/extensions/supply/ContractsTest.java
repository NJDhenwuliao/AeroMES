package com.aeromes.extensions.supply;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ContractsTest{
 @Test void idempotencyNormalizesDecimalScaleAndObjectKeyOrder(){var c=new Commands(new Store(null,null,new ObjectMapper()));var a=new LinkedHashMap<String,Object>();a.put("quantity",new BigDecimal("1.0000"));a.put("warehouse","EXT-WH");var b=new LinkedHashMap<String,Object>();b.put("warehouse","EXT-WH");b.put("quantity",new BigDecimal("1.0"));assertEquals(c.hash(a),c.hash(b));b.put("quantity",new BigDecimal("1.0001"));assertNotEquals(c.hash(a),c.hash(b));}
 @Test void commandCannotIgnoreIdentityOrTargetChanges(){var c=new Commands(new Store(null,null,new ObjectMapper()));assertNotEquals(c.hash(Map.of("id","A","qty",1)),c.hash(Map.of("id","B","qty",1)));}
 @Test void quantitiesMustBePositiveWithFourDecimalPlaces(){try(var factory=Validation.buildDefaultValidatorFactory()){var v=factory.getValidator();var id=UUID.randomUUID();assertTrue(v.validate(new Inputs.PlanLine("EXT-M",new BigDecimal("0.0001"))).isEmpty());assertFalse(v.validate(new Inputs.PlanLine("EXT-M",BigDecimal.ZERO)).isEmpty());assertFalse(v.validate(new Inputs.PlanLine("EXT-M",new BigDecimal("0.00001"))).isEmpty());assertFalse(v.validate(new Inputs.Reserve(id,id,0,BigDecimal.ONE,false,"HELD",3601)).isEmpty());}}
 @Test void sharedDepartmentRolesDoNotAutomaticallyGetAllWarehouses(){var planner=new Actor(1,"EMP-0101",List.of("PLANNER"),"计划管理部","");assertFalse(planner.global());var qc=new Actor(2,"EMP-0701",List.of("QC"),"质量管理部","");assertFalse(qc.global());assertThrows(ApiFailure.class,()->planner.role("WAREHOUSE"));var supervisor=new Actor(3,"EMP-0103",List.of("SUPERVISOR"),"全厂","");assertTrue(supervisor.global());}
}
