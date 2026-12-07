package com.oldtown.trip.api;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 酒店价位档映射的单测。
 *
 * <p>锁住的 bug：原先只用 {@code cost} 算价位，而高德住宿类 POI 的
 * {@code biz_ext.cost} 恒为空数组 → 每条活的酒店都是 {@code priceLevel=null}
 * → 前端渲染成 undefined。现在以星级为主、消费为备。
 */
class HotelPriceLevelTest {

    @Test
    @DisplayName("有星级就用星级")
    void starTakesPriority() {
        assertEquals(5, HotelController.priceLevelOf(5, null, null));
        assertEquals(4, HotelController.priceLevelOf(4, null, null));
        assertEquals(2, HotelController.priceLevelOf(2, null, null));
    }

    @Test
    @DisplayName("没星级才退回人均消费")
    void fallsBackToCost() {
        assertEquals(1, HotelController.priceLevelOf(null, 150.0, null));
        assertEquals(2, HotelController.priceLevelOf(null, 300.0, null));
        assertEquals(3, HotelController.priceLevelOf(null, 500.0, null));
        assertEquals(4, HotelController.priceLevelOf(null, 900.0, null));
        assertEquals(5, HotelController.priceLevelOf(null, 2000.0, null));
    }

    @Test
    @DisplayName("两者都没有时返回 null，让前端显示「未知」而不是 undefined")
    void returnsNullWhenNothingKnown() {
        assertNull(HotelController.priceLevelOf(null, null, null));
    }

    @Test
    @DisplayName("星级优先于消费：民宿标了五星、消费很低，仍按五星算")
    void starWinsEvenWhenCostDiffers() {
        assertEquals(5, HotelController.priceLevelOf(5, 100.0, null));
    }

    @Test
    @DisplayName("没有星级和消费时，从高德分类推断价位")
    void infersFromAmapType() {
        // 实测：84% 的高德酒店既没 star 也没 cost，只能靠分类
        assertEquals(5, HotelController.priceLevelOf(null, null, "住宿服务;宾馆酒店;五星级宾馆"));
        assertEquals(4, HotelController.priceLevelOf(null, null, "住宿服务;宾馆酒店;四星级宾馆"));
        assertEquals(3, HotelController.priceLevelOf(null, null, "住宿服务;宾馆酒店;三星级宾馆"));
        assertEquals(2, HotelController.priceLevelOf(null, null, "住宿服务;宾馆酒店;经济型连锁酒店"));
        assertEquals(1, HotelController.priceLevelOf(null, null, "住宿服务;旅馆招待所;旅馆招待所"));
        assertEquals(2, HotelController.priceLevelOf(null, null, "住宿服务;住宿服务相关;住宿服务相关"));
        // 中性分类给中间档，比给 null 有用
        assertEquals(3, HotelController.priceLevelOf(null, null, "住宿服务;宾馆酒店;宾馆酒店"));
    }

    @Test
    @DisplayName("分类也认不出时才返回 null")
    void unknownTypeGivesNull() {
        assertNull(HotelController.priceLevelOf(null, null, "餐饮服务;餐饮相关场所;餐饮相关"));
        assertNull(HotelController.priceLevelOf(null, null, ""));
    }

    @Test
    @DisplayName("星级被夹在 1~5，越界值不会漏出去")
    void clampsOutOfRangeStar() {
        assertEquals(5, HotelController.priceLevelOf(8, null, null));
        assertEquals(1, HotelController.priceLevelOf(0, null, null));
    }
}
