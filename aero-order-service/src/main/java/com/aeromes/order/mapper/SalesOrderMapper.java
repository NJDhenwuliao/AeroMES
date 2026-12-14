package com.aeromes.order.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.aeromes.order.domain.SalesOrder;
import org.apache.ibatis.annotations.*;

@Mapper
public interface SalesOrderMapper extends BaseMapper<SalesOrder> {
    @Select("SELECT * FROM sales_order WHERE order_no = #{orderNo} AND deleted = 0 FOR UPDATE")
    SalesOrder lockByOrderNo(@Param("orderNo") String orderNo);
}
