package com.aeromes.process.mapper;
import com.aeromes.process.domain.WoOperation;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.*;
public interface WoOperationMapper extends BaseMapper<WoOperation> {
    @Select("select * from wo_operation where wo_no=#{woNo} and op_seq=#{opSeq} and deleted=0 for update") WoOperation lock(@Param("woNo") String woNo,@Param("opSeq") Integer opSeq);
}
