package com.aeromes.process.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("production_schedule")
public class ProductionSchedule {
    public void adjustSchedule(String order) { com.aeromes.common.util.Rules.text(order,"排序依据"); sortOrder=order; adjustTime=LocalDateTime.now(); }

    @TableId(type = IdType.AUTO) private Long id;
    private String planVersion;
    private String woNo;
    private String sortOrder;
    private LocalDateTime adjustTime;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
