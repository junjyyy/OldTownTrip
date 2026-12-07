package com.oldtown.trip.data;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.oldtown.trip.data.entity.Attraction;
import com.oldtown.trip.data.entity.Hotel;
import com.oldtown.trip.data.entity.MetroStation;
import com.oldtown.trip.data.entity.Restaurant;
import com.oldtown.trip.data.entity.TestCase;
import com.oldtown.trip.data.mapper.AttractionMapper;
import com.oldtown.trip.data.mapper.HotelMapper;
import com.oldtown.trip.data.mapper.MetroStationMapper;
import com.oldtown.trip.data.mapper.RestaurantMapper;
import com.oldtown.trip.data.mapper.TestCaseMapper;
import com.oldtown.trip.planner.model.PlannerPoi;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.List;

/**
 * 数据库访问门面：把实体转成 planner 能吃的 {@link PlannerPoi}。
 *
 * <p>这层存在的唯一理由就是隔离：planner 包不知道 MyBatis、不知道实体类，
 * 只知道 {@code PlannerPoi}。答辩时可以指着这里说"算法和数据是解耦的"。
 */
@Repository
public class PoiRepository {

    private final AttractionMapper attractionMapper;
    private final RestaurantMapper restaurantMapper;
    private final HotelMapper hotelMapper;
    private final TestCaseMapper testCaseMapper;
    private final MetroStationMapper metroStationMapper;

    public PoiRepository(AttractionMapper attractionMapper,
                         RestaurantMapper restaurantMapper,
                         HotelMapper hotelMapper,
                         TestCaseMapper testCaseMapper,
                         MetroStationMapper metroStationMapper) {
        this.attractionMapper = attractionMapper;
        this.restaurantMapper = restaurantMapper;
        this.hotelMapper = hotelMapper;
        this.testCaseMapper = testCaseMapper;
        this.metroStationMapper = metroStationMapper;
    }

    /** 全部景点。 */
    public List<PlannerPoi> allAttractions() {
        return attractionMapper.selectList(new LambdaQueryWrapper<Attraction>()
                        .orderByDesc(Attraction::getRating))
                .stream().map(this::toPlannerPoi).toList();
    }

    /** 按类别筛选景点。 */
    public List<PlannerPoi> attractionsByCategory(String category) {
        return attractionMapper.selectList(new LambdaQueryWrapper<Attraction>()
                        .eq(category != null && !category.isBlank(), Attraction::getCategory, category)
                        .orderByDesc(Attraction::getRating))
                .stream().map(this::toPlannerPoi).toList();
    }

    /** 全部餐厅。 */
    public List<PlannerPoi> allRestaurants() {
        return restaurantMapper.selectList(null)
                .stream().map(this::toPlannerPoi).toList();
    }

    /**
     * 按<b>数据库 id</b> 取酒店，转成 Depot。
     *
     * <p>注意入参是数据库主键（前端的 hotelId），内部的 {@code PlannerPoi.id()}
     * 会加上 {@link PoiIds#HOTEL_BASE}，避免与景点/餐厅撞号。
     */
    public PlannerPoi hotelAsDepot(long hotelId) {
        Hotel h = hotelMapper.selectById(hotelId);
        if (h == null) {
            throw new com.oldtown.trip.common.BizException(404, "酒店不存在: " + hotelId);
        }
        return PlannerPoi.depot(PoiIds.hotel(h.getId()), h.getName(),
                h.getLng().doubleValue(), h.getLat().doubleValue());
    }

    /** 全部酒店（前端下拉用）。 */
    public List<Hotel> allHotels() {
        return hotelMapper.selectList(null);
    }

    /** 全部实验用例。 */
    public List<TestCase> allTestCases() {
        return testCaseMapper.selectList(null);
    }

    /** 站点首末班车表。 */
    public List<MetroStation> allMetroStations() {
        return metroStationMapper.selectList(null);
    }

    // ---------------- 转换 ----------------

    private PlannerPoi toPlannerPoi(Attraction a) {
        return new PlannerPoi(
                PoiIds.attraction(a.getId()), a.getName(),
                a.getLng().doubleValue(), a.getLat().doubleValue(),
                a.getOpenTime(), a.getCloseTime(),
                a.getVisitMinutes(),
                a.getTicketPrice() == null ? 0 : a.getTicketPrice().doubleValue(),
                a.getRating() == null ? 0 : a.getRating().doubleValue(),
                splitTags(a.getTags()));
    }

    private PlannerPoi toPlannerPoi(Restaurant r) {
        // 餐厅统一加"用餐"标签，让 MealPlanner 和前端都能识别
        List<String> tags = new java.util.ArrayList<>(splitTags(r.getTags()));
        tags.add(MealPlannerTags.TAG_MEAL);
        return new PlannerPoi(
                PoiIds.restaurant(r.getId()), r.getName(),
                r.getLng().doubleValue(), r.getLat().doubleValue(),
                r.getOpenTime(), r.getCloseTime(),
                // 用餐固定 60 分钟（需求书未指定，取常见值）
                60,
                r.getAvgCost() == null ? 0 : r.getAvgCost().doubleValue(),
                r.getRating() == null ? 0 : r.getRating().doubleValue(),
                List.copyOf(tags));
    }

    static List<String> splitTags(String tags) {
        if (tags == null || tags.isBlank()) {
            return List.of();
        }
        return Arrays.stream(tags.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    /** 避免 planner 包与 data 包互相引用，用餐标签常量在 data 侧再声明一份。 */
    static final class MealPlannerTags {
        static final String TAG_MEAL = "用餐";
    }
}
