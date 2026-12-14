package com.aeromes.board;

import com.aeromes.common.config.Knife4jConfig;
import com.aeromes.common.config.MybatisPlusConfig;
import com.aeromes.common.config.RabbitConfig;
import com.aeromes.common.config.RedisConfig;
import com.aeromes.common.config.WebMvcConfig;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Import;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 进度看板服务（UC08 看板 / UC09 预警 / UC10 质量统计 / UC11 报表）（8085）
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.aeromes.api.feign")
@MapperScan("com.aeromes.board.mapper")
@EnableScheduling
@EnableAsync
@Import({WebMvcConfig.class, MybatisPlusConfig.class, RedisConfig.class,
        Knife4jConfig.class, RabbitConfig.class})
public class BoardApplication {

    public static void main(String[] args) {
        SpringApplication.run(BoardApplication.class, args);
    }
}
