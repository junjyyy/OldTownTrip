package com.oldtown.trip.infra.weather;

import java.time.LocalDate;

/**
 * 一天的天气摘要。
 *
 * @param date       日期
 * @param text       天气描述，如"多云""中雨"
 * @param rainMm     降水量（mm）
 * @param maxTempC   最高气温（℃）
 * @param minTempC   最低气温（℃）
 * @param source     数据来源：gd121 / open-meteo / none
 */
public record WeatherDaily(
        LocalDate date,
        String text,
        double rainMm,
        double maxTempC,
        double minTempC,
        String source
) {

    public boolean isRainy() {
        return rainMm >= 5;
    }

    public boolean isHot() {
        return maxTempC >= 33;
    }

    /** 无数据时的占位，让上层不必到处判 null。 */
    public static WeatherDaily none(LocalDate date) {
        return new WeatherDaily(date, "未知", 0, 0, 0, "none");
    }
}
