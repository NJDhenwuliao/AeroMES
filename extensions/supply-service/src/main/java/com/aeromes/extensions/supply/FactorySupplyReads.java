package com.aeromes.extensions.supply;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

import static com.aeromes.extensions.supply.ApiFailure.require;

@RestController
public class FactorySupplyReads {
    private final Store store;
    private final Queries queries;

    public FactorySupplyReads(Store store, Queries queries) {
        this.store = store;
        this.queries = queries;
    }

    @GetMapping("/supply-api/workflow/factory/lots")
    Object lots(HttpServletRequest request, @RequestParam String code) {
        Actor actor = actor(request);
        require(!code.isBlank() && code.length() <= 100,400,"LOT_CODE","批号无效");
        var args = new ArrayList<Object>();
        String scope = queries.scope(actor, args, "w");
        args.add(code);
        var rows = store.publicRows("""
                select l.id,l.supplier_lot,l.warehouse_code,l.material_code,l.frozen
                from material_lot l join warehouse w on w.code=l.warehouse_code
                where %s and lower(l.supplier_lot)=lower(?) order by l.id limit 9
                """.formatted(scope), args.toArray());
        return ok(Map.of("records",rows.stream().limit(8).toList(),"truncated",rows.size()>8));
    }

    @GetMapping("/supply-api/workflow/factory/lots/{id}")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 8)
    public Object lot(HttpServletRequest request, @PathVariable UUID id) {
        Actor actor = actor(request);
        var source = store.get("material_lot", id, false);
        store.scope(actor, source);
        var result = store.camel(source);
        result.put("unit", store.one("select unit from material where code=?",source.get("material_code")).get("unit"));
        result.put("balances", store.publicRows("""
                select quality_state,on_hand_qty,reserved_qty,version from stock_balance
                where lot_id=? order by quality_state
                """, id));
        result.put("affectedReservations", store.publicRows("""
                select r.id as reservation_id,r.status,q.wo_no,q.workshop,q.material_code,l.quantity,l.issued_qty,
                       l.released_qty,l.quantity-l.issued_qty-l.released_qty as remaining_qty
                from reservation_line l join stock_balance b on b.id=l.balance_id join reservation r on r.id=l.reservation_id
                join requirement q on q.id=r.requirement_id where b.lot_id=? order by r.id,l.id limit 13
                """, id));
        result.put("issues", store.publicRows("""
                select i.id as issue_id,i.created_at,il.quantity,q.wo_no,q.workshop from issue_line il
                join material_issue i on i.id=il.issue_id join reservation_line rl on rl.id=il.reservation_line_id
                join stock_balance b on b.id=rl.balance_id join reservation r on r.id=rl.reservation_id
                join requirement q on q.id=r.requirement_id where b.lot_id=? order by i.created_at desc,i.id limit 13
                """, id));
        return ok(result);
    }

    @GetMapping("/supply-api/workflow/factory/orders/{wo}/lots")
    Object orderLots(HttpServletRequest request, @PathVariable String wo) {
        Actor actor = actor(request);
        require(wo.matches("[A-Za-z0-9_-]{1,60}"),400,"ORDER_CODE","工单号无效");
        var args = new ArrayList<Object>();
        String scope = queries.scope(actor, args, "w");
        args.add(wo);
        return ok(store.publicRows("""
                select q.wo_no,q.material_code,q.warehouse_code,m.unit,r.id as reservation_id,r.status,
                       l.quantity,l.issued_qty,l.released_qty,lot.id as lot_id,lot.supplier_lot,lot.frozen,lot.expires_on
                from requirement q join warehouse w on w.code=q.warehouse_code join material m on m.code=q.material_code
                join reservation r on r.requirement_id=q.id join reservation_line l on l.reservation_id=r.id
                join stock_balance b on b.id=l.balance_id join material_lot lot on lot.id=b.lot_id
                where %s and q.wo_no=? order by r.created_at desc,l.id limit 13
                """.formatted(scope), args.toArray()));
    }

    @GetMapping("/supply-api/workflow/factory/lots/{id}/impact-orders")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ, timeout = 8)
    public Object impactOrders(HttpServletRequest request, @PathVariable UUID id) {
        Actor actor = actor(request);
        var lot = store.get("material_lot", id, false);
        store.scope(actor, lot);
        String scope = actor.global() ? "" : " and workshop=?";
        var args = new ArrayList<Object>(List.of(id, id));
        if (!actor.global()) args.add(actor.workshop() == null ? "" : actor.workshop());
        var rows = store.publicRows("""
                with linked as (
                  select q.wo_no,q.workshop,il.quantity as issued,0::numeric as reserved
                  from issue_line il join reservation_line rl on rl.id=il.reservation_line_id
                  join stock_balance b on b.id=rl.balance_id join reservation r on r.id=rl.reservation_id
                  join requirement q on q.id=r.requirement_id where b.lot_id=?
                  union all
                  select q.wo_no,q.workshop,0::numeric,l.quantity-l.issued_qty-l.released_qty
                  from reservation_line l join stock_balance b on b.id=l.balance_id
                  join reservation r on r.id=l.reservation_id join requirement q on q.id=r.requirement_id
                  where b.lot_id=? and l.quantity>l.issued_qty+l.released_qty
                )
                select wo_no,workshop,sum(issued) issued_qty,sum(reserved) remaining_qty
                from linked where true
                """ + scope + " group by wo_no,workshop order by wo_no,workshop limit 501", args.toArray());
        require(rows.size() <= 500, 422, "IMPACT_LIMIT", "批次关联工单超过本次核对上限");
        return ok(Map.of("warehouseCode", lot.get("warehouse_code"), "supplierLot", lot.get("supplier_lot"),
                "frozen", lot.get("frozen"), "records", rows));
    }

    private Actor actor(HttpServletRequest request) {
        var actor = (Actor) request.getAttribute("actor");
        queries.reader(actor);
        return actor;
    }

    private Object ok(Object data) { return Map.of("code",0,"data",data); }
}
