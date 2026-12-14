package com.aeromes.process.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("tooling_ledger")
public class ToolingLedger {
    @TableId(type = IdType.AUTO) private Long id;
    private String toolingCode;
    private String toolingName;
    private String toolingType;
    private String status;
    private String holder;
    private String woNo;
    private String location;
    private LocalDate calValidUntil;
    private Integer useCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
