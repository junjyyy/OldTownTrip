package com.oldtown.trip.infra.amap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.oldtown.trip.infra.AppProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 高德 POI 字段解析的单测。
 *
 * <p>这个测试锁住一个曾经真实存在、且<b>完全没有报错</b>的 bug：
 * 代码读的是 {@code business} 节点，而高德实际给的是 {@code biz_ext}。
 * {@code JsonNode.path("business")} 找不到时返回 MissingNode，
 * {@code text()} 安静地返回 null —— 于是所有 POI 的 rating 和 cost 恒为 null，
 * 前端显示空白，后端日志一句警告都没有。
 *
 * <p>样例 JSON 是真实接口返回的裁剪版（2026-11 实测）。
 */
class AmapPoiParsingTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    @DisplayName("biz_ext 里的 rating/cost/star 要被读出来，不是 null")
    void readsBizExtFields() throws Exception {
        // 真实返回：四星级酒店，cost 是空数组（酒店没有人均消费），star 有值
        String json = """
                {"id":"B00140SY1A","name":"广东迎宾馆",
                 "type":"住宿服务;宾馆酒店;四星级宾馆|餐饮服务;餐饮相关场所;餐饮相关",
                 "typecode":"100103|050000","address":"解放北路603号","adname":"越秀区",
                 "tel":"020-83332950","location":"113.261321,23.128486",
                 "biz_ext":{"cost":[],"star":"5","rating":"4.7","lowest_price":[]}}
                """;
        AmapPoi poi = parse(json);

        assertEquals("广东迎宾馆", poi.name());
        assertEquals(4.7, poi.rating(), 0.001);
        assertNull(poi.cost(), "酒店 cost 是空数组，应当是 null 而不是 0");
        assertEquals(5, poi.star());
    }

    @Test
    @DisplayName("景点 rating 为空数组时返回 null，不抛异常")
    void handlesEmptyRatingArray() throws Exception {
        // 陈家祠的真实返回：biz_ext 里三个字段全是空数组
        String json = """
                {"id":"B00140M4VY","name":"陈家祠","type":"风景名胜;风景名胜;文物古迹",
                 "location":"113.245514,23.129118",
                 "biz_ext":{"cost":[],"opentime2":[],"rating":[],"open_time":[]}}
                """;
        AmapPoi poi = parse(json);

        assertNull(poi.rating());
        assertNull(poi.cost());
        assertNull(poi.star());
    }

    @Test
    @DisplayName("老式 business 节点仍然兼容")
    void stillSupportsLegacyBusinessNode() throws Exception {
        String json = """
                {"id":"X1","name":"老接口POI","location":"113.25,23.13",
                 "business":{"rating":"4.2","cost":"88.00"}}
                """;
        AmapPoi poi = parse(json);

        assertEquals(4.2, poi.rating(), 0.001);
        assertEquals(88.0, poi.cost(), 0.001);
    }

    @Test
    @DisplayName("biz_ext 优先于 business（两个都有时用新的）")
    void bizExtWinsOverBusiness() throws Exception {
        String json = """
                {"id":"X2","name":"两者都有","location":"113.25,23.13",
                 "business":{"rating":"1.0","cost":"1.00"},
                 "biz_ext":{"rating":"4.9","cost":"199.00","star":"5"}}
                """;
        AmapPoi poi = parse(json);

        assertEquals(4.9, poi.rating(), 0.001);
        assertEquals(199.0, poi.cost(), 0.001);
        assertEquals(5, poi.star());
    }

    @Test
    @DisplayName("两个节点都没有时全为 null，不抛异常")
    void noBusinessNodeAtAll() throws Exception {
        String json = """
                {"id":"X3","name":"啥都没有","location":"113.25,23.13"}
                """;
        AmapPoi poi = parse(json);

        assertNull(poi.rating());
        assertNull(poi.cost());
        assertNull(poi.star());
    }

    /** 借 AmapClient 的私有解析路径：用反射调 toPoi，避免为了测试把私有方法公开 */
    private static AmapPoi parse(String json) throws Exception {
        AmapProperties props = new AmapProperties();
        AppProperties app = new AppProperties();
        AmapClient client = new AmapClient(props, MAPPER, app);

        var m = AmapClient.class.getDeclaredMethod("toPoi", JsonNode.class);
        m.setAccessible(true);
        return (AmapPoi) m.invoke(client, MAPPER.readTree(json));
    }
}
