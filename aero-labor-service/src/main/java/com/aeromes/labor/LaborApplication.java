package com.aeromes.labor;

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
 * 人员工时服务（UC07 派工与工时登记）（8084）
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.aeromes.api.feign")
@MapperScan("com.aeromes.labor.mapper")
@EnableScheduling
@EnableAsync
@Import({WebMvcConfig.class, MybatisPlusConfig.class, RedisConfig.class,
        Knife4jConfig.class, RabbitConfig.class})
public class LaborApplication {

    public static void main(String[] args) {
        SpringApplication.run(LaborApplication.class, args);
    }
}
