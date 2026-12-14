package com.aeromes.material.control;

import com.aeromes.api.dto.*;
import com.aeromes.common.exception.*;
import com.aeromes.material.domain.*;
import com.aeromes.material.mapper.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import java.math.*;
import java.util.*;

/** UC02 物料需求展开和工单预留。只访问 material_db。 */
@Service
@RequiredArgsConstructor
public class MaterialDemandAppService {
    private final MaterialDemandMapper demandMapper;
    private final FeedingListMapper feedingMapper;
    private final InventoryItemMapper inventoryMapper;
    private final StockReservationMapper reservationMapper;
    private final MaterialShortageMapper shortageMapper;

    @Transactional
    public List<DemandExpandDTO> expandMaterialDemand(WoBaseDTO request) {
        validate(request);
        if (Boolean.TRUE.equals(request.getPreview())) return calculate(request);
        reservationMapper.lockWorkOrder(request.getWoNo());
        if (reservationMapper.selectCount(new LambdaQueryWrapper<StockReservation>().eq(StockReservation::getWoNo, request.getWoNo())) > 0) {
            throw new BizException(ErrorCode.STATE_ILLEGAL, "需求已锁定，不得重算");
        }
        List<DemandExpandDTO> result = calculate(request);
        demandMapper.deleteDraftDemand(request.getWoNo());
        feedingMapper.deleteDraftFeeding(request.getWoNo());
        shortageMapper.clear(request.getWoNo());
        for (DemandExpandDTO row : result) {
            MaterialDemand demand = new MaterialDemand();
            demand.setWoNo(request.getWoNo()); demand.setMaterialCode(row.getMaterialCode());
            demand.setPerQty(row.getPerQty()); demand.setLossRate(row.getLossRate()); demand.setDemandQty(row.getDemandQty());
            demand.setOnHandQty(row.getOnHandQty()); demand.setAvailQty(row.getAvailQty()); demand.setKitFlag(row.getKitFlag());
            demandMapper.insert(demand);
            FeedingList feeding = new FeedingList();
            feeding.expandByWorkOrder(request.getWoNo(), row.getMaterialCode(), row.getDemandQty());
            feedingMapper.insert(feeding);
            shortageMapper.refresh(request.getWoNo(), row.getMaterialCode(), row.getDemandQty(), row.getAvailQty());
        }
        return result;
    }

    private void validate(WoBaseDTO request) {
        if (request == null || !StringUtils.hasText(request.getWoNo()) || request.getPlanQty() == null || request.getPlanQty() <= 0
                || request.getBomItems() == null || request.getBomItems().isEmpty() || request.getBomItems().size() > 200) {
            throw new BizException(ErrorCode.PARAM_INVALID, "工单号、正数计划数量和不超过 200 行的 BOM 必须提供");
        }
        Set<String> codes = new HashSet<>();
        for (DemandExpandDTO item : request.getBomItems()) {
            if (item == null || !StringUtils.hasText(item.getMaterialCode()) || !codes.add(item.getMaterialCode()) || item.getPerQty() == null
                    || item.getPerQty().signum() <= 0 || item.getLossRate() != null
                    && (item.getLossRate().signum() < 0 || item.getLossRate().compareTo(BigDecimal.ONE) > 0)) {
                throw new BizException(ErrorCode.PARAM_INVALID, "BOM 存在重复物料或不合法用量");
            }
        }
    }

    private List<DemandExpandDTO> calculate(WoBaseDTO request) {
        List<DemandExpandDTO> result = new ArrayList<>();
        for (DemandExpandDTO item : request.getBomItems()) {
            DemandExpandDTO row = new DemandExpandDTO();
            row.setWoNo(request.getWoNo()); row.setMaterialCode(item.getMaterialCode()); row.setMaterialName(item.getMaterialName());
            row.setPerQty(item.getPerQty()); row.setLossRate(item.getLossRate() == null ? BigDecimal.ZERO : item.getLossRate()); row.setUnit(item.getUnit());
            row.setDemandQty(row.getPerQty().multiply(BigDecimal.valueOf(request.getPlanQty()))
                    .multiply(BigDecimal.ONE.add(row.getLossRate())).setScale(4, RoundingMode.HALF_UP));
            if (row.getDemandQty().compareTo(new BigDecimal("99999999.9999")) > 0 || row.getDemandQty().signum() <= 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "展开需求超出数量精度范围，请调整计划数量或 BOM 用量");
            }
            List<InventoryItem> stocks = inventoryMapper.selectList(new LambdaQueryWrapper<InventoryItem>().eq(InventoryItem::getMaterialCode, row.getMaterialCode()));
            BigDecimal onHand = stocks.stream().map(InventoryItem::getOnHandQty).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal available = stocks.stream().map(InventoryItem::checkAvailable).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal safety = stocks.stream().map(s -> s.getSafetyStock() == null ? BigDecimal.ZERO : s.getSafetyStock()).reduce(BigDecimal.ZERO, BigDecimal::add);
            row.setOnHandQty(onHand); row.setAvailQty(available);
            row.setKitFlag(available.compareTo(row.getDemandQty()) < 0 ? "缺口" : available.subtract(row.getDemandQty()).compareTo(safety) < 0 ? "偏低" : "齐套");
            result.add(row);
        }
        return result;
    }

    public List<MaterialDemand> listDemand(String woNo) {
        return demandMapper.selectList(new LambdaQueryWrapper<MaterialDemand>().eq(MaterialDemand::getWoNo, woNo).orderByAsc(MaterialDemand::getMaterialCode));
    }

    public List<FeedingList> listFeedingList(String woNo) {
        return feedingMapper.selectList(new LambdaQueryWrapper<FeedingList>().eq(FeedingList::getWoNo, woNo).orderByAsc(FeedingList::getMaterialCode));
    }

    public List<Map<String, Object>> listShortage(String woNo) { return shortageMapper.list(woNo); }

    public BigDecimal queryKitRate(String woNo) {
        List<MaterialDemand> demands = listDemand(woNo);
        if (demands.isEmpty()) return BigDecimal.ZERO;
        long ready = 0;
        for (MaterialDemand demand : demands) {
            BigDecimal own = reservationMapper.selectList(new LambdaQueryWrapper<StockReservation>()
                    .eq(StockReservation::getWoNo, woNo).eq(StockReservation::getMaterialCode, demand.getMaterialCode()))
                    .stream().map(StockReservation::getReservedQty).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal available = inventoryMapper.selectList(new LambdaQueryWrapper<InventoryItem>().eq(InventoryItem::getMaterialCode, demand.getMaterialCode()))
                    .stream().map(InventoryItem::checkAvailable).reduce(BigDecimal.ZERO, BigDecimal::add).add(own);
            if (available.compareTo(demand.getDemandQty()) >= 0) ready++;
        }
        return BigDecimal.valueOf(ready * 100).divide(BigDecimal.valueOf(demands.size()), 2, RoundingMode.HALF_UP);
    }

    @Transactional
    public boolean reserveDemand(WoBaseDTO request) {
        validate(request);
        reservationMapper.lockWorkOrder(request.getWoNo());
        List<StockReservation> existing = reservationMapper.selectList(new LambdaQueryWrapper<StockReservation>().eq(StockReservation::getWoNo, request.getWoNo()));
        List<MaterialDemand> demands = listDemand(request.getWoNo());
        if (demands.isEmpty()) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "请先展开物料需求");
        List<DemandExpandDTO> expected = calculate(request);
        if (expected.size() != demands.size() || demands.stream().anyMatch(d -> expected.stream().noneMatch(e ->
                Objects.equals(e.getMaterialCode(), d.getMaterialCode()) && e.getDemandQty().compareTo(d.getDemandQty()) == 0))) {
            throw new BizException(ErrorCode.CONFLICT, "BOM 已变化，请在下达前重新展开需求");
        }
        if (!existing.isEmpty()) {
            for (MaterialDemand demand : demands) {
                BigDecimal reserved = existing.stream().filter(r -> Objects.equals(r.getMaterialCode(), demand.getMaterialCode()))
                        .map(StockReservation::getReservedQty).reduce(BigDecimal.ZERO, BigDecimal::add);
                if (reserved.compareTo(demand.getDemandQty()) != 0) throw new BizException(ErrorCode.CONFLICT, "预留记录与需求不一致");
            }
            return true;
        }
        demands.sort(Comparator.comparing(MaterialDemand::getMaterialCode));
        for (MaterialDemand demand : demands) {
            BigDecimal remaining = demand.getDemandQty();
            for (InventoryItem stock : inventoryMapper.lockMaterial(demand.getMaterialCode())) {
                BigDecimal quantity = stock.checkAvailable().max(BigDecimal.ZERO).min(remaining);
                if (quantity.signum() == 0) continue;
                stock.setLockedQty((stock.getLockedQty() == null ? BigDecimal.ZERO : stock.getLockedQty()).add(quantity));
                inventoryMapper.updateById(stock);
                StockReservation reservation = new StockReservation();
                reservation.setWoNo(request.getWoNo()); reservation.setMaterialCode(stock.getMaterialCode()); reservation.setWarehouseCode(stock.getWarehouseCode());
                reservation.setReservedQty(quantity); reservation.setRemainingQty(quantity); reservationMapper.insert(reservation);
                remaining = remaining.subtract(quantity);
                if (remaining.signum() == 0) break;
            }
            if (remaining.signum() > 0) throw new BizException(ErrorCode.STOCK_NOT_ENOUGH, "库存预留不足：" + demand.getMaterialCode());
        }
        return true;
    }
}
