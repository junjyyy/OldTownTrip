package com.oldtown.trip.infra;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 应用级运行时开关。
 *
 * <p>{@code offline} 打开时，所有外部依赖（高德、天气、大模型）一律短路，
 * 交通矩阵退化为 Haversine 直线估算、天气返回空、AI 直接走规则引擎。
 * 用于答辩演示"断网/无 Key 系统照常出结果"，也用于离线演示环境。
 *
 * @param offline 离线模式（短路网络与 Redis）
 */
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private boolean offline = false;

    public boolean isOffline() {
        return offline;
    }

    public void setOffline(boolean offline) {
        this.offline = offline;
    }
}
