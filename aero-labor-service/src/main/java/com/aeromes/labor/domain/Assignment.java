package com.aeromes.labor.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("assignment")
public class Assignment {
    private String requestKey,workshop;
    private LocalDateTime updatedAt;
    private BigDecimal plannedHours;
    @TableId(type = IdType.AUTO) private Long id;
    private String woNo;
    private Integer opSeq;
    private String empNo;
    private LocalDateTime planStart;
    private LocalDateTime planEnd;
    private Integer assignQty;
    private String shift;
    private String status;
    private LocalDateTime createdAt;
    private Integer deleted;
}
