package com.oldtown.trip.api.dto;

import com.oldtown.trip.planner.core.ItineraryAssembler;
import com.oldtown.trip.planner.model.DailyPlan;
import com.oldtown.trip.planner.model.Itinerary;
import com.oldtown.trip.planner.model.Leg;
import com.oldtown.trip.planner.model.PlanMetrics;
import com.oldtown.trip.planner.model.PlannerPoi;
import com.oldtown.trip.planner.model.Stop;

import java.time.LocalTime;
import java.util.List;

/**
 * 行程的对外 JSON 形态。
 *
 * <p>为什么不直接序列化 {@code Itinerary}：内部模型未来会改，
 * 对外契约得稳住；而且前端只需要一部分字段（比如不需要 {@code tags} 列表）。
 * 这层 DTO 就是"内外边界"。
 */
public record PlanResponse(
        HotelDto hotel,
        boolean feasible,
        List<DayDto> days,
        MetricsDto metrics,
        List<String> suggestions,
        String aiProvider,
        WeatherDto weather,
        String conflictExplanation
) {

    public static PlanResponse from(Itinerary it, PlanMetrics metrics,
                                    ItineraryAssembler.WeatherBrief weather,
                                    String aiProvider,
                                    String conflictExplanation) {
        return new PlanResponse(
                new HotelDto(it.hotel().id(), it.hotel().name(), it.hotel().lng(), it.hotel().lat()),
                it.feasible(),
                it.days().stream().map(DayDto::from).toList(),
                MetricsDto.from(metrics),
                it.suggestions(),
                aiProvider,
                weather == null || weather.isEmpty() ? null : WeatherDto.from(weather),
                conflictExplanation);
    }

    /** 酒店。 */
    public record HotelDto(long id, String name, double lng, double lat) {
    }

    /** 一天。 */
    public record DayDto(int dayIndex,
                         List<StopDto> stops,
                         int totalMinutes,
                         int travelMinutes,
                         double ticketTotal,
                         boolean feasible,
                         List<String> violations) {

        static DayDto from(DailyPlan d) {
            return new DayDto(d.dayIndex(),
                    d.stops().stream().map(StopDto::from).toList(),
                    d.totalMinutes(), d.travelMinutes(), d.ticketTotal(),
                    d.feasible(), d.violations());
        }
    }

    /** 一个停留点。 */
    public record StopDto(long id,
                          String name,
                          double lng,
                          double lat,
                          String arrive,
                          String start,
                          String leave,
                          int waitMinutes,
                          int visitMinutes,
                          double ticketPrice,
                          double rating,
                          List<String> tags,
                          LegDto legFromPrev,
                          String reason) {

        static StopDto from(Stop s) {
            PlannerPoi p = s.poi();
            return new StopDto(p.id(), p.name(), p.lng(), p.lat(),
                    time(s.arrive()), time(s.start()), time(s.leave()),
                    s.waitMinutes(), p.visitMinutes(), p.ticketPrice(), p.rating(),
                    p.tags(),
                    s.legFromPrev() == null ? null : LegDto.from(s.legFromPrev()),
                    s.reason());
        }

        private static String time(LocalTime t) {
            return t == null ? null : t.toString();
        }
    }

    /**
     * 一段交通。
     *
     * @param transfer  地铁换乘方案（坐哪几号线、在哪换）；非地铁为空列表
     * @param entryExit 上车站与推荐出口；非地铁为 null
     */
    public record LegDto(int minutes, int meters, String mode, String modeLabel, double fareYuan,
                         boolean estimated, List<RideDto> transfer, ExitDto entryExit) {

        static LegDto from(Leg l) {
            List<RideDto> rides = l.transfer() == null ? List.of()
                    : l.transfer().stream().map(RideDto::from).toList();
            return new LegDto(l.minutes(), l.meters(), l.mode().name(), l.mode().label(),
                    l.fareYuan(), l.estimated(), rides,
                    l.entryExit() == null ? null : ExitDto.from(l.entryExit()));
        }
    }

    /**
     * 一段地铁乘坐。
     *
     * @param line        线路名，如「地铁1号线(西塱--广州东站)」
     * @param lineShort   线路简称，如「1号线」，前端标签用
     * @param fromStation 上车站
     * @param toStation   下车站
     * @param stopCount   坐几站
     * @param minutes     车上时间
     * @param startTime   首班车（可能为 null）
     * @param endTime     末班车（可能为 null）
     */
    public record RideDto(String line, String lineShort, String fromStation, String toStation,
                          int stopCount, int minutes, String startTime, String endTime) {

        static RideDto from(Leg.Ride r) {
            return new RideDto(r.line(), shortLineName(r.line()), r.fromStation(), r.toStation(),
                    r.stopCount(), r.minutes(), r.startTime(), r.endTime());
        }

        /**
         * 「地铁1号线(西塱--广州东站)」→「1号线」。
         *
         * <p>括号里是首末站，前端空间有限，标签只留线路号；
         * 完整名称仍在 {@code line} 字段里，鼠标悬停可看。
         */
        static String shortLineName(String full) {
            if (full == null) {
                return null;
            }
            String s = full;
            int paren = s.indexOf('(');
            if (paren < 0) {
                paren = s.indexOf('（');
            }
            if (paren > 0) {
                s = s.substring(0, paren);
            }
            return s.replace("地铁", "").trim();
        }
    }

    /**
     * 上车/下车推荐出口。
     *
     * @param station    站名
     * @param exitName   出口名，如「A口」；null 表示查不到
     * @param walkMeters 从该出口到目标的直线距离（米）
     * @param guessed    true 表示出口是估算/未知的
     */
    public record ExitDto(String station, String exitName, int walkMeters, boolean guessed) {

        static ExitDto from(Leg.StationExit e) {
            return new ExitDto(e.station(), e.exitName(), e.walkMeters(), e.guessed());
        }
    }

    /** 指标。 */
    public record MetricsDto(long elapsedMs,
                             boolean feasible,
                             int totalTravelMinutes,
                             int totalStops,
                             double ticketTotal,
                             double budgetDeviation,
                             double preferenceScore) {

        static MetricsDto from(PlanMetrics m) {
            return new MetricsDto(m.elapsedMs(), m.feasible(), m.totalTravelMinutes(),
                    m.totalStops(), m.ticketTotal(), m.budgetDeviation(), m.preferenceScore());
        }
    }

    /**
     * 天气：<b>按天返回</b>，不再汇总成一个数。
     *
     * <p>早先只有 {@code rainMm}/{@code maxTempC} 两个标量，多天行程时它们是
     * "多天平均/最大"，前端却只能提示"当日"——用户看不出是哪一天。
     * 现在每天一条，带日期与天气现象文字。
     *
     * @param days        每日天气，按下标对应第 1、2、3 天
     * @param rainy       整个行程是否有雨（>=5mm）
     * @param hot         整个行程是否高温（>=33℃）
     * @param source      数据来源（open-meteo / gd121 / 空）
     */
    public record WeatherDto(List<DayWeatherDto> days, boolean rainy, boolean hot) {

        static WeatherDto from(ItineraryAssembler.WeatherBrief brief) {
            List<DayWeatherDto> list = brief.days().stream()
                    .map(d -> new DayWeatherDto(
                            d.date() == null ? null : d.date().toString(),
                            d.text(), d.rainMm(), d.maxTempC(), d.isRainy(), d.isHot()))
                    .toList();
            return new WeatherDto(list, brief.isRainy(), brief.isHot());
        }
    }

    /**
     * 某一天的天气。
     *
     * @param date     日期（yyyy-MM-dd），未知时为 null
     * @param text     天气现象，如「小雨」
     * @param rainMm   降水量（mm）
     * @param maxTempC 最高温（℃）
     * @param rainy    当天是否有雨（>=5mm）
     * @param hot      当天是否高温（>=33℃）
     */
    public record DayWeatherDto(String date, String text, double rainMm, double maxTempC,
                                boolean rainy, boolean hot) {
    }
}
