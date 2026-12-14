package com.aeromes.order.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.aeromes.order.domain.CraftRoute;
import org.apache.ibatis.annotations.*;

@Mapper
public interface CraftRouteMapper extends BaseMapper<CraftRoute> {
    @Select("SELECT * FROM craft_route WHERE route_code = #{code} AND deleted = 0 FOR UPDATE")
    CraftRoute lockByCode(@Param("code") String code);
}
