package com.aeromes.order.dto;

import com.aeromes.order.domain.BomItem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.beans.BeanUtils;
import java.math.BigDecimal;
import java.util.List;

@Data
public class BomSaveRequest {
    @NotEmpty @Size(max = 200) @Valid
    private List<@NotNull Line> lines;

    @Data
    public static class Line {
        @NotBlank @Size(max = 40) private String materialCode;
        @NotBlank @Size(max = 120) private String materialName;
        @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 8, fraction = 4) private BigDecimal perQty;
        @NotBlank @Size(max = 10) private String unit;
        @NotNull @DecimalMin("0") @DecimalMax("1") @Digits(integer = 1, fraction = 4) private BigDecimal lossRate;
        @Size(max = 20) private String materialType;
        @Min(0) private Integer leadTimeDays;

        public BomItem toEntity() {
            BomItem item = new BomItem();
            BeanUtils.copyProperties(this, item);
            return item;
        }
    }
}
