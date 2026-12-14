package com.aeromes.extensions.exceptions;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.http.converter.HttpMessageNotReadableException;
@RestControllerAdvice
public class Errors {
    @ExceptionHandler(CourseClient.CourseFailure.class)public ResponseEntity<?> course(CourseClient.CourseFailure e){return ResponseEntity.status(e.code==1002?401:e.code==1003?403:e.uncertain?502:409).body(Map.of("code","COURSE_"+e.code,"message",e.getMessage()));}
    @ExceptionHandler(ApiFailure.class)public ResponseEntity<?> failure(ApiFailure e){return ResponseEntity.status(e.status).body(Map.of("code",e.code,"message",e.getMessage()));}
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class,IllegalArgumentException.class})public ResponseEntity<?> invalid(Exception e){return ResponseEntity.badRequest().body(Map.of("code","INVALID_REQUEST","message","请检查请求参数"));}
    @ExceptionHandler(Exception.class)public ResponseEntity<?> other(Exception e){org.slf4j.LoggerFactory.getLogger(getClass()).error("Extension processing failed: {}",e.getClass().getSimpleName());return ResponseEntity.internalServerError().body(Map.of("code","EXTENSION_ERROR","message","扩展服务未确认结果，请保留原命令后核对"));}
}
