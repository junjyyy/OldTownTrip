package com.oldtown.trip.data.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 酒店实体，对应表 {@code hotel}。
 *
 * <p>酒店是每日行程的 Depot（起点/终点），<b>不参与 TSP 内部排序</b>。
 */
@Data
@TableName("hotel")
public class Hotel {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String poiId;

    private String name;

    private BigDecimal lng;

    private BigDecimal lat;

    /** 价位档 1~5 */
    private Integer priceLevel;

    private String tags;

    private LocalDateTime createdAt;
}
