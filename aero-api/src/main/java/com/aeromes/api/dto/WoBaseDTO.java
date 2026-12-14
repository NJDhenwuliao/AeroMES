package com.aeromes.api.dto;

import lombok.Data;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;

/** 物料需求展开请求 —— 对应 UML 中「创建生产工单」控制类使用的参数对象 */
@Data
public class WoBaseDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 工单号 */
    private String woNo;

    /** 零件编码 */
    private String partNo;

    /** 计划数量 */
    private Integer planQty;

    /** 工艺路线编码 */
    private String routeCode;

    /** 车间 */
    private String workshop;

    /** 是否仅试算不落库（预览用） */
    private Boolean preview = Boolean.FALSE;

    /** 保留扩展位 */
    private BigDecimal extra;

    private List<DemandExpandDTO> bomItems;
}
