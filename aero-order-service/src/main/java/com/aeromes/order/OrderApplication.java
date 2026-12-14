package com.aeromes.order;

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
 * 工单管理服务（8081）
 * <p>
 * 承载 UC01 零件主数据、UC02 工单创建与物料展开、UC04 工艺路线，以及统一认证接口。
 */
@SpringBootApplication
@EnableDiscoveryClient
@EnableFeignClients(basePackages = "com.aeromes.api.feign")
@MapperScan("com.aeromes.order.mapper")
@EnableScheduling
@EnableAsync
@Import({WebMvcConfig.class, MybatisPlusConfig.class, RedisConfig.class,
        Knife4jConfig.class, RabbitConfig.class})
public class OrderApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderApplication.class, args);
    }
}
