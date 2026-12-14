package com.aeromes.labor.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("worker")
public class Worker {
    private String workshop;
    private LocalDate certificateValidUntil;
    @TableId(type = IdType.AUTO) private Long id;
    private String empNo;
    private String empName;
    private String team;
    private String skillGrade;
    private String skills;
    private String certificate;
    private BigDecimal ratedHours;
    private BigDecimal loadedHours;
    private Boolean onDuty;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
