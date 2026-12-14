package com.aeromes.order.dto;
import com.aeromes.order.domain.Part;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.beans.BeanUtils;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class PartSaveRequest {
    private String partNo;
    @NotBlank @Size(max = 120) private String partName;
    @NotBlank @Size(max = 40) private String drawingNo;
    @NotBlank @Size(max = 80) private String material;
    @NotBlank @Size(max = 40) private String categoryCode;
    @Size(max = 20) private String versionNo;
    @Size(max = 80) private String blankSpec;
    @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 6, fraction = 4) private BigDecimal quotaKg;
    @NotNull @DecimalMin("0") @Digits(integer = 6, fraction = 4) private BigDecimal netWeightKg;
    @DecimalMin("0") @DecimalMax("1") @Digits(integer = 1, fraction = 4) private BigDecimal lossRate;
    @Size(max = 60) private String craftType;
    @Size(max = 40) private String aircraftType;
    @Size(max = 40) private String routeCode;
    private boolean revise;
    public Part toEntity() {
        Part entity = new Part();
        BeanUtils.copyProperties(this, entity);
        return entity;
    }
}
