package com.aeromes.material.mapper;
import com.aeromes.material.domain.FeedingList;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.*;
public interface FeedingListMapper extends BaseMapper<FeedingList> {
    @Delete("DELETE FROM feeding_list WHERE wo_no = #{woNo} AND issued_qty = 0")
    int deleteDraftFeeding(@Param("woNo") String woNo);
}
