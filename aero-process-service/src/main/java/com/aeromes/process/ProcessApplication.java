package com.aeromes.process;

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
 * 工序流转服务（UC05 报工流转 / UC06 设备工装占用）（8083）
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.aeromes.api.feign")
@MapperScan("com.aeromes.process.mapper")
@EnableScheduling
@EnableAsync
@Import({WebMvcConfig.class, MybatisPlusConfig.class, RedisConfig.class,
        Knife4jConfig.class, RabbitConfig.class})
public class ProcessApplication {

    public static void main(String[] args) {
        SpringApplication.run(ProcessApplication.class, args);
    }
}
