package com.aeromes.order.mapper;
import org.apache.ibatis.annotations.*;
import java.util.Map;

@Mapper
public interface WorkOrderSnapshotMapper {
    @Insert("INSERT INTO work_order_snapshot(wo_no,part_version,route_version,bom_payload) VALUES(#{woNo},#{partVersion},#{routeVersion},#{payload})")
    void save(@Param("woNo") String woNo, @Param("partVersion") String partVersion,
              @Param("routeVersion") String routeVersion, @Param("payload") String payload);

    @Select("SELECT bom_payload FROM work_order_snapshot WHERE wo_no = #{woNo}")
    String bomPayload(String woNo);

    @Select("SELECT part_version, route_version, created_at FROM work_order_snapshot WHERE wo_no = #{woNo}")
    Map<String, Object> versions(String woNo);
}
