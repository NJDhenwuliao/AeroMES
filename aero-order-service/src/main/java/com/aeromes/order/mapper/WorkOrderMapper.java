package com.aeromes.order.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.aeromes.order.domain.WorkOrder;
import org.apache.ibatis.annotations.*;

@Mapper
public interface WorkOrderMapper extends BaseMapper<WorkOrder> {
    @Select("SELECT * FROM work_order WHERE wo_no = #{woNo} AND deleted = 0 FOR UPDATE")
    WorkOrder lockByWoNo(@Param("woNo") String woNo);
}
