package com.aeromes.extensions.supply;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.dao.CannotAcquireLockException;
@RestControllerAdvice public class Errors{
 @ExceptionHandler(ApiFailure.class)Object business(ApiFailure e){return ResponseEntity.status(e.status).body(Map.of("code",e.code,"message",e.getMessage()));}
 @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,IllegalArgumentException.class})Object invalid(Exception e){return ResponseEntity.badRequest().body(Map.of("code","INVALID_REQUEST","message","请检查数量、日期与请求参数"));}
 @ExceptionHandler(CannotAcquireLockException.class)Object busy(Exception e){return ResponseEntity.status(409).body(Map.of("code","RESOURCE_BUSY","message","库存资源正在处理，请保留原请求号核对后重试"));}
 @ExceptionHandler(Exception.class)Object error(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).error("Supply failed: {}",e.getClass().getSimpleName());return ResponseEntity.internalServerError().body(Map.of("code","SUPPLY_ERROR","message","供料结果未确认，请保留原请求号核对"));}
}
