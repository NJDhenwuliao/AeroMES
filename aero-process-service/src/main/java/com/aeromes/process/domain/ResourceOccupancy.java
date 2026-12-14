package com.aeromes.process.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("resource_occupancy")
public class ResourceOccupancy {
    public void submit() { com.aeromes.common.util.Rules.require(startTime!=null && endTime!=null && endTime.isAfter(startTime),"占用时间无效"); status="待确认"; }
    public void confirm() { com.aeromes.common.util.Rules.require("待确认".equals(status),"占用单非待确认"); status="已登记"; }
    public void release() { com.aeromes.common.util.Rules.require(java.util.List.of("已登记","使用中").contains(status),"占用单不能释放"); status="已释放"; }

    @TableId(type = IdType.AUTO) private Long id;
    private String occupancyNo;
    private String resourceType;
    private String resourceCode;
    private String woNo;
    private Integer opSeq;
    @com.fasterxml.jackson.annotation.JsonFormat(pattern="yyyy-MM-dd HH:mm:ss") private LocalDateTime startTime;
    @com.fasterxml.jackson.annotation.JsonFormat(pattern="yyyy-MM-dd HH:mm:ss") private LocalDateTime endTime;
    private String occupyType;
    private LocalDateTime actualStartTime;
    private LocalDateTime releasedAt;
    private String operator;
    private String status;
    private Boolean conflict;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
