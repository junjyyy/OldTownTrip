package com.oldtown.trip.api;

import com.oldtown.trip.api.dto.HotelOption;
import com.oldtown.trip.common.ApiResponse;
import com.oldtown.trip.common.BizException;
import com.oldtown.trip.data.entity.Hotel;
import com.oldtown.trip.data.PoiRepository;
import com.oldtown.trip.infra.amap.AmapClient;
import com.oldtown.trip.infra.amap.AmapPoi;
import com.oldtown.trip.infra.amap.AmapProperties;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;

/**
 * 酒店候选接口。
 *
 * <p>为什么要有这个接口：数据库里只预置了 4 家酒店，作为 Depot 的选择面太窄。
 * 这里改成"数据库预置 + 高德实时搜索"两条腿：
 * <ul>
 *   <li>默认行为不变：只返回数据库那几条，前端下拉照旧；</li>
 *   <li>加 {@code live=true} 时额外调高德 {@code place/around} 搜周边酒店，
 *       搜到的按距离由近到远排；</li>
 *   <li>高德不可用（没配 Key / 配额超限 / 网络失败）时<b>只是少了 live 部分</b>，
 *       不会让整个接口失败——库里那几条照常返回。</li>
 * </ul>
 *
 * <p>高德的住宿服务 {@code types=100000}，坐标用越秀—荔湾中心点，半径默认 3 公里，
 * 单次最多 25 条（高德一页上限）。
 */
@Tag(name = "酒店候选", description = "数据库预置 + 高德实时搜索")
@RestController
@RequestMapping("/api/hotel")
public class HotelController {

    private static final Logger log = LoggerFactory.getLogger(HotelController.class);

    /** 高德分类码：住宿服务 */
    private static final String TYPE_HOTEL = "100000";

    private static final double CENTER_LNG = 113.2644;
    private static final double CENTER_LAT = 23.1291;

    private final PoiRepository repository;
    private final AmapClient amapClient;
    private final AmapProperties amapProperties;

    public HotelController(PoiRepository repository,
                           AmapClient amapClient,
                           AmapProperties amapProperties) {
        this.repository = repository;
        this.amapClient = amapClient;
        this.amapProperties = amapProperties;
    }

    /**
     * @param live   是否附带高德实时搜索的结果
     * @param radius 搜索半径（米），默认 3000
     * @param limit  live 结果条数上限，默认 15
     */
    @Operation(summary = "酒店候选列表", description = "live=true 时附带高德搜到的周边酒店")
    @GetMapping("/options")
    public ApiResponse<List<HotelOption>> options(
            @RequestParam(defaultValue = "false") boolean live,
            @RequestParam(defaultValue = "3000") int radius,
            @RequestParam(defaultValue = "15") int limit) {

        List<HotelOption> out = new ArrayList<>();

        // 1) 数据库预置的一定给
        for (Hotel h : repository.allHotels()) {
            out.add(HotelOption.ofDb(h.getId(), h.getName(),
                    h.getLng().doubleValue(), h.getLat().doubleValue(),
                    h.getPriceLevel(), h.getTags()));
        }

        // 2) live 且配了 Key，才去问高德
        if (live && amapProperties.hasKey()) {
            try {
                List<AmapPoi> pois = amapClient.searchAround(
                        CENTER_LNG, CENTER_LAT, radius, TYPE_HOTEL, Math.min(limit, 25));
                for (AmapPoi p : pois) {
                    // 名称重复的（比如高德也搜到"白天鹅宾馆"）跳过，避免下拉里出现两条一样的
                    boolean dup = out.stream()
                            .anyMatch(o -> o.name().equals(p.name()));
                    if (dup) {
                        continue;
                    }
                    // 酒店的价位档以星级为准。
                    // 高德的 hotel 在 biz_ext.cost 里永远是空数组（酒店没有"人均消费"），
                    // 用 cost 判断会让每一条都是 null，前端只能显示 undefined。
                    Integer level = priceLevelOf(p.star(), p.cost(), p.type());
                    out.add(HotelOption.ofAmap(p.name(), p.lng(), p.lat(), level,
                            hotelTag(p)));
                }
            } catch (BizException e) {
                // 没 Key / 配额超限 / QPS 超限 → 只记日志，不影响库里的结果
                log.warn("高德酒店搜索失败，仅返回数据库预置：{}", e.getMessage());
            } catch (Exception e) {
                log.warn("高德酒店搜索异常，仅返回数据库预置", e);
            }
        }

        return ApiResponse.ok(out);
    }

    /**
     * 酒店的价位档：<b>星级 → 人均消费 → 分类推断</b>，逐级退化。
     *
     * <h3>为什么要这么绕</h3>
     * <p>实测高德住宿类 POI（2026-11，越秀—荔湾 4km 内 25 条）：
     * <ul>
     *   <li>{@code biz_ext.cost} <b>全部是空数组</b>——酒店没有"人均消费"这个概念；</li>
     *   <li>{@code biz_ext.star} <b>只有 4 条有值</b>，且全是"四星级宾馆"这类；</li>
     *   <li>剩下 21 条（宾馆酒店 / 旅馆招待所 / 住宿服务相关）连 star 都没有。</li>
     * </ul>
     * <p>所以单靠 star 会有 84% 的酒店算不出价位（前端一片 undefined）。
     * 只能再退一步看分类：高德的三级分类本身就带价位含义。
     *
     * <p>档位与数据库 {@code price_level} 一致：1 经济、3 中等、5 高档。
     * 这只是给前端一个直观标签，<b>真正参与路径规划的只有经纬度</b>。
     *
     * @param star 星级，如 5；null 表示高德没给
     * @param cost 人均消费；酒店通常为 null，民宿/公寓偶尔有
     * @param type 高德分类串，如「住宿服务;宾馆酒店;四星级宾馆」
     * @return 1~5；实在推断不出时才返回 null
     */
    static Integer priceLevelOf(Integer star, Double cost, String type) {
        if (star != null) {
            // 二星及以下按经济型算；高德偶尔给 0，也归到 1
            return Math.max(1, Math.min(5, star));
        }
        if (cost != null) {
            return priceLevelOfCost(cost);
        }
        return priceLevelByType(type);
    }

    /**
     * 从高德分类推断价位档。
     *
     * <p>依据是高德自己的住宿分类体系（越具体的挂在越后面）：
     * <pre>
     *   五/四星级宾馆 → 4~5    三星级宾馆 → 3
     *   经济型连锁酒店 → 2      旅馆招待所 / 民宿 → 1~2
     *   宾馆酒店 / 住宿服务相关 → 3（中性，不瞎猜）
     * </pre>
     *
     * @return 1~5；分类为空或不认识时返回 null
     */
    static Integer priceLevelByType(String type) {
        if (type == null || type.isBlank()) {
            return null;
        }
        if (type.contains("五星")) {
            return 5;
        }
        if (type.contains("四星")) {
            return 4;
        }
        if (type.contains("三星")) {
            return 3;
        }
        if (type.contains("二星")) {
            return 2;
        }
        if (type.contains("经济型") || type.contains("快捷")) {
            return 2;
        }
        if (type.contains("青年旅舍") || type.contains("招待所")
                || type.contains("民宿") || type.contains("旅馆")) {
            return 1;
        }
        if (type.contains("公寓") || type.contains("住宿服务相关")) {
            return 2;
        }
        // 「宾馆酒店」这种没有修饰的中性分类：给中间档，比给 null 有用
        if (type.contains("宾馆酒店") || type.contains("酒店")) {
            return 3;
        }
        return null;
    }

    /** 给前端显示的副标题：星级 + 分类，如「四星 · 宾馆酒店」。 */
    static String hotelTag(AmapPoi p) {
        String kind = "住宿";
        String type = p.type();
        if (type != null && !type.isBlank()) {
            // type 形如「住宿服务;宾馆酒店;四星级宾馆|餐饮服务;...」，取主分类的最后一段
            String main = type.split("\\|")[0];
            String[] segs = main.split(";");
            if (segs.length > 0 && !segs[segs.length - 1].isBlank()) {
                kind = segs[segs.length - 1];
            }
        }
        return kind;
    }

    /**
     * 人均消费（元）→ 价位档 1~5（仅当拿不到星级时使用）。
     */
    static int priceLevelOfCost(double cost) {
        if (cost < 200) {
            return 1;
        }
        if (cost < 400) {
            return 2;
        }
        if (cost < 700) {
            return 3;
        }
        if (cost < 1200) {
            return 4;
        }
        return 5;
    }
}
