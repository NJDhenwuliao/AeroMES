package com.aeromes.order.mapper;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface WorkOrderReleaseMapper {
    @Select("SELECT payload FROM work_order_release WHERE wo_no = #{woNo}")
    String payload(String woNo);

    @Insert("INSERT INTO work_order_release(wo_no, payload) VALUES(#{woNo}, #{payload})")
    void create(@Param("woNo") String woNo, @Param("payload") String payload);

    @Update("UPDATE work_order_release SET completed = TRUE, completed_at = now() WHERE wo_no = #{woNo}")
    void complete(String woNo);

    @Delete("DELETE FROM work_order_release WHERE wo_no=#{woNo} AND completed=FALSE")
    void cancelUnreserved(String woNo);

    @Select("SELECT wo_no FROM work_order_release WHERE completed = FALSE ORDER BY created_at LIMIT 20")
    List<String> pending();
}
