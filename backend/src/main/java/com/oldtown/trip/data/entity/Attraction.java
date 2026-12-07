package com.oldtown.trip.data.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 景点实体，对应表 {@code attraction}。
 */
@Data
@TableName("attraction")
public class Attraction {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 高德 POI id，手工维护的为空 */
    private String poiId;

    private String name;

    /** 经度，GCJ-02 */
    private BigDecimal lng;

    /** 纬度，GCJ-02 */
    private BigDecimal lat;

    /** 类别：历史文化 / 自然景观 / 城市地标 / 博物馆 / 城市街区 */
    private String category;

    private LocalTime openTime;

    private LocalTime closeTime;

    /** 建议游览时长（分钟） */
    private Integer visitMinutes;

    private BigDecimal ticketPrice;

    /** 逗号分隔标签 */
    private String tags;

    private BigDecimal rating;

    private String source;

    private LocalDateTime createdAt;
}
