package com.aeromes.process.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("operation_log")
public class OperationLog {
    @TableId(type = IdType.AUTO) private Long id;
    private String woNo;
    private Integer opSeq;
    private String action;
    private Integer qty;
    private String operator;
    private LocalDateTime opTime;
    private String remark;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
