package com.aeromes.material.mapper;
import com.aeromes.material.domain.StockReservation;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.*;
public interface StockReservationMapper extends BaseMapper<StockReservation> {
    @Select("SELECT 1 FROM pg_advisory_xact_lock(hashtextextended(#{woNo}, 0))")
    int lockWorkOrder(@Param("woNo") String woNo);
}
