package com.aeromes.material.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.aeromes.material.domain.InventoryItem;
import org.apache.ibatis.annotations.*;
import java.util.List;

@Mapper
public interface InventoryItemMapper extends BaseMapper<InventoryItem> {
    @Select("SELECT * FROM inventory_item WHERE material_code = #{code} AND deleted = 0 ORDER BY warehouse_code FOR UPDATE")
    List<InventoryItem> lockMaterial(@Param("code") String code);
    @Select("SELECT * FROM inventory_item WHERE material_code = #{code} AND warehouse_code = #{warehouse} AND deleted = 0 FOR UPDATE")
    InventoryItem lockStock(@Param("code") String code, @Param("warehouse") String warehouse);
}
