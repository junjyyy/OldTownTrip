package com.oldtown.trip.infra.amap;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 高德开放平台「Web 服务」配置。
 *
 * <p>Key 只允许出现在环境变量 AMAP_WEB_KEY 或 application-local.yml（已被 .gitignore 忽略）里，
 * 绝不能提交到仓库。
 */
@Data
@ConfigurationProperties(prefix = "amap")
public class AmapProperties {

    /** Web 服务 Key，留空则相关接口返回可读错误 */
    private String key;

    /** 高德网关地址 */
    private String baseUrl = "https://restapi.amap.com";

    private int connectTimeoutMs = 3000;

    private int readTimeoutMs = 5000;

    /** 默认行政区划：440100 = 广州市（440103 荔湾 / 440104 越秀） */
    private String defaultAdcode = "440100";

    public boolean hasKey() {
        return key != null && !key.isBlank();
    }
}
