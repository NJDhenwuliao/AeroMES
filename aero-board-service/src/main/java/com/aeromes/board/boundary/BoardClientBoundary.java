package com.aeromes.board.boundary;
import com.aeromes.board.control.*;
import com.aeromes.board.domain.*;
import com.aeromes.board.mapper.*;
import com.aeromes.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.*;
@RestController @RequiredArgsConstructor public class BoardClientBoundary {
    private final BoardPushAppService app;private final BoardViewMapper views;
    @GetMapping("/view") public Result<List<BoardView>> views(){return Result.ok(views.selectList(null));}
    @GetMapping("/view/{code}/data") public Result<Map<String,Object>> renderView(@PathVariable String code,@RequestParam(required=false) String workshop,@RequestParam(required=false) String period){return Result.ok(app.getProgressBoard(code,workshop,period));}
    @GetMapping("/view/{code}/item") public Result<Object> subscribeRefresh(@PathVariable String code,@RequestParam(required=false) String workshop,@RequestParam(required=false) String period){return Result.ok(app.getProgressBoard(code,workshop,period));}
    @PostMapping("/view/{code}/refresh") public Result<Map<String,Object>> refresh(@PathVariable String code){return Result.ok(app.summarizeItems(code,com.aeromes.common.context.UserContext.scopedWorkshop(null),PeriodRange.parse(null)));}
    @GetMapping("/overview") public Result<Map<String,Object>> overview(@RequestParam(required=false) String workshop,@RequestParam(required=false) String period){return Result.ok(app.overview(workshop,period));}
}
