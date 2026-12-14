package com.aeromes.material.mapper;
import org.apache.ibatis.annotations.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Mapper
public interface MaterialShortageMapper {
    @Insert("INSERT INTO material_shortage(wo_no,material_code,demand_qty,available_qty,shortage_qty,status) "
            + "VALUES(#{woNo},#{materialCode},#{demandQty},#{availableQty},GREATEST(0,#{demandQty}-#{availableQty}), "
            + "CASE WHEN #{demandQty}>#{availableQty} THEN '待补料' ELSE '已齐套' END) "
            + "ON CONFLICT(wo_no,material_code) DO UPDATE SET demand_qty=excluded.demand_qty,available_qty=excluded.available_qty,"
            + "shortage_qty=excluded.shortage_qty,status=excluded.status,updated_at=now()")
    void refresh(@Param("woNo") String woNo, @Param("materialCode") String materialCode,
                 @Param("demandQty") BigDecimal demandQty, @Param("availableQty") BigDecimal availableQty);

    @Delete("DELETE FROM material_shortage WHERE wo_no=#{woNo}")
    void clear(String woNo);

    @Select("SELECT * FROM material_shortage WHERE wo_no=#{woNo} AND status='待补料' ORDER BY material_code")
    List<Map<String, Object>> list(String woNo);
}
