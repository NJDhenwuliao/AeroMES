package com.aeromes.api.dto;

import lombok.Data;

import java.io.Serializable;

/** 延期预警扫描结果 —— board 服务扫描后返回给调用方 */
@Data
public class AlertScanDTO implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 扫描工单数 */
    private Integer scannedCount;

    /** 新增预警数 */
    private Integer newAlertCount;

    /** 升级预警数 */
    private Integer upgradedCount;

    /** 自动关闭数 */
    private Integer closedCount;

    /** 扫描时刻 */
    private String scanTime;
}
