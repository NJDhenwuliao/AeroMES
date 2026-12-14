package com.aeromes.order.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.aeromes.order.domain.Part;
import org.apache.ibatis.annotations.*;

@Mapper
public interface PartMapper extends BaseMapper<Part> {
    @Select("SELECT * FROM part WHERE part_no = #{partNo} AND deleted = 0 FOR UPDATE")
    Part lockByPartNo(@Param("partNo") String partNo);
}
