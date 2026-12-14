package com.aeromes.api.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;

/** 物料需求明细 —— 对应 UML 实体「物料需求明细」，字段与 material_demand 表一致 */
@Data
public class DemandExpandDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    private String woNo;
    private String materialCode;
    private String materialName;

    /** 单位用量 */
    private BigDecimal perQty;

    /** 损耗率 */
    private BigDecimal lossRate;

    /** 需求量 = perQty × planQty × (1 + lossRate) */
    private BigDecimal demandQty;

    /** 现有库存 */
    private BigDecimal onHandQty;

    /** 可用余量 = onHandQty − lockedQty */
    private BigDecimal availQty;

    /** 齐套标记：齐套 / 偏低 / 缺口 */
    private String kitFlag;

    private String unit;
}
