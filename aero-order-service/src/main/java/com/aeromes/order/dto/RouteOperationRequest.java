package com.aeromes.order.dto;
import com.aeromes.order.domain.RouteOperation;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.beans.BeanUtils;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class RouteOperationRequest {
    @NotNull @Min(1) private Integer opSeq;
    @Size(max = 30) private String opCode;
    @NotBlank @Size(max = 80) private String opName;
    @NotBlank @Size(max = 40) private String workCenter;
    @NotBlank @Size(max = 80) private String equipmentType;
    @Size(max = 80) private String mainEquipment;
    @Size(max = 80) private String mainTooling;
    @NotNull @DecimalMin(value = "0", inclusive = false) @Digits(integer = 5, fraction = 3) private BigDecimal stdHours;
    @NotBlank @Size(max = 10) private String hourUnit;
    @NotBlank @Size(max = 60) private String inspectMethod;
    private Boolean keyOp;
    private Boolean tempRecord;
    @Size(max = 200) private String remark;
    public RouteOperation toEntity() {
        RouteOperation entity = new RouteOperation();
        BeanUtils.copyProperties(this, entity);
        return entity;
    }
}
