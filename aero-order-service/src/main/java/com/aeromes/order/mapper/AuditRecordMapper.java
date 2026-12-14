package com.aeromes.order.mapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.aeromes.order.domain.AuditRecord;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface AuditRecordMapper extends BaseMapper<AuditRecord> { }
