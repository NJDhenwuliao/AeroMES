package com.aeromes.material.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.aeromes.material.domain.MaterialDemand;
import org.apache.ibatis.annotations.*;

@Mapper
public interface MaterialDemandMapper extends BaseMapper<MaterialDemand> {
    @Delete("DELETE FROM material_demand WHERE wo_no = #{woNo}")
    int deleteDraftDemand(@Param("woNo") String woNo);
}
