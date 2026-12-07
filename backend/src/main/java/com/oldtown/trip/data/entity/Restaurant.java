package com.oldtown.trip.data.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 餐厅实体，对应表 {@code restaurant}。
 */
@Data
@TableName("restaurant")
public class Restaurant {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String poiId;

    private String name;

    private BigDecimal lng;

    private BigDecimal lat;

    /** 菜系：粤菜 / 小吃 / 甜品 / 西餐 */
    private String cuisine;

    /** 人均消费（元） */
    private BigDecimal avgCost;

    private LocalTime openTime;

    private LocalTime closeTime;

    /** lunch / dinner / both */
    private String mealSlot;

    private String tags;

    private BigDecimal rating;

    private String source;

    private LocalDateTime createdAt;
}
