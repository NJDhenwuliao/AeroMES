package com.aeromes.labor.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("punch_record")
public class PunchRecord {
    public void enterTime(String type,LocalDateTime time) { com.aeromes.common.util.Rules.require(java.util.List.of("开工","完工").contains(type),"打卡类型无效"); punchType=type;punchTime=time; }
    @TableId(type = IdType.AUTO) private Long id;
    private String laborNo;
    private String punchType;
    private LocalDateTime punchTime;
    private String punchPoint;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
