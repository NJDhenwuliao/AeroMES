package com.aeromes.board.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("delay_alert")
public class DelayAlert {
    private String workshop;
    public void generate() { delayDays=(int)java.time.temporal.ChronoUnit.DAYS.between(planEnd,forecastEnd);alertLevel=delayDays<=0?"绿":delayDays<=7?"黄":delayDays<=14?"橙":"红";status=delayDays<=0?"已解除":"已生成";scanTime=LocalDateTime.now(); }
    public void push() { com.aeromes.common.util.Rules.require("已生成".equals(status),"预警未生成");status="已推送"; }
    public void clear() { status="已解除"; }

    @TableId(type = IdType.AUTO) private Long id;
    private String alertNo;
    private String woNo;
    private String partName;
    private LocalDate planEnd;
    private LocalDate forecastEnd;
    private Integer delayDays;
    private String alertLevel;
    private String delayReason;
    private String forecastBasis;
    private String causeCategory;
    private BigDecimal progressPct;
    private Integer remainOps;
    private String owner;
    private String status;
    private LocalDateTime scanTime;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
