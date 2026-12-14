package com.aeromes.order.dto;
import com.aeromes.order.domain.CraftRoute;
import jakarta.validation.constraints.*;
import lombok.Data;
import org.springframework.beans.BeanUtils;
import java.math.BigDecimal;
import java.time.LocalDate;

@Data
public class RouteSaveRequest {
    @Size(max = 40) private String routeCode;
    @NotBlank @Size(max = 120) private String routeName;
    @NotBlank @Size(max = 40) private String partCategoryCode;
    @Size(max = 32) private String partNo;
    @Size(max = 20) private String versionNo;
    public CraftRoute toEntity() {
        CraftRoute entity = new CraftRoute();
        BeanUtils.copyProperties(this, entity);
        return entity;
    }
}
