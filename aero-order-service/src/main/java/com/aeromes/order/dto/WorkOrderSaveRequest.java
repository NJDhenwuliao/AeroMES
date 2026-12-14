package com.aeromes.order.dto;
import com.aeromes.order.domain.WorkOrder;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.beans.BeanUtils;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class WorkOrderSaveRequest {
    @NotBlank @Size(max = 32) private String partNo;
    @NotNull @Min(1) private Integer planQty;
    @NotNull private LocalDate planStartDate;
    @NotNull private LocalDate planEndDate;
    @NotBlank @Size(max = 40) private String workshop;
    @Size(max = 60) private String productionLine;
    @Size(max = 40) private String sourceOrderNo;
    @Size(max = 40) private String routeCode;
    @Size(max = 12) private String priority;
    @Size(max = 300) private String remark;
    public WorkOrder toEntity() {
        WorkOrder entity = new WorkOrder();
        BeanUtils.copyProperties(this, entity);
        return entity;
    }
}
