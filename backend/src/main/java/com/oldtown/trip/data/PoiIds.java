package com.oldtown.trip.data;

/**
 * POI 的全局 id 命名空间。
 *
 * <p><b>为什么需要这个类</b>：{@code attraction}、{@code restaurant}、{@code hotel}
 * 三张表的自增主键各自从 1 开始，数值天然重叠。而 {@code PlannerPoi.id()} 在上层
 * 承担了两个职责：
 * <ul>
 *   <li>判断"是不是同一个点"（{@code CachedTravelMatrix.between} 里 {@code from.id() == to.id()}）；</li>
 *   <li>跨天去重、一天内不重复吃饭（{@code ItineraryAssembler} / {@code MealPlanner}）。</li>
 * </ul>
 * 一旦"景点 id=1（陈家祠）"和"餐厅 id=1（陶陶居）"撞号，就会同时出现三个错误：
 * 两地之间被算成 0 米、吃过景点就再也选不到同号餐厅、跨天去重白白多排掉一个景点。
 *
 * <p><b>解决方式</b>：在数据层出口（{@link PoiRepository}）给每张表的 id 加一个区间基址，
 * 使三张表的 id 落在互不重叠的区间里。这样 {@code planner} 包完全不用改——它只要求
 * id 唯一，本来就不该知道 id 来自哪张表。
 *
 * <pre>
 *   景点     1_000_001 ~ 1_999_999
 *   餐厅     2_000_001 ~ 2_999_999
 *   酒店     3_000_001 ~ 3_999_999
 *   自定义点 4_000_001 ~ 4_999_999（高德搜到、不在库里的酒店等）
 * </pre>
 *
 * <p>注意：这是<b>内部 id</b>，不对外暴露为数据库主键。前端的酒店下拉仍然用数据库 id，
 * 由 {@code PlanService} 在出口处自行转换。
 */
public final class PoiIds {

    /** 景点区间基址 */
    public static final long ATTR_BASE = 1_000_000L;
    /** 餐厅区间基址 */
    public static final long REST_BASE = 2_000_000L;
    /** 酒店区间基址 */
    public static final long HOTEL_BASE = 3_000_000L;
    /** 非数据库来源（如高德实时搜索）的基址 */
    public static final long CUSTOM_BASE = 4_000_000L;

    private PoiIds() {
    }

    public static long attraction(long dbId) {
        return ATTR_BASE + dbId;
    }

    public static long restaurant(long dbId) {
        return REST_BASE + dbId;
    }

    public static long hotel(long dbId) {
        return HOTEL_BASE + dbId;
    }

    /**
     * 给"不在数据库里"的点造一个稳定 id：同样的经纬度永远得到同样的 id，
     * 这样同一次规划里重复出现能正确识别为同一个点。
     */
    public static long custom(double lng, double lat) {
        long h = Double.hashCode(Math.round(lng * 1_000_000) * 31L + Math.round(lat * 1_000_000));
        return CUSTOM_BASE + Math.floorMod(h, 1_000_000L);
    }

    /** 是否是自定义来源的点。 */
    public static boolean isCustom(long id) {
        return id >= CUSTOM_BASE && id < CUSTOM_BASE + 1_000_000L;
    }

    /** 还原成数据库主键（仅对三张表的 POI 有意义）。 */
    public static long toDbId(long id) {
        if (id >= ATTR_BASE && id < REST_BASE) {
            return id - ATTR_BASE;
        }
        if (id >= REST_BASE && id < HOTEL_BASE) {
            return id - REST_BASE;
        }
        if (id >= HOTEL_BASE && id < CUSTOM_BASE) {
            return id - HOTEL_BASE;
        }
        return id;
    }
}
