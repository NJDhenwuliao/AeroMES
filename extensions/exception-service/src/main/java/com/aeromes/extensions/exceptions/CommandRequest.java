package com.aeromes.extensions.exceptions;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record CommandRequest(@NotBlank @Size(max=100)String deviceId,@NotNull OffsetDateTime capturedAt,
    @NotNull @PositiveOrZero Long observedRevision,@NotNull @Valid Payload payload,boolean priorSubmission){
    public record Payload(@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,60}")String woNo,@NotNull @Positive Integer opSeq,
        @NotBlank @Size(max=40)String empNo,@NotNull @Positive Integer reportQty,@NotNull @PositiveOrZero Integer ngQty,
        @NotNull @DecimalMin("0") @DecimalMax("12") @Digits(integer=2,fraction=2)BigDecimal prepHours,
        @NotNull @DecimalMin("0") @DecimalMax("12") @Digits(integer=2,fraction=2)BigDecimal runHours,
        @Size(max=20)String disposition,@Size(max=120)String defectItem){}
}
