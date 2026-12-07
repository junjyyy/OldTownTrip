package com.oldtown.trip.infra.weather;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 天气接口配置。
 *
 * <p>需求书要求：主路径走广东应急气象开放接口 open.gd121.cn（城市代码 440100），
 * 备选 Open-Meteo（无需 Key）。两者都失败时天气软约束直接跳过，不阻断规划。
 */
@ConfigurationProperties(prefix = "weather")
public class WeatherProperties {

    /** 主 provider：gd121 / open-meteo / none */
    private String provider = "open-meteo";

    /** 广东应急气象的 key（open.gd121.cn 需要申请） */
    private String gd121Key = "";

    /** 城市代码，广州 = 440100 */
    private String cityCode = "440100";

    private String gd121BaseUrl = "https://open.gd121.cn";

    private String openMeteoBaseUrl = "https://api.open-meteo.com";

    /** 广州中心点，Open-Meteo 用它查天气 */
    private double latitude = 23.1291;

    private double longitude = 113.2644;

    private int connectTimeoutMs = 3000;

    private int readTimeoutMs = 5000;

    /** 是否启用天气（答辩证可以关掉做对比） */
    private boolean enabled = true;

    public String getProvider() {
        return provider;
    }

    public void setProvider(String provider) {
        this.provider = provider;
    }

    public String getGd121Key() {
        return gd121Key;
    }

    public void setGd121Key(String gd121Key) {
        this.gd121Key = gd121Key;
    }

    public String getCityCode() {
        return cityCode;
    }

    public void setCityCode(String cityCode) {
        this.cityCode = cityCode;
    }

    public String getGd121BaseUrl() {
        return gd121BaseUrl;
    }

    public void setGd121BaseUrl(String gd121BaseUrl) {
        this.gd121BaseUrl = gd121BaseUrl;
    }

    public String getOpenMeteoBaseUrl() {
        return openMeteoBaseUrl;
    }

    public void setOpenMeteoBaseUrl(String openMeteoBaseUrl) {
        this.openMeteoBaseUrl = openMeteoBaseUrl;
    }

    public double getLatitude() {
        return latitude;
    }

    public void setLatitude(double latitude) {
        this.latitude = latitude;
    }

    public double getLongitude() {
        return longitude;
    }

    public void setLongitude(double longitude) {
        this.longitude = longitude;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
}
