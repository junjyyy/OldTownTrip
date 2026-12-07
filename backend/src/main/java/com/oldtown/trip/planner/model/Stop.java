package com.oldtown.trip.planner.model;

import java.time.LocalTime;

/**
 * 时间轴上的一次到达与离开。
 *
 * @param poi           该站点
 * @param arrive        到达时刻（= 上一站离开 + 交通耗时）
 * @param start         实际开始游览时刻（= max(到达, 开门时间)，早到则等待）
 * @param leave         离开时刻（= 开始 + 停留时长）
 * @param legFromPrev   从上一站过来的交通；首站的上一站是酒店 Depot
 * @param waitMinutes   若早于开门，需要等待的分钟数
 * @param reason        为什么把它排在这里（答辩要求的"排序依据"）
 */
public record Stop(
        PlannerPoi poi,
        LocalTime arrive,
        LocalTime start,
        LocalTime leave,
        Leg legFromPrev,
        int waitMinutes,
        String reason
) {

    public Stop withReason(String newReason) {
        return new Stop(poi, arrive, start, leave, legFromPrev, waitMinutes, newReason);
    }
}
