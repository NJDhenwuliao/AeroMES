package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.aeromes.common.exception.BizException;
import com.aeromes.common.exception.ErrorCode;
import lombok.Data;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@TableName("part_drawing")
public class PartDrawing {
    @TableId(type = IdType.AUTO) private Long id;
    private String drawingCode;
    private Long partId;
    private String projectName;
    private LocalDate effectiveDate;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;

    public boolean validateUniqueness(boolean exists) {
        if (exists) throw new BizException(ErrorCode.CONFLICT, "图号编码已存在：" + drawingCode);
        return true;
    }
}
