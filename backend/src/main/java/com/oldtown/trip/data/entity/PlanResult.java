package com.oldtown.trip.data.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 规划结果实体，对应表 {@code plan_result}。
 *
 * <p>对比实验的数据来源：同一用例跑三种算法，把指标存进来再画图。
 */
@Data
@TableName("plan_result")
public class PlanResult {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long caseId;

    /** manual / two_opt / ortools */
    private String algorithm;

    private String itineraryJson;

    private String metricsJson;

    private Long elapsedMs;

    private Boolean feasible;

    private LocalDateTime createdAt;
}
