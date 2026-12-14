package com.aeromes.material.dto;
import jakarta.validation.Valid;
import com.aeromes.material.dto.IssueCreateRequest.Line;
import jakarta.validation.constraints.*;
import lombok.Data;
import java.util.List;

@Data
public class IssueQuantityRequest {
    @NotEmpty @Size(max = 200) @Valid private List<@NotNull Line> lines;
}
