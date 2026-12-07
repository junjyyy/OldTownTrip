-- ============================================================
-- 广州老城核心区多约束分层行程规划系统 —— 数据库建表脚本
-- 数据库：oldtown_trip   字符集：utf8mb4
-- 用法：mysql -uroot -p oldtown_trip < schema.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS attraction (
    id            BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    poi_id        VARCHAR(32)  NULL COMMENT '高德 POI id，为空表示手工维护',
    name          VARCHAR(128) NOT NULL COMMENT '景点名称',
    lng           DECIMAL(10,6) NOT NULL COMMENT '经度 GCJ-02',
    lat           DECIMAL(10,6) NOT NULL COMMENT '纬度 GCJ-02',
    category      VARCHAR(32)  NOT NULL COMMENT '类别：历史文化/自然景观/城市地标/博物馆',
    open_time     TIME         NOT NULL COMMENT '开放时间',
    close_time    TIME         NOT NULL COMMENT '关闭时间',
    visit_minutes INT          NOT NULL DEFAULT 90 COMMENT '建议游览时长（分钟）',
    ticket_price  DECIMAL(8,2) NOT NULL DEFAULT 0 COMMENT '门票价（元）',
    tags          VARCHAR(255) NULL COMMENT '标签，逗号分隔',
    rating        DECIMAL(3,2) NULL COMMENT '评分 0~5',
    source        VARCHAR(32)  NOT NULL DEFAULT 'manual' COMMENT 'manual/amap',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_attraction_name (name),
    KEY idx_attraction_category (category)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='景点';

CREATE TABLE IF NOT EXISTS restaurant (
    id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    poi_id     VARCHAR(32)  NULL COMMENT '高德 POI id',
    name       VARCHAR(128) NOT NULL COMMENT '餐厅名称',
    lng        DECIMAL(10,6) NOT NULL COMMENT '经度 GCJ-02',
    lat        DECIMAL(10,6) NOT NULL COMMENT '纬度 GCJ-02',
    cuisine    VARCHAR(32)  NOT NULL COMMENT '菜系：粤菜/茶餐厅/小吃/西餐',
    avg_cost   DECIMAL(8,2) NOT NULL DEFAULT 50 COMMENT '人均消费（元）',
    open_time  TIME         NOT NULL COMMENT '营业开始',
    close_time TIME         NOT NULL COMMENT '营业结束',
    meal_slot  VARCHAR(16)  NOT NULL DEFAULT 'both' COMMENT 'lunch/dinner/both',
    tags       VARCHAR(255) NULL COMMENT '标签，逗号分隔',
    rating     DECIMAL(3,2) NULL COMMENT '评分',
    source     VARCHAR(32)  NOT NULL DEFAULT 'manual',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_restaurant_name (name),
    KEY idx_restaurant_cuisine (cuisine)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='餐厅';

CREATE TABLE IF NOT EXISTS hotel (
    id          BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    poi_id      VARCHAR(32)  NULL COMMENT '高德 POI id',
    name        VARCHAR(128) NOT NULL COMMENT '酒店名称',
    lng         DECIMAL(10,6) NOT NULL COMMENT '经度 GCJ-02',
    lat         DECIMAL(10,6) NOT NULL COMMENT '纬度 GCJ-02',
    price_level INT          NOT NULL DEFAULT 3 COMMENT '价位 1~5',
    tags        VARCHAR(255) NULL COMMENT '标签，逗号分隔',
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_hotel_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='酒店（每日 Depot，不参与 TSP）';

CREATE TABLE IF NOT EXISTS test_case (
    id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
    name       VARCHAR(64)  NOT NULL COMMENT '用例名',
    days       INT          NOT NULL DEFAULT 1 COMMENT '天数',
    budget     DECIMAL(10,2) NOT NULL DEFAULT 500 COMMENT '总预算（元）',
    companion  VARCHAR(16)  NOT NULL DEFAULT '朋友' COMMENT '同行类型',
    tags       VARCHAR(255) NULL COMMENT '偏好标签，逗号分隔',
    hotel_id   BIGINT       NOT NULL DEFAULT 1 COMMENT '酒店 id',
    expected   VARCHAR(255) NULL COMMENT '预期考察点说明',
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_test_case_name (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='实验用例';

CREATE TABLE IF NOT EXISTS plan_result (
    id             BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    case_id        BIGINT      NOT NULL COMMENT '测试用例 id',
    algorithm      VARCHAR(32) NOT NULL COMMENT 'manual/two_opt/ortools',
    itinerary_json LONGTEXT    NULL COMMENT '行程 JSON',
    metrics_json   TEXT        NULL COMMENT '指标 JSON',
    elapsed_ms     BIGINT      NOT NULL DEFAULT 0 COMMENT '求解耗时',
    feasible       TINYINT(1)  NOT NULL DEFAULT 0 COMMENT '是否可行',
    created_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_plan_result_case (case_id, algorithm)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='规划结果（对比实验数据）';

-- ============================================================
-- 地铁站点首末班车（手工建表，与高德 transit 返回值交叉核对）
-- 越秀—荔湾核心区十几个常用站
-- ============================================================
CREATE TABLE IF NOT EXISTS metro_station (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    station_name   VARCHAR(64) NOT NULL COMMENT '站点名',
    line_name      VARCHAR(32) NOT NULL COMMENT '线路名',
    first_train    TIME        NOT NULL COMMENT '首班车',
    last_train     TIME        NOT NULL COMMENT '末班车',
    lng            DECIMAL(10,6) NULL COMMENT '经度',
    lat            DECIMAL(10,6) NULL COMMENT '纬度',
    PRIMARY KEY (id),
    UNIQUE KEY uk_station_line (station_name, line_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='地铁站点首末班车';
