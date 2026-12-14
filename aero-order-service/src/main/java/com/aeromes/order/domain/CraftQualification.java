package com.aeromes.order.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.time.LocalDate;

@Data
@TableName("craft_qualification")
public class CraftQualification {
    @TableId(type = IdType.AUTO) private Long id;
    private String routeCode;
    private String evaluator;
    private String result;
    private LocalDate evalDate;
    private Integer deleted;
    /** 对应 UML：U4 工艺评定记录.登记评定()。 */
    public void recordEvaluation(String evaluator, String result) { this.evaluator = evaluator; this.result = result; this.evalDate = LocalDate.now(); }
}
