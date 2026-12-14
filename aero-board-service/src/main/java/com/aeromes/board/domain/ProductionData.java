package com.aeromes.board.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("production_data")
public class ProductionData {
    public boolean queryByCondition(String source,String requestedDimension) { return java.util.Objects.equals(dataSource,source) && (requestedDimension==null || java.util.Objects.equals(dimension,requestedDimension)); }
    @TableId(type = IdType.AUTO) private Long id;
    private String dataSource;
    private String dimension;
    private LocalDateTime collectTime;
    private String payload;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
