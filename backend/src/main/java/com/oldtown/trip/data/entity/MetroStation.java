package com.oldtown.trip.data.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalTime;

/**
 * 地铁站点首末班车实体，对应表 {@code metro_station}。
 *
 * <p>需求书要求：首末班车"主用高德 transit 返回的 start_time/end_time，
 * 并对越秀—荔湾十几个站点手工建表交叉核对"。这张表就是那份手工表，
 * 高德拿不到时用它兜底，也用于校验高德数据的合理性。
 */
@Data
@TableName("metro_station")
public class MetroStation {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String stationName;

    private String lineName;

    private LocalTime firstTrain;

    private LocalTime lastTrain;

    private BigDecimal lng;

    private BigDecimal lat;
}
