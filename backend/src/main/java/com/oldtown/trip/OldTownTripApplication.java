package com.oldtown.trip;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * 广州老城核心区多约束分层行程规划系统 —— 启动类。
 *
 * <p>阶段 0 只包含两件事：让工程能起、让一个外部 API（高德 POI 搜索）调通。
 * 行程规划算法（planner 包）会在阶段 2 加入，且刻意不依赖 Spring。
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan("com.oldtown.trip.data.mapper")
public class OldTownTripApplication {

    public static void main(String[] args) {
        SpringApplication.run(OldTownTripApplication.class, args);
    }
}
