package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@TableName("part_category")
public class PartCategory {
    @TableId private Long id;
    private String categoryCode;
    private String categoryName;
    private Long parentId;
    private Integer sortNo;
    private Integer partCount;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
