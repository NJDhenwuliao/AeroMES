package com.aeromes.material.dto;
import com.aeromes.material.domain.MaterialIssueLine;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;
import java.time.LocalDate;
import java.util.List;
import java.math.BigDecimal;
@Data
public class IssueCreateRequest {
    @NotBlank(message = "工单号不能为空") @Size(max = 40) private String woNo;
    @Min(1) private Integer opSeq;
    @NotBlank(message = "领料人不能为空") @Size(max = 40) private String issuer;
    @Size(max = 40) private String team;
    @NotNull(message = "领料日期不能为空") private LocalDate issueDate;
    @NotBlank(message = "仓库不能为空") @Size(max = 40) private String warehouseCode;
    @NotEmpty(message = "至少填写一行领料明细") @Size(max = 200) @Valid private List<@NotNull Line> lines;

    public List<MaterialIssueLine> toLines() { return lines.stream().map(Line::toEntity).toList(); }

    @Data
    public static class Line {
        @NotBlank @Size(max = 40) private String materialCode;
        @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 8, fraction = 4) private BigDecimal applyQty;
        public MaterialIssueLine toEntity() {
            MaterialIssueLine line = new MaterialIssueLine();
            line.setMaterialCode(materialCode);
            line.setApplyQty(applyQty);
            return line;
        }
    }
}
