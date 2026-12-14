package com.aeromes.order.control;

import com.aeromes.api.dto.*;
import com.aeromes.api.feign.MaterialFeign;
import com.aeromes.common.exception.*;
import com.aeromes.common.result.Result;
import com.aeromes.order.domain.*;
import com.aeromes.order.mapper.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.List;

/** 下达持久化命令：本地保存不可变请求，跨服务幂等预留，最后完成本地状态。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WorkOrderReleaseService {
    private final WorkOrderMapper orderMapper;
    private final WorkOrderReleaseMapper releaseMapper;
    private final WorkOrderSnapshotService snapshotService;
    private final CraftRouteMapper routeMapper;
    private final MaterialFeign materialFeign;
    private final ObjectMapper json;
    private final PlatformTransactionManager transactionManager;

    public void releaseWorkOrder(String woNo) {
        String payload = new TransactionTemplate(transactionManager).execute(tx -> {
            WorkOrder order = orderMapper.lockByWoNo(woNo);
            if (order == null) throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
            if ("已下达".equals(order.getStatus())) return null;
            if (!"待下达".equals(order.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅待下达工单可以下达");
            String existing = releaseMapper.payload(woNo);
            if (existing != null) return existing;
            CraftRoute route = routeMapper.selectOne(new LambdaQueryWrapper<CraftRoute>().eq(CraftRoute::getRouteCode, order.getRouteCode()));
            if (route == null || !"已生效".equals(route.getStatus())) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "路线已失效，不能下达");
            List<BomItem> bom = snapshotService.getBom(order);
            WoBaseDTO request = new WoBaseDTO();
            request.setWoNo(woNo);
            request.setPartNo(order.getPartNo());
            request.setPlanQty(order.getPlanQty());
            request.setRouteCode(order.getRouteCode());
            request.setWorkshop(order.getWorkshop());
            request.setBomItems(bom.stream().map(item -> {
                DemandExpandDTO row = new DemandExpandDTO();
                row.setMaterialCode(item.getMaterialCode());
                row.setMaterialName(item.getMaterialName());
                row.setPerQty(item.getPerQty());
                row.setLossRate(item.getLossRate());
                row.setUnit(item.getUnit());
                return row;
            }).toList());
            try {
                String saved = json.writeValueAsString(request);
                releaseMapper.create(woNo, saved);
                return saved;
            } catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException(ex); }
        });
        if (payload == null) return;
        WoBaseDTO request;
        try { request = json.readValue(payload, WoBaseDTO.class); }
        catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException(ex); }
        Result<Boolean> response = new TransactionTemplate(transactionManager).execute(tx -> {
            WorkOrder order = orderMapper.lockByWoNo(woNo);
            if ("已下达".equals(order.getStatus())) return Result.ok(true);
            if (!"待下达".equals(order.getStatus()) || releaseMapper.payload(woNo) == null) {
                throw new BizException(ErrorCode.STATE_ILLEGAL, "下达请求已被处理，请刷新工单");
            }
            Result<Boolean> reserved = materialFeign.reserveDemand(request);
            // 明确的库存不足响应表示物料事务已整单回滚，可安全撤销本地命令。
            // 超时与连接中断的结果未知，保留命令，由后续幂等重试恢复。
            if (reserved != null && reserved.getCode() == ErrorCode.STOCK_NOT_ENOUGH.getCode()) {
                releaseMapper.cancelUnreserved(woNo);
                order.setStatus("拟制");
                orderMapper.updateById(order);
                return reserved;
            }
            if (reserved == null || !reserved.isSuccess() || !Boolean.TRUE.equals(reserved.getData())) {
                throw new BizException(ErrorCode.REMOTE_CALL_FAILED, "库存预留结果待确认；下达命令已保存，可重试");
            }
            if (!"已下达".equals(order.getStatus())) {
                order.release();
                orderMapper.updateById(order);
            }
            releaseMapper.complete(woNo);
            return reserved;
        });
        if (response != null && !response.isSuccess()) throw new BizException(ErrorCode.STOCK_NOT_ENOUGH, "库存不足，工单已退回拟制，请重新展开需求");
    }

    @Scheduled(fixedDelayString = "${aero.release.retry-delay-ms:30000}", initialDelay = 30000)
    public void retryPending() {
        for (String woNo : releaseMapper.pending()) {
            try { releaseWorkOrder(woNo); }
            catch (Exception ex) { log.warn("工单 {} 下达待恢复：{}", woNo, ex.getMessage()); }
        }
    }
}
