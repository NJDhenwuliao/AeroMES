package com.aeromes.order.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.aeromes.order.domain.BomItem;
import org.apache.ibatis.annotations.*;

@Mapper
public interface BomItemMapper extends BaseMapper<BomItem> {
    @Delete("DELETE FROM bom_item WHERE part_no = #{partNo}")
    int deleteForPart(@Param("partNo") String partNo);
}
