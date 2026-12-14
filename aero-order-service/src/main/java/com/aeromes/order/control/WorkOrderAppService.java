package com.aeromes.order.control;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.aeromes.api.dto.*;
import com.aeromes.api.feign.MaterialFeign;
import com.aeromes.common.exception.*;
import com.aeromes.common.result.*;
import com.aeromes.common.util.SeqGenerator;
import com.aeromes.order.domain.*;
import com.aeromes.order.mapper.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import java.math.BigDecimal;
import java.util.*;

/** 对应 UML：U2 工单控制器；操作契约 C-04、C-05、C-06。 */
@Service
@RequiredArgsConstructor
public class WorkOrderAppService {
    private final WorkOrderReleaseService releaseService;
    private final WorkOrderSnapshotService snapshotService;
    private final com.aeromes.order.mapper.WorkOrderReleaseMapper releaseMapper;
    private final WorkOrderMapper workOrderMapper;
    private final PartMapper partMapper;
    private final CraftRouteMapper routeMapper;
    private final WoOperationMapper operationMapper;
    private final SalesOrderMapper salesOrderMapper;
    private final KitCheckRecordMapper kitCheckRecordMapper;
    private final PartMasterAppService partMasterAppService;
    private final RouteAppService routeAppService;
    private final MaterialFeign materialFeign;
    private final SeqGenerator seqGenerator;

    public PageResult<WorkOrder> page(long page, long size, String keyword, String status, String workshop) {
        Page<WorkOrder> request = new Page<>(Math.max(1, page), Math.min(200, Math.max(1, size)));
        LambdaQueryWrapper<WorkOrder> query = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(keyword)) query.and(w -> w.like(WorkOrder::getWoNo, keyword).or().like(WorkOrder::getPartNo, keyword));
        if (StringUtils.hasText(status)) query.eq(WorkOrder::getStatus, status);
        String effectiveWorkshop=com.aeromes.common.context.UserContext.scopedWorkshop(workshop);
        if (StringUtils.hasText(effectiveWorkshop)) query.eq(WorkOrder::getWorkshop, effectiveWorkshop);
        query.orderByDesc(WorkOrder::getCreatedAt).orderByDesc(WorkOrder::getId);
        return PageResult.of(workOrderMapper.selectPage(request, query));
    }

    public WorkOrder get(String woNo) {
        WorkOrder order = workOrderMapper.selectOne(new LambdaQueryWrapper<WorkOrder>().eq(WorkOrder::getWoNo, woNo));
        if (order == null) throw new BizException(ErrorCode.NOT_FOUND, "工单不存在：" + woNo);
        com.aeromes.common.util.Rules.scope(order.getWorkshop());
        return order;
    }

    /** 对应 UML：U2 工单控制器.生成工单()；C-04 createWorkOrder。 */
    @Transactional
    public WorkOrder createWorkOrder(WorkOrder order) {
        if (order.getPlanQty() == null || order.getPlanQty() <= 0 || order.getPlanStartDate() == null
                || order.getPlanEndDate() == null || !StringUtils.hasText(order.getWorkshop())
                || order.getPlanEndDate().isBefore(order.getPlanStartDate())) {
            throw new BizException(ErrorCode.PARAM_INVALID, "工单需填写正整数计划数量、车间和有效的计划开完工日期");
        }
        // 与零件升版及路线维护使用同一组行锁，避免版本号与 BOM/工序快照来自不同版本。
        Part part = partMapper.lockByPartNo(order.getPartNo());
        if (part == null) throw new BizException(ErrorCode.NOT_FOUND, "零件不存在");
        if (!"已发布".equals(part.getStatus())) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "仅已发布零件可以创建工单");
        String routeCode = StringUtils.hasText(order.getRouteCode()) ? order.getRouteCode() : part.getRouteCode();
        CraftRoute route = routeMapper.lockByCode(routeCode);
        if (route == null) throw new BizException(ErrorCode.NOT_FOUND, "工艺路线不存在");
        if (!"已生效".equals(route.getStatus())) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "工单必须引用已生效的工艺路线");
        if (StringUtils.hasText(route.getPartNo()) && !Objects.equals(route.getPartNo(), part.getPartNo())) {
            throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "所选路线不适用于该零件");
        }
        if (!Objects.equals(route.getPartCategoryCode(), part.getCategoryCode())) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "路线适用分类与零件不匹配");
        routeAppService.validateOperationSequence(routeCode);
        if (StringUtils.hasText(order.getSourceOrderNo())) {
            SalesOrder salesOrder = salesOrderMapper.lockByOrderNo(order.getSourceOrderNo());
            if (salesOrder == null || !Objects.equals(salesOrder.getPartNo(), part.getPartNo())) {
                throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "来源销售订单不存在或零件不匹配");
            }
            long allocated = workOrderMapper.selectList(new LambdaQueryWrapper<WorkOrder>()
                    .eq(WorkOrder::getSourceOrderNo, salesOrder.getOrderNo()).ne(WorkOrder::getStatus, "已取消"))
                    .stream().mapToLong(WorkOrder::getPlanQty).sum();
            if (salesOrder.getPlannedQty() == null || allocated + order.getPlanQty() > salesOrder.getPlannedQty()) {
                throw new BizException(ErrorCode.QTY_OVERFLOW, "拆分工单数量合计超过销售订单计划数量");
            }
        }
        order.setId(null);
        do { order.setWoNo(seqGenerator.next("WO")); }
        while (workOrderMapper.selectCount(new LambdaQueryWrapper<WorkOrder>().eq(WorkOrder::getWoNo, order.getWoNo())) > 0);
        order.setRouteCode(routeCode);
        order.compileDraft();
        order.setDoneQty(0);
        order.setUnit("件");
        order.setRiskLevel("绿");
        order.setCreatedBy(com.aeromes.common.context.UserContext.getEmpName());
        order.setExpediteFlag(false);
        if (!List.of("极高", "高", "中", "低").contains(Objects.toString(order.getPriority(), ""))) order.setPriority("中");
        workOrderMapper.insert(order);
        snapshotService.capture(order.getWoNo(), part, route);
        for (RouteOperation routeOperation : routeAppService.listRouteOperation(routeCode)) {
            WoOperation operation = new WoOperation();
            operation.setWoNo(order.getWoNo());
            operation.arrangeSequence(routeOperation.getOpSeq());
            operation.setOpCode(routeOperation.getOpCode());
            operation.setOpName(routeOperation.getOpName());
            operation.setPlanHours(routeOperation.getStdHours());
            operation.setStdHours(routeOperation.getStdHours());
            operation.setHourUnit(routeOperation.getHourUnit());
            operation.setEquipmentType(routeOperation.getEquipmentType());
            operation.setPlanQty(order.getPlanQty());
            operation.setWorkCenter(routeOperation.getWorkCenter());
            operation.setKeyOp(Boolean.TRUE.equals(routeOperation.getKeyOp()));
            operation.setStatus("待开工");
            operation.setDoneQty(0);
            operation.setOkQty(0);
            operation.setNgQty(0);
            operation.setActualHours(BigDecimal.ZERO);
            operationMapper.insert(operation);
        }
        return get(order.getWoNo());
    }

    /** 对应 UML：U2 工单控制器.检查齐套()；C-05 expandMaterialDemand。 */
    @Transactional
    public List<DemandExpandDTO> expandMaterialDemand(String woNo) {
        WorkOrder order = workOrderMapper.lockByWoNo(woNo);
        if (order == null) throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        if (!List.of("拟制", "待下达").contains(order.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "下达后的工单不得重算投料定额");
        if (releaseMapper.payload(woNo) != null) throw new BizException(ErrorCode.STATE_ILLEGAL, "下达命令正在恢复，不可重算");
        List<DemandExpandDTO> demands = remote(materialFeign.expandDemand(demandRequest(order)));
        KitCheckRecord check = new KitCheckRecord();
        check.setWoNo(woNo);
        check.calculateKitRate(demands);
        kitCheckRecordMapper.insert(check);
        return demands;
    }

    public WoBaseDTO demandRequest(WorkOrder order) {
        List<BomItem> bom = snapshotService.getBom(order);
        if (bom.isEmpty()) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "零件尚未维护 BOM，不能展开物料需求");
        WoBaseDTO request = new WoBaseDTO();
        request.setWoNo(order.getWoNo());
        request.setPartNo(order.getPartNo());
        request.setPlanQty(order.getPlanQty());
        request.setRouteCode(order.getRouteCode());
        request.setWorkshop(order.getWorkshop());
        request.setBomItems(bom.stream().map(item -> {
            DemandExpandDTO line = new DemandExpandDTO();
            line.setMaterialCode(item.getMaterialCode());
            line.setMaterialName(item.getMaterialName());
            line.setPerQty(item.getPerQty());
            line.setLossRate(item.getLossRate());
            line.setUnit(item.getUnit());
            line.setDemandQty(item.expandQuantity(order.getPlanQty()));
            return line;
        }).toList());
        return request;
    }

    /** 实验二 C-05：expandMaterialDemand(partNo, qty)，保存前的只读预览。 */
    public List<DemandExpandDTO> expandMaterialDemand(String partNo, int qty) {
        if (qty <= 0) throw new BizException(ErrorCode.PARAM_INVALID, "计划数量必须为正整数");
        Part part = partMasterAppService.getPart(partNo);
        if (!"已发布".equals(part.getStatus())) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "仅已发布零件可以展开需求");
        WorkOrder preview = new WorkOrder();
        preview.setWoNo("PREVIEW-" + java.util.UUID.randomUUID().toString().replace("-", ""));
        preview.setPartNo(partNo);
        preview.setPlanQty(qty);
        WoBaseDTO request = demandRequest(preview);
        request.setPreview(true);
        return remote(materialFeign.expandDemand(request));
    }

    /** 对应 UML：U2 工单审批界面.提交审批()。 */
    @Transactional
    public void submitApproval(String woNo) {
        WorkOrder order = workOrderMapper.lockByWoNo(woNo);
        if (order == null) throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        if (!"拟制".equals(order.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅拟制工单可以提交审批");
        if (remote(materialFeign.queryKitRate(woNo)).compareTo(BigDecimal.valueOf(100)) < 0) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, "物料未齐套，不能提交审批");
        order.setStatus("待下达");
        workOrderMapper.updateById(order);
    }

    /** 对应 UML：U2 工单控制器.下达工单()；C-06 releaseWorkOrder。 */
    public void releaseWorkOrder(String woNo) {
        releaseService.releaseWorkOrder(woNo);
    }

    @Transactional
    public void terminateWorkOrder(String woNo, String reason) {
        WorkOrder order = workOrderMapper.lockByWoNo(woNo);
        if (order == null) throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        if (!StringUtils.hasText(reason)) throw new BizException(ErrorCode.PARAM_INVALID, "取消原因不能为空");
        if (!List.of("拟制", "待下达").contains(order.getStatus())) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅未下达工单可以取消");
        if (releaseMapper.payload(woNo) != null) throw new BizException(ErrorCode.STATE_ILLEGAL, "下达命令已保存，待恢复完成后处理");
        order.setStatus("已取消");
        order.setRemark(reason);
        workOrderMapper.updateById(order);
    }

    public List<WoOperation> operations(String woNo) {
        get(woNo);
        return operationMapper.selectList(new LambdaQueryWrapper<WoOperation>().eq(WoOperation::getWoNo, woNo).orderByAsc(WoOperation::getOpSeq));
    }

    public List<String> workshops() {
        return workOrderMapper.selectList(null).stream().map(WorkOrder::getWorkshop).filter(Objects::nonNull).distinct().sorted().toList();
    }

    public BigDecimal queryKitRate(String woNo) { get(woNo); return remote(materialFeign.queryKitRate(woNo)); }

    public List<SalesOrder> listSalesOrders() {
        return salesOrderMapper.selectList(new LambdaQueryWrapper<SalesOrder>().eq(SalesOrder::getOrderStatus, "已确认").orderByAsc(SalesOrder::getDeliveryDate));
    }

    @Transactional
    public void returnToDraft(String woNo) {
        WorkOrder order = workOrderMapper.lockByWoNo(woNo);
        if (order == null) throw new BizException(ErrorCode.NOT_FOUND, "工单不存在");
        if (!"待下达".equals(order.getStatus()) || releaseMapper.payload(woNo) != null) throw new BizException(ErrorCode.STATE_ILLEGAL, "仅未启动下达命令的待下达工单可退回");
        order.setStatus("拟制");
        workOrderMapper.updateById(order);
    }

    public WorkOrderView workOrderView(String woNo) {
        WorkOrder order = get(woNo);
        WorkOrderView view = new WorkOrderView();
        view.setWoNo(order.getWoNo()); view.setPartNo(order.getPartNo()); view.setStatus(order.getStatus());
        org.springframework.beans.BeanUtils.copyProperties(order,view);
        return view;
    }

    public List<WoOperationView> operationViews(String woNo) {
        LambdaQueryWrapper<WoOperation> query = new LambdaQueryWrapper<WoOperation>().orderByAsc(WoOperation::getWoNo).orderByAsc(WoOperation::getOpSeq);
        if (StringUtils.hasText(woNo)) query.eq(WoOperation::getWoNo, woNo);
        return operationMapper.selectList(query).stream().map(op -> {
            WoOperationView view = new WoOperationView();
            org.springframework.beans.BeanUtils.copyProperties(op,view);
            view.setWoNo(op.getWoNo()); view.setOpSeq(op.getOpSeq()); view.setOpName(op.getOpName());
            view.setStatus(op.getStatus()); view.setPlanQty(op.getPlanQty()); view.setDoneQty(op.getDoneQty());
            view.setOkQty(op.getOkQty()); view.setPlanHours(op.getPlanHours()); view.setWorkCenter(op.getWorkCenter());
            return view;
        }).toList();
    }

    private <T> T remote(Result<T> response) {
        if (response == null) throw new BizException(ErrorCode.REMOTE_CALL_FAILED, "物料服务不可用");
        if (!response.isSuccess()) throw new BizException(response.getCode(), response.getMsg());
        if (response.getData() == null) throw new BizException(ErrorCode.REMOTE_CALL_FAILED, "物料服务未返回有效数据");
        return response.getData();
    }
}
