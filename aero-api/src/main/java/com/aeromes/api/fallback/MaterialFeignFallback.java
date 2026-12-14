package com.aeromes.api.fallback;

import com.aeromes.api.dto.DemandExpandDTO;
import com.aeromes.api.dto.IssueStockDTO;
import com.aeromes.api.dto.OperationDoneDTO;
import com.aeromes.api.dto.StockCheckDTO;
import com.aeromes.api.dto.WoBaseDTO;
import com.aeromes.api.feign.MaterialFeign;
import com.aeromes.common.exception.BizException;
import com.aeromes.common.exception.ErrorCode;
import com.aeromes.common.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

/**
 * 物料服务降级工厂。
 * <p>
 * 采用 {@link FallbackFactory} 而非 {@code fallback}，是为了拿到触发降级的原始异常并打日志，
 * 便于定位是「服务没注册」还是「服务超时」。
 * <p>
 * 策略：查询类降级返回空集合，命令类（扣库存）**必须抛业务异常**，
 * 绝不允许静默成功 —— 否则会出现「工序完工了但库存没扣」的脏数据。
 */
@Slf4j
@Component
public class MaterialFeignFallback implements FallbackFactory<MaterialFeign> {

    @Override
    public MaterialFeign create(Throwable cause) {
        log.error("[Feign降级] aero-material-service 调用失败", cause);
        final String reason = cause == null ? "未知" : cause.getClass().getSimpleName();

        return new MaterialFeign() {
            @Override public Result<java.util.Map<String,Object>> source() {return Result.fail(ErrorCode.REMOTE_CALL_FAILED);}
            @Override public Result<Boolean> feedingReady(String woNo) { return Result.fail(com.aeromes.common.exception.ErrorCode.REMOTE_CALL_FAILED); }

            @Override
            public Result<Boolean> reserveDemand(WoBaseDTO request) {
                return Result.fail(ErrorCode.REMOTE_CALL_FAILED, "物料服务不可用，库存未预留");
            }

            @Override
            public Result<List<DemandExpandDTO>> expandDemand(WoBaseDTO req) {
                log.warn("[降级] 物料需求展开返回空列表，woNo={}, reason={}",
                        req == null ? null : req.getWoNo(), reason);
                return Result.fail(ErrorCode.REMOTE_CALL_FAILED, "物料服务不可用，需求未展开");
            }

            @Override
            public Result<List<StockCheckDTO>> checkStock(List<StockCheckDTO> items) {
                log.warn("[降级] 库存校验返回空列表，reason={}", reason);
                return Result.fail(ErrorCode.REMOTE_CALL_FAILED, "物料服务不可用，库存未校验");
            }

            @Override
            public Result<BigDecimal> queryKitRate(String woNo) {
                log.warn("[降级] 齐套率查询返回 null，woNo={}", woNo);
                return Result.fail(ErrorCode.REMOTE_CALL_FAILED, "物料服务不可用，无法检查齐套率");
            }
        };
    }
}
