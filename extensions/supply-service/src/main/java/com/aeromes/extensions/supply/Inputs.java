package com.aeromes.extensions.supply;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
public final class Inputs{
 public record Material(@NotNull UUID requestId,@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,40}")String code,@NotBlank @Size(max=120)String name,@NotBlank @Pattern(regexp="kg|件|m")String unit){}
 public record Requirement(@NotNull UUID requestId,@NotBlank @Pattern(regexp="[A-Za-z0-9_-]{1,60}")String woNo,@NotBlank @Size(max=40)String materialCode,@NotBlank @Size(max=40)String warehouseCode,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=14,fraction=4)BigDecimal quantity,@NotBlank @Size(max=500)String reason){}
 public record Action(@NotNull UUID requestId,@PositiveOrZero long version,@NotBlank @Size(max=500)String reason){}
 public record Plan(@NotNull UUID requestId,@NotBlank @Size(max=40)String warehouseCode,@NotBlank @Size(max=100)String supplier,@NotNull LocalDate expectedDate,@NotEmpty @Size(max=20)List<@NotNull @Valid PlanLine> lines){}
 public record PlanLine(@NotBlank @Size(max=40)String materialCode,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=14,fraction=4)BigDecimal quantity){}
 public record Receipt(@NotNull UUID requestId,@PositiveOrZero long version,@NotEmpty @Size(max=20)List<@NotNull @Valid ReceiptLine> lines){}
 public record ReceiptLine(@NotNull UUID planLineId,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=14,fraction=4)BigDecimal quantity,@NotBlank @Size(max=60)String supplierLot,@NotBlank @Size(max=40)String location,LocalDate expiresOn){}
 public record Inspect(@NotNull UUID requestId,@PositiveOrZero long version,@NotNull @DecimalMin("0") @Digits(integer=14,fraction=4)BigDecimal passQty,@NotNull @DecimalMin("0") @Digits(integer=14,fraction=4)BigDecimal failQty,@NotBlank @Size(max=500)String reason){}
 public record Reserve(@NotNull UUID requestId,@NotNull UUID requirementId,@PositiveOrZero long version,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=14,fraction=4)BigDecimal quantity,boolean allowPartial,@NotBlank @Pattern(regexp="HELD|COMMITTED")String kind,@Min(1) @Max(3600)Integer ttlSeconds){}
 public record Issue(@NotNull UUID requestId,@PositiveOrZero long version,@NotEmpty @Size(max=50)List<@NotNull @Valid IssueLine> lines){}
 public record IssueLine(@NotNull UUID reservationLineId,@NotNull @DecimalMin(value="0",inclusive=false) @Digits(integer=14,fraction=4)BigDecimal quantity){}
}
