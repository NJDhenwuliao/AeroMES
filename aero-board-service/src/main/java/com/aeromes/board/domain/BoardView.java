package com.aeromes.board.domain;
import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import java.math.BigDecimal;
import java.time.*;

@Data
@TableName("board_view")
public class BoardView {
    public java.util.Map<String,Object> render(java.util.Map<String,Object> data) { java.util.Map<String,Object> result=new java.util.LinkedHashMap<>(data);result.put("viewCode",viewCode);result.put("viewName",viewName);result.put("refreshSeconds",refreshSeconds);return result; }
    @TableId(type = IdType.AUTO) private Long id;
    private String viewCode;
    private String viewName;
    private String layout;
    private Integer refreshSeconds;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Integer deleted;
}
