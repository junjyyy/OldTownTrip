package com.oldtown.trip.data.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 实验用例实体，对应表 {@code test_case}。
 */
@Data
@TableName("test_case")
public class TestCase {

    @TableId(type = IdType.AUTO)
    private Long id;

    private String name;

    private Integer days;

    private BigDecimal budget;

    private String companion;

    /** 逗号分隔偏好标签 */
    private String tags;

    private Long hotelId;

    private String expected;

    private LocalDateTime createdAt;
}
