package com.aeromes.api.feign;

import com.aeromes.api.dto.DemandExpandDTO;
import com.aeromes.api.dto.IssueStockDTO;
import com.aeromes.api.dto.OperationDoneDTO;
import com.aeromes.api.dto.StockCheckDTO;
import com.aeromes.api.dto.WoBaseDTO;
import com.aeromes.api.fallback.MaterialFeignFallback;
import com.aeromes.common.result.Result;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 物料服务对外契约 —— 对应 UML 中 order / process 对 material 的依赖。
 * <p>
 * 调用方：aero-order-service（工单创建时展开物料需求）、
 *        aero-process-service（报工完工时触发库存扣减）。
 * <p>
 * 所有接口均带 {@code /internal} 前缀，网关不暴露该前缀，
 * 仅允许服务间通过 Feign 直连（依赖 Nacos 服务发现 + LoadBalancer）。
 */
@FeignClient(
        name = "aero-material-service",
        contextId = "materialFeign",
        url = "${aero.clients.material-url:}",
        path = "/internal",
        configuration = com.aeromes.api.config.InternalFeignConfiguration.class,
        fallbackFactory = MaterialFeignFallback.class
)
public interface MaterialFeign {
    @GetMapping("/source") Result<java.util.Map<String,Object>> source();
    @GetMapping("/feeding/ready") Result<Boolean> feedingReady(@RequestParam("woNo") String woNo);

    @PostMapping("/demand/reserve")
    Result<Boolean> reserveDemand(@RequestBody WoBaseDTO request);

    /**
     * 按 BOM 与计划数量展开物料需求（UC02 的一部分，C-05 操作契约）。
     *
     * @param req 工单号 + 零件编码 + 计划数量
     * @return 展开后的需求明细列表
     */
    @PostMapping("/demand/expand")
    Result<List<DemandExpandDTO>> expandDemand(@RequestBody WoBaseDTO req);

    /**
     * 校验指定物料在指定仓库的可用量是否足够（UC03 前置校验）。
     *
     * @param items 物料编码 + 申请数量 + 仓库编码
     * @return 逐行校验结果，含 可发 / 触预警 / 超库存
     */
    @PostMapping("/stock/check")
    Result<List<StockCheckDTO>> checkStock(@RequestBody List<StockCheckDTO> items);

    /**
     * 查询某工单的齐套率，供看板与预警使用。
     */
    @GetMapping("/kit/rate")
    Result<java.math.BigDecimal> queryKitRate(@RequestParam("woNo") String woNo);
}
