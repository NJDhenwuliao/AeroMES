package com.aeromes.order.mapper;
import org.apache.ibatis.annotations.*;
import java.util.List;
import java.util.Map;

@Mapper
public interface PartRevisionMapper {
    @Insert("INSERT INTO part_revision(part_id,version_no,payload) VALUES (#{id},#{version},CAST(#{payload} AS jsonb))")
    void archive(@Param("id") Long id, @Param("version") String version, @Param("payload") String payload);
    @Select("SELECT version_no, payload::text AS payload, archived_at FROM part_revision WHERE part_id = #{id} ORDER BY id DESC")
    List<Map<String,Object>> history(@Param("id") Long id);
}
