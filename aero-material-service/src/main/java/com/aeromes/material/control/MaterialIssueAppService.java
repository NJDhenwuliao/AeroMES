package com.aeromes.material.control;

import com.aeromes.api.dto.*;
import com.aeromes.api.feign.OrderFeign;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.exception.*;
import com.aeromes.common.result.*;
import com.aeromes.common.util.SeqGenerator;
import com.aeromes.material.domain.*;
import com.aeromes.material.dto.IssueCreateRequest;
import com.aeromes.material.mapper.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/** 对应 UML：U3 领料单控制器；C-07 applyIssue、C-08 confirmIssue。 */
@Service
@RequiredArgsConstructor
public class MaterialIssueAppService {
    private final MaterialIssueMapper issueMapper;
    private final MaterialIssueLineMapper lineMapper;
    private final InventoryItemMapper inventoryMapper;
    private final FeedingListMapper feedingMapper;
    private final StockReservationMapper reservationMapper;
    private final StockTransactionMapper transactionMapper;
    private final ReplenishAlertMapper alertMapper;
    private final MaterialDemandAppService demandAppService;
    private final OrderFeign orderFeign;
    private final SeqGenerator seqGenerator;

    public PageResult<MaterialIssue> pageIssue(long page, long size, String keyword, String status, String warehouseCode) {
        LambdaQueryWrapper<MaterialIssue> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) query.and(w -> w.like(MaterialIssue::getIssueNo, keyword).or().like(MaterialIssue::getWoNo, keyword));
        if (StringUtils.hasText(status)) query.eq(MaterialIssue::getStatus, status);
        if (StringUtils.hasText(warehouseCode)) query.eq(MaterialIssue::getWarehouseCode, warehouseCode);
        query.orderByDesc(MaterialIssue::getId);
        return PageResult.of(issueMapper.selectPage(new Page<>(Math.max(1, page), Math.min(200, Math.max(1, size))), query));
    }

    public MaterialIssue getIssue(String issueNo) {
        MaterialIssue issue = issueMapper.selectOne(new LambdaQueryWrapper<MaterialIssue>().eq(MaterialIssue::getIssueNo, issueNo));
        if (issue == null) throw new BizException(ErrorCode.NOT_FOUND, "领料单不存在：" + issueNo);
        return issue;
    }

    public List<MaterialIssueLine> listIssueLine(String issueNo) {
        getIssue(issueNo);
        return lineMapper.selectList(new LambdaQueryWrapper<MaterialIssueLine>().eq(MaterialIssueLine::getIssueNo, issueNo).orderByAsc(MaterialIssueLine::getLineNo));
    }

    /** 对应 UML：U3 领料单控制器.生成领料单()。 */
    @Transactional
    public MaterialIssue applyIssue(IssueCreateRequest request) {
        List<MaterialIssueLine> requestedLines = request.toLines();
        Result<WorkOrderView> response = orderFeign.getWorkOrder(request.getWoNo());
        if (response == null || !response.isSuccess() || response.getData() == null) throw new BizException(ErrorCode.REMOTE_CALL_FAILED, "无法校验关联工单");
        if (!List.of("已下达", "投产中", "暂停").contains(response.getData().getStatus())) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "只能为已下达的有效工单领料");
        reservationMapper.lockWorkOrder(request.getWoNo());
        List<FeedingList> feeding = demandAppService.listFeedingList(request.getWoNo());
        if (feeding.isEmpty()) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "工单尚未展开物料需求");
        Set<String> codes = new HashSet<>();
        if (requestedLines.size() > 200) throw new BizException(ErrorCode.PARAM_INVALID, "领料明细不能超过 200 行");
        for (MaterialIssueLine line : requestedLines) {
            if (!StringUtils.hasText(line.getMaterialCode()) || !codes.add(line.getMaterialCode()) || line.getApplyQty() == null || line.getApplyQty().signum() <= 0) {
                throw new BizException(ErrorCode.PARAM_INVALID, "明细物料不可重复，申请数量必须大于零");
            }
            FeedingList quota = feeding.stream().filter(f -> Objects.equals(f.getMaterialCode(), line.getMaterialCode())).findFirst()
                    .orElseThrow(() -> new BizException(ErrorCode.BIZ_RULE_BLOCKED, "物料不在工单投料清单中：" + line.getMaterialCode()));
            BigDecimal alreadyApplied = BigDecimal.ZERO;
            List<MaterialIssue> activeIssues = issueMapper.selectList(new LambdaQueryWrapper<MaterialIssue>()
                    .eq(MaterialIssue::getWoNo, request.getWoNo()).ne(MaterialIssue::getStatus, "已驳回"));
            for (MaterialIssue issue : activeIssues) {
                alreadyApplied = alreadyApplied.add(lineMapper.selectList(new LambdaQueryWrapper<MaterialIssueLine>()
                        .eq(MaterialIssueLine::getIssueNo, issue.getIssueNo()).eq(MaterialIssueLine::getMaterialCode, line.getMaterialCode()))
                        .stream().map(MaterialIssueLine::getApplyQty).reduce(BigDecimal.ZERO, BigDecimal::add));
            }
            if (alreadyApplied.add(line.getApplyQty()).compareTo(quota.getQuotaQty()) > 0) throw new BizException(ErrorCode.QTY_OVERFLOW, "累计申请超出工单定额：" + line.getMaterialCode());
            InventoryItem stock = getInventory(line.getMaterialCode(), request.getWarehouseCode());
            line.setAvailableQty(availableForWorkOrder(stock, request.getWoNo()));
            line.calculateQuota(quota.getQuotaQty(), alreadyApplied);
            line.changeQuantity(line.getApplyQty());
            line.setCheckResult(checkResult(line.getAvailableQty(), line.getApplyQty(), stock.getSafetyStock()));
        }
        MaterialIssue issue = new MaterialIssue();
        do { issue.setIssueNo(seqGenerator.next("ISS")); }
        while (issueMapper.selectCount(new LambdaQueryWrapper<MaterialIssue>().eq(MaterialIssue::getIssueNo, issue.getIssueNo())) > 0);
        issue.setWoNo(request.getWoNo()); issue.setOpSeq(request.getOpSeq());
        issue.setIssuer(request.getIssuer()); issue.setTeam(request.getTeam()); issue.setIssueDate(request.getIssueDate());
        issue.setWarehouseCode(request.getWarehouseCode()); issue.setStatus("新建");
        issueMapper.insert(issue);
        int lineNo = 1;
        for (MaterialIssueLine line : requestedLines) {
            line.setId(null); line.setIssueNo(issue.getIssueNo()); line.setLineNo(lineNo++); line.setIssuedQty(BigDecimal.ZERO); line.setDeleted(0);
            line.setCreatedAt(null); line.setUpdatedAt(null);
            lineMapper.insert(line);
        }
        return issue;
    }

    @Transactional
    public void submitIssue(String issueNo) {
        MaterialIssue issue = lockIssue(issueNo);
        if (listIssueLine(issueNo).isEmpty()) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "领料明细不能为空");
        issue.submit(); issueMapper.updateById(issue);
    }

    @Transactional
    public void approveIssue(String issueNo) {
        MaterialIssue issue = lockIssue(issueNo);
        for (MaterialIssueLine line : listIssueLine(issueNo).stream().sorted(Comparator.comparing(MaterialIssueLine::getMaterialCode)).toList()) {
            InventoryItem stock = inventoryMapper.lockStock(line.getMaterialCode(), issue.getWarehouseCode());
            if (stock == null || availableForWorkOrder(stock, issue.getWoNo()).compareTo(line.getApplyQty()) < 0) throw new BizException(ErrorCode.STOCK_NOT_ENOUGH, "库存不足：" + line.getMaterialCode());
        }
        issue.approve(); issueMapper.updateById(issue);
    }

    @Transactional
    public void rejectIssue(String issueNo, String reason) {
        if (!StringUtils.hasText(reason)) throw new BizException(ErrorCode.PARAM_INVALID, "驳回原因不能为空");
        MaterialIssue issue = lockIssue(issueNo);
        if (!"已提交".equals(issue.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅已提交领料单可驳回");
        issue.setStatus("已驳回"); issue.setRejectReason(reason); issueMapper.updateById(issue);
    }

    /** 对应 UML：U3 领料单控制器.扫码发料()；C-08，全部明细同事务扣库存。 */
    @Transactional
    public boolean confirmIssue(String issueNo, IssueStockDTO request) {
        MaterialIssue issue = lockIssue(issueNo);
        if ("已发料".equals(issue.getStatus()) || "已关闭".equals(issue.getStatus())) return true;
        if (!"已审批".equals(issue.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅已审批领料单允许发料");
        reservationMapper.lockWorkOrder(issue.getWoNo());
        List<MaterialIssueLine> lines = listIssueLine(issueNo);
        Map<Integer, BigDecimal> targets = new HashMap<>();
        if (request != null && request.getLines() != null && !request.getLines().isEmpty()) {
            if (request.getLines().size() > lines.size()) throw new BizException(ErrorCode.PARAM_INVALID,"发料明细行数过多");
            for (IssueStockDTO.Line requested : request.getLines()) {
                if(requested==null) throw new BizException(ErrorCode.PARAM_INVALID,"发料明细不能为空行");
                MaterialIssueLine approved=lines.stream().filter(l->Objects.equals(l.getLineNo(),requested.getLineNo())).findFirst().orElseThrow(()->new BizException(ErrorCode.PARAM_INVALID,"发料行号不存在"));
                BigDecimal target=requested.getIssuedQty();
                if(target==null || target.signum()<0 || target.scale()>4 || target.compareTo(approved.getApplyQty())>0 || target.compareTo(approved.getIssuedQty())<0 || !Objects.equals(approved.getMaterialCode(),requested.getMaterialCode()) || targets.put(requested.getLineNo(),target)!=null)
                    throw new BizException(ErrorCode.PARAM_INVALID,"累计实发数须介于已发数与审批数之间，物料及行号须匹配");
            }
        } else for(MaterialIssueLine line:lines) targets.put(line.getLineNo(),line.getApplyQty());
        lines.sort(Comparator.comparing(MaterialIssueLine::getMaterialCode));
        for (MaterialIssueLine line : lines) {
            BigDecimal quantity=targets.getOrDefault(line.getLineNo(),line.getIssuedQty()).subtract(line.getIssuedQty());
            if(quantity.signum()==0)continue;
            InventoryItem stock = inventoryMapper.lockStock(line.getMaterialCode(), issue.getWarehouseCode());
            if (stock == null) throw new BizException(ErrorCode.NOT_FOUND, "库存台账不存在");
            StockReservation reservation = reservationMapper.selectOne(new LambdaQueryWrapper<StockReservation>()
                    .eq(StockReservation::getWoNo, issue.getWoNo()).eq(StockReservation::getMaterialCode, line.getMaterialCode())
                    .eq(StockReservation::getWarehouseCode, issue.getWarehouseCode()));

            BigDecimal own = reservation == null ? BigDecimal.ZERO : reservation.getRemainingQty();
            if (stock.checkAvailable().add(own).compareTo(quantity) < 0) throw new BizException(ErrorCode.STOCK_NOT_ENOUGH, "库存不足：" + line.getMaterialCode());
            BigDecimal release = own.min(quantity);
            if (stock.getOnHandQty().compareTo(quantity) < 0 || stock.getLockedQty() == null
                    || stock.getLockedQty().compareTo(release) < 0) {
                throw new BizException(ErrorCode.STOCK_NOT_ENOUGH, "实物库存或锁定台账不足：" + line.getMaterialCode());
            }
            BigDecimal before = stock.getOnHandQty();
            stock.setLockedQty((stock.getLockedQty() == null ? BigDecimal.ZERO : stock.getLockedQty()).subtract(release));
            stock.deductStock(quantity, false); inventoryMapper.updateById(stock);
            if (reservation != null) { reservation.setRemainingQty(own.subtract(release)); reservationMapper.updateById(reservation); }
            line.setIssuedQty(line.getIssuedQty().add(quantity)); line.setAvailableQty(stock.checkAvailable());
            line.setCheckResult(Boolean.TRUE.equals(stock.getBelowSafety()) ? "触预警" : "可发"); lineMapper.updateById(line);
            FeedingList feeding = feedingMapper.selectOne(new LambdaQueryWrapper<FeedingList>().eq(FeedingList::getWoNo, issue.getWoNo()).eq(FeedingList::getMaterialCode, line.getMaterialCode()));
            feeding.setIssuedQty(feeding.getIssuedQty().add(quantity)); feedingMapper.updateById(feeding);
            StockTransaction transaction = new StockTransaction();
            transaction.setMaterialCode(line.getMaterialCode()); transaction.setWarehouseCode(issue.getWarehouseCode()); transaction.setChangeType("发料");
            transaction.setChangeQty(quantity.negate()); transaction.setBeforeQty(before); transaction.setAfterQty(stock.getOnHandQty());
            transaction.setRefNo(issueNo); transaction.setOperator(UserContext.getEmpName()); transaction.setOpTime(LocalDateTime.now()); transactionMapper.insert(transaction);
            if (Boolean.TRUE.equals(stock.getBelowSafety())) {
                ReplenishAlert alert = alertMapper.selectOne(new LambdaQueryWrapper<ReplenishAlert>().eq(ReplenishAlert::getMaterialCode, stock.getMaterialCode())
                        .eq(ReplenishAlert::getWarehouseCode, stock.getWarehouseCode()).eq(ReplenishAlert::getHandled, false).last("LIMIT 1"));
                if (alert == null) { alert = new ReplenishAlert(); alert.setMaterialCode(stock.getMaterialCode()); alert.setWarehouseCode(stock.getWarehouseCode()); alert.setHandled(false); }
                alert.setCurrentQty(stock.checkAvailable()); alert.setSafetyQty(stock.getSafetyStock());
                if (alert.getId() == null) alertMapper.insert(alert); else alertMapper.updateById(alert);
            }
        }
        boolean fullyIssued=lines.stream().allMatch(line->line.getIssuedQty().compareTo(line.getApplyQty())==0);
        issue.setStatus(fullyIssued?"已发料":"已审批"); issueMapper.updateById(issue);
        return true;
    }

    private MaterialIssue lockIssue(String issueNo) {
        MaterialIssue issue = issueMapper.lockByIssueNo(issueNo);
        if (issue == null) throw new BizException(ErrorCode.NOT_FOUND, "领料单不存在：" + issueNo);
        return issue;
    }

    public PageResult<InventoryItem> inventoryPage(long page, long size, String keyword, String warehouseCode) {
        LambdaQueryWrapper<InventoryItem> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) query.and(w -> w.like(InventoryItem::getMaterialCode, keyword).or().like(InventoryItem::getMaterialName, keyword));
        if (StringUtils.hasText(warehouseCode)) query.eq(InventoryItem::getWarehouseCode, warehouseCode);
        query.orderByAsc(InventoryItem::getMaterialCode).orderByAsc(InventoryItem::getWarehouseCode);
        return PageResult.of(inventoryMapper.selectPage(new Page<>(Math.max(1, page), Math.min(200, Math.max(1, size))), query));
    }

    public InventoryItem getInventory(String materialCode, String warehouseCode) {
        InventoryItem stock = inventoryMapper.selectOne(new LambdaQueryWrapper<InventoryItem>().eq(InventoryItem::getMaterialCode, materialCode).eq(InventoryItem::getWarehouseCode, warehouseCode));
        if (stock == null) throw new BizException(ErrorCode.NOT_FOUND, "库存台账不存在：" + materialCode + "/" + warehouseCode);
        return stock;
    }

    public List<StockCheckDTO> checkStock(List<StockCheckDTO> rows) {
        if (rows == null || rows.isEmpty() || rows.size() > 200) throw new BizException(ErrorCode.PARAM_INVALID, "库存校验行数必须在 1 到 200 之间");
        for (StockCheckDTO row : rows) {
            if (row.getApplyQty() == null || row.getApplyQty().signum() <= 0) throw new BizException(ErrorCode.PARAM_INVALID, "申请数量必须大于零");
            InventoryItem stock = getInventory(row.getMaterialCode(), row.getWarehouseCode());
            row.setAvailableQty(stock.checkAvailable()); row.setSafetyStock(stock.getSafetyStock());
            row.setCheckResult(checkResult(row.getAvailableQty(), row.getApplyQty(), row.getSafetyStock()));
        }
        return rows;
    }

    private BigDecimal availableForWorkOrder(InventoryItem stock, String woNo) {
        BigDecimal own = reservationMapper.selectList(new LambdaQueryWrapper<StockReservation>().eq(StockReservation::getWoNo, woNo)
                .eq(StockReservation::getMaterialCode, stock.getMaterialCode()).eq(StockReservation::getWarehouseCode, stock.getWarehouseCode()))
                .stream().map(StockReservation::getRemainingQty).reduce(BigDecimal.ZERO, BigDecimal::add);
        return stock.checkAvailable().add(own);
    }

    private String checkResult(BigDecimal available, BigDecimal quantity, BigDecimal safety) {
        return available.compareTo(quantity) < 0 ? "超库存" : available.subtract(quantity).compareTo(safety == null ? BigDecimal.ZERO : safety) < 0 ? "触预警" : "可发";
    }

    @Transactional
    public void closeIssue(String issueNo) {
        MaterialIssue issue = lockIssue(issueNo);
        issue.close();
        issueMapper.updateById(issue);
    }

    /** UML U3：修改数量。补正后回到新建，再次提交、审批。 */
    @Transactional
    public void changeQuantity(String issueNo, com.aeromes.material.dto.IssueQuantityRequest request) {
        MaterialIssue issue = lockIssue(issueNo);
        if (!List.of("新建", "已驳回").contains(issue.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅新建或已驳回单据可修改数量");
        reservationMapper.lockWorkOrder(issue.getWoNo());
        List<MaterialIssueLine> current = listIssueLine(issueNo);
        if (request.getLines().size() != current.size()) throw new BizException(ErrorCode.PARAM_INVALID, "补正保留原物料明细，仅调整数量");
        Set<String> codes = new HashSet<>();
        for (var requested : request.getLines()) {
            if (!codes.add(requested.getMaterialCode())) throw new BizException(ErrorCode.PARAM_INVALID, "物料不可重复");
            MaterialIssueLine line = current.stream().filter(l -> Objects.equals(l.getMaterialCode(), requested.getMaterialCode())).findFirst()
                    .orElseThrow(() -> new BizException(ErrorCode.PARAM_INVALID, "物料不属于该领料单"));
            FeedingList feeding = feedingMapper.selectOne(new LambdaQueryWrapper<FeedingList>().eq(FeedingList::getWoNo, issue.getWoNo()).eq(FeedingList::getMaterialCode, line.getMaterialCode()));
            BigDecimal appliedElsewhere = BigDecimal.ZERO;
            for (MaterialIssue other : issueMapper.selectList(new LambdaQueryWrapper<MaterialIssue>().eq(MaterialIssue::getWoNo, issue.getWoNo())
                    .ne(MaterialIssue::getIssueNo, issueNo).ne(MaterialIssue::getStatus, "已驳回"))) {
                appliedElsewhere = appliedElsewhere.add(lineMapper.selectList(new LambdaQueryWrapper<MaterialIssueLine>().eq(MaterialIssueLine::getIssueNo, other.getIssueNo())
                        .eq(MaterialIssueLine::getMaterialCode, line.getMaterialCode())).stream().map(MaterialIssueLine::getApplyQty).reduce(BigDecimal.ZERO, BigDecimal::add));
            }
            line.calculateQuota(feeding.getQuotaQty(), appliedElsewhere);
            line.changeQuantity(requested.getApplyQty());
            InventoryItem stock = getInventory(line.getMaterialCode(), issue.getWarehouseCode());
            line.setAvailableQty(availableForWorkOrder(stock, issue.getWoNo()));
            line.setCheckResult(checkResult(line.getAvailableQty(), line.getApplyQty(), stock.getSafetyStock()));
            lineMapper.updateById(line);
        }
        issue.setStatus("新建");
        issue.setRejectReason("");
        issueMapper.updateById(issue);
    }

    public List<InventoryItem> belowSafety() { return inventoryMapper.selectList(new LambdaQueryWrapper<InventoryItem>().apply("on_hand_qty - COALESCE(locked_qty,0) < COALESCE(safety_stock,0)")); }
    public List<String> materialOptions() { return inventoryMapper.selectList(null).stream().map(InventoryItem::getMaterialCode).distinct().sorted().toList(); }
    public List<String> warehouseOptions() { return inventoryMapper.selectList(null).stream().map(InventoryItem::getWarehouseCode).distinct().sorted().toList(); }
    public List<StockTransaction> transactions(String code) { return transactionMapper.selectList(new LambdaQueryWrapper<StockTransaction>().eq(StockTransaction::getMaterialCode, code).orderByDesc(StockTransaction::getId).last("LIMIT 200")); }
    public PageResult<ReplenishAlert> alerts(long page, long size) { return PageResult.of(alertMapper.selectPage(new Page<>(Math.max(1, page), Math.min(200, Math.max(1, size))), new LambdaQueryWrapper<ReplenishAlert>().eq(ReplenishAlert::getHandled, false).orderByDesc(ReplenishAlert::getId))); }
}
