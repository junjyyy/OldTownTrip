package com.oldtown.trip.data;

import com.oldtown.trip.planner.model.PlannerPoi;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 POI id 命名空间隔离。
 *
 * <p>背景：{@code attraction} / {@code restaurant} / {@code hotel} 三张表的自增主键
 * 各自从 1 开始，数值重叠。而 {@code PlannerPoi.id()} 在上层被用来判断"是否同一个点"：
 * <ul>
 *   <li>{@code CachedTravelMatrix.between} 开头 {@code if (from.id() == to.id()) return Leg.walk(1, 0)}</li>
 *   <li>{@code MealPlanner.pickRestaurant} 里 {@code already.stream().anyMatch(p -> p.id() == r.id())}</li>
 *   <li>{@code ItineraryAssembler} 跨天去重 {@code used.contains(p.id())}</li>
 * </ul>
 * 若陈家祠（景点 id=1）与陶陶居（餐厅 id=1）撞号，会同时出现：两地被算成 0 米、
 * 吃过景点就选不到同号餐厅、跨天去重白白多排掉一个景点。
 *
 * <p>本测试锁定修复后的行为：三张表的 id 落在互不重叠的区间。
 */
class PoiIdCollisionTest {

    private static final LocalTime OPEN = LocalTime.of(9, 0);
    private static final LocalTime CLOSE = LocalTime.of(18, 0);

    @Test
    @DisplayName("不同表的同号主键，映射后必须不相等")
    void sameDbIdDifferentTablesGetDifferentPoiIds() {
        long attraction = PoiIds.attraction(1);
        long restaurant = PoiIds.restaurant(1);
        long hotel = PoiIds.hotel(1);

        assertNotEquals(attraction, restaurant, "景点1 与 餐厅1 撞号了");
        assertNotEquals(attraction, hotel, "景点1 与 酒店1 撞号了");
        assertNotEquals(restaurant, hotel, "餐厅1 与 酒店1 撞号了");
    }

    @Test
    @DisplayName("同一张表的 id 保持相对顺序，且可还原")
    void roundTripPreservesDbId() {
        for (long dbId : new long[]{1, 2, 15, 25, 999_999}) {
            assertEquals(dbId, PoiIds.toDbId(PoiIds.attraction(dbId)));
            assertEquals(dbId, PoiIds.toDbId(PoiIds.restaurant(dbId)));
            assertEquals(dbId, PoiIds.toDbId(PoiIds.hotel(dbId)));
        }
    }

    @Test
    @DisplayName("修复后：陈家祠与陶陶居不再被当成同一个点")
    void chenjiaciAndTaotaojuAreDifferentPoints() {
        PlannerPoi chenjiaci = new PlannerPoi(PoiIds.attraction(1), "陈家祠",
                113.245514, 23.129118, OPEN, CLOSE, 90, 10, 4.6, List.of("历史文化"));
        PlannerPoi taotaoju = new PlannerPoi(PoiIds.restaurant(1), "陶陶居",
                113.244777, 23.116673, OPEN, CLOSE, 60, 120, 4.4, List.of("美食", "用餐"));

        assertNotEquals(chenjiaci.id(), taotaoju.id());

        // 这就是 CachedTravelMatrix.between 的第一行判断
        boolean treatedAsSamePoint = chenjiaci.id() == taotaoju.id();
        assertFalse(treatedAsSamePoint, "两地相距约 1.4km，不能被当成同一个点");
    }

    @Test
    @DisplayName("修复后：吃过陈家祠不影响选陶陶居")
    void eatingAttractionDoesNotBlockRestaurant() {
        PlannerPoi chenjiaci = new PlannerPoi(PoiIds.attraction(1), "陈家祠",
                113.245514, 23.129118, OPEN, CLOSE, 90, 10, 4.6, List.of("历史文化"));
        PlannerPoi taotaoju = new PlannerPoi(PoiIds.restaurant(1), "陶陶居",
                113.244777, 23.116673, OPEN, CLOSE, 60, 120, 4.4, List.of("美食", "用餐"));

        List<PlannerPoi> already = List.of(chenjiaci);
        boolean consideredUsed = already.stream().anyMatch(p -> p.id() == taotaoju.id());
        assertFalse(consideredUsed, "陶陶居不该因为陈家祠用过 id=1 而被跳过");
    }

    @Test
    @DisplayName("修复后：跨天去重不会把餐厅占用的名额算到景点头上")
    void usedSetDoesNotCollapseAcrossTables() {
        Set<Long> used = new HashSet<>();
        used.add(PoiIds.attraction(1));
        used.add(PoiIds.restaurant(1));
        assertEquals(2, used.size(), "两个不同的地点应占用两个名额");
    }

    @Test
    @DisplayName("自定义点：同坐标得到同 id，不同坐标得到不同 id")
    void customIdIsStableForSameCoordinate() {
        long a = PoiIds.custom(113.245514, 23.129118);
        long b = PoiIds.custom(113.245514, 23.129118);
        long c = PoiIds.custom(113.324524, 23.106400);

        assertEquals(a, b, "同坐标必须得到同一个 id，否则去重失效");
        assertNotEquals(a, c);
        assertTrue(PoiIds.isCustom(a));
        assertTrue(a >= PoiIds.CUSTOM_BASE);
    }

    @Test
    @DisplayName("自定义区间与三张表的区间不重叠")
    void customRangeDoesNotOverlap() {
        assertTrue(PoiIds.custom(113.0, 23.0) >= PoiIds.CUSTOM_BASE);
        assertTrue(PoiIds.hotel(999_999) < PoiIds.CUSTOM_BASE);
        assertFalse(PoiIds.isCustom(PoiIds.attraction(1)));
        assertFalse(PoiIds.isCustom(PoiIds.restaurant(1)));
        assertFalse(PoiIds.isCustom(PoiIds.hotel(1)));
    }
}
