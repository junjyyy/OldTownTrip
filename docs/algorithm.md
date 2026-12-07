# 算法设计

## 一句话

> 把一天的行程拆成三层：**酒店定 Depot** → **景点排顺序（TSP-TW）** → **餐厅插饭点**，
> 每一层都过一遍时间轴模拟器做硬约束校验。

## 为什么分层

标准的 TSP 只关心"走完所有点、路径最短"。真实行程有三类额外约束：

| 约束 | 类型 | 来源 |
| --- | --- | --- |
| 景点开放时间 | 硬 | 数据表 `open_time` / `close_time` |
| 地铁首末班 | 硬 | `metro_station` 表 + 高德 transit |
| 每日总时长 | 硬 | 用户设定 |
| 每日结束时刻 | 硬 | 用户设定 |
| 预算 | 软 | 只出建议不动路线 |
| 天气 | 软 | 只调优先级不硬过滤 |

如果不分层，这些约束全塞进一个 TSP 模型里，要么解不出来，要么解出来没法解释。
分层的好处是：

1. **可解释**：每个停留点都能说清"为什么在这儿"（`Stop.reason`）
2. **可降级**：某一层失败（比如餐厅全关门）不影响其他层
3. **可单测**：`planner/` 纯 Java，零外部依赖，`mvn test` 就能跑

## 三层结构

```
┌─────────────────────────────────────────┐
│ 第 0 层：酒店（Depot）                    │
│ 每天从这里出发，回到这里。不参与排序。      │
└─────────────────────────────────────────┘
                    ↓
┌─────────────────────────────────────────┐
│ 第 1 层：景点排序（TSP-TW）               │
│ 最近邻构造 + 2-opt 改进                   │
│ 每次交换都跑时间轴模拟，不可行即撤销        │
└─────────────────────────────────────────┘
                    ↓
┌─────────────────────────────────────────┐
│ 第 2 层：餐厅插入                         │
│ 午窗 11:00–13:30，晚窗 17:00–19:30        │
│ 就近选、营业时间必须覆盖、人均计入预算       │
└─────────────────────────────────────────┘
                    ↓
┌─────────────────────────────────────────┐
│ 校验：ConstraintChecker                  │
│ 硬约束不过 → 标红 + AI 解释冲突            │
│ 软约束不过 → 只出建议条                    │
└─────────────────────────────────────────┘
```

## 核心：TimelineSimulator

这是整个项目 80% 的难点所在。给定一个 POI 序列，推演时间轴：

```java
cursor = dailyStart
prev   = depot

for (poi : sequence) {
    leg    = matrix.between(prev, poi)          // 交通时间
    arrive = cursor.plusMinutes(leg.minutes())

    // 硬约束 1：地铁末班车
    if (leg.isMetro() && leg.lastDeparture() != null
        && arrive.isAfter(leg.lastDeparture())) return INFEASIBLE;

    // 早到就等开门
    start = max(arrive, poi.openTime())

    // 硬约束 2：逛不完
    if (start.plusMinutes(poi.visitMinutes()).isAfter(poi.closeTime()))
        return INFEASIBLE;

    leave  = start.plusMinutes(poi.visitMinutes())

    // 硬约束 3：超出每日结束时刻
    if (leave.isAfter(dailyEnd)) return INFEASIBLE;

    cursor = leave
    prev   = poi
}

// 硬约束 4：超出每日总时长
if (Duration.between(dailyStart, cursor).toMinutes() > maxDailyMinutes)
    return INFEASIBLE;
```

**关键设计**：这个模拟器既用来"算出一条路线的时刻表"，也用来"判断一个交换是否合法"。
2-opt 每次尝试交换 `i..j` 区间，先跑模拟，不可行就直接 `continue`，不浪费计算。

## 2-opt 的细节

```java
improve(seq):
  guard = 0
  while (guard++ < 100):
    improved = false
    for i in 0..n-2:
      for j in i+1..n-1:
        candidate = twoOptSwap(seq, i, j)      // 反转 i..j
        if (!simulator.isFeasible(depot, candidate, ...)) continue
        if (objective(candidate) < objective(seq) - EPS):
          seq = candidate
          improved = true
    if (!improved) break
  return seq
```

三个刻意的选择：

1. **`twoOptSwap` 是纯函数**（返回新列表，不改原列表）—— 便于单测，也不会出现
   "改了一半发现不可行、原列表已被破坏"的尴尬。
2. **`guard < 100` 上限** —— 防止病态输入下无限循环。正常数据几十轮就收敛。
3. **`objective = 交通分钟 + 等待分钟 × 0.5`** —— 等待也计入代价，
   否则算法会倾向于"早到干等"，用户体验差。

## 餐厅插入

餐厅不能参与 TSP 排序，因为它有自己的时间窗（饭点），而且一旦排进去会改变
后续所有景点的时间轴。所以做法是**在景点序列确定后插入**：

```java
insertMeals(depot, attractions, restaurants, ...):
  cursor = dailyStart
  prev   = depot
  out    = []

  for (attraction : attractions) {
      leg    = matrix.between(prev, attraction)
      arrive = cursor.plusMinutes(leg.minutes())

      // 如果到达这个景点的时间点会跨过饭点窗口，先插餐厅
      if (crossesMealWindow(cursor, arrive))
          out.add(pickRestaurant(...))

      out.add(attraction)
      cursor = leaveTime(attraction)
      prev   = attraction
  }
```

挑餐厅的规则：在半径内找 `营业时间覆盖当前时刻` + `人均 ≤ 预算 × 1.5` 的，
按距离排序取第一个能用。找不到就跳过这顿饭（不阻断行程）。

## 复杂度

| 步骤 | 复杂度 | 15 个景点实测 |
| --- | --- | --- |
| 最近邻构造 | O(n²) | < 5 ms |
| 2-opt（单轮） | O(n² × n) = 模拟器 O(n) | 20~80 ms |
| 2-opt（收敛） | 通常 3~8 轮 | 100~500 ms |
| 餐厅插入 | O(n × m) | < 10 ms |

15 个景点、5 个/天的规模下，整体在 **500 ms 内**完成 —— 这就是为什么生产路径不需要 OR-Tools（OR-Tools 仅作实验对照基线）。

## 测试覆盖

`backend/src/test/java/com/oldtown/trip/planner/core/` 下 33 个用例：

| 测试类 | 数量 | 覆盖什么 |
| --- | --- | --- |
| `FareCalculatorTest` | 7 | 票价分段边界（4/8/12/24 km）、APM 单一票制 |
| `TimelineSimulatorTest` | 9 | 正常日、早到等开门、逛不完、超时长、超结束、错过末班车、空序列 |
| `TspTwSolverTest` | 7 | 全排、跳窄窗、2-opt 拒绝不可行交换、偏好影响、纯函数交换 |
| `ItineraryAssemblerTest` | 10 | 单日含餐、两日不重复、每站有理由、偏好排序、雨天只建议、无餐厅 |

关键点：**这些测试不启动 Spring、不连数据库、不调外部 API**，
`mvn test` 秒级跑完。答辩现场断网也能证明算法是对的。

## 末班车约束的数据链路（一个真实踩过的坑）

约束代码写在 `TimelineSimulator` 里只有 3 行，但这条约束能不能生效，取决于 `Leg.lastDeparture()` 有没有值。项目早期这里是断的：

```java
// 旧代码：最后一个参数写死 null
return Leg.metro(metroMinutes, metroMeters, fare, null);
```

于是：

```java
if (leg.isMetro() && leg.lastDeparture() != null && cursor.isAfter(leg.lastDeparture()))
```

永远短路。**约束写对了、测试也全绿，但这条硬约束从未执行过一次**——因为让它执行所需的数据永远不存在。单元测试抓不到这种断裂：每个类单独看都是对的。

### 现在的链路

```
metro_station 表（18 条手工核对的首末班车）
        │  启动时一次性载入内存
        ▼
DbMetroTimetable implements MetroTimetable     ← planner 包内的接口，只依赖 JDK
        │  取坐标 800m 内站点中"最晚"的一班
        ▼
CachedTravelMatrix.lastDepartureFor(from, to, rideMinutes)
        │  末班车 - 车程 - 8 分钟（等车+进出站）
        ▼
Leg.metro(minutes, meters, fare, lastDeparture)   ← 不再是 null
        ▼
TimelineSimulator 的硬约束 1 真正生效
```

三个设计点值得说明：

1. **`MetroTimetable` 放在 `planner` 包里**，只依赖 JDK。planner 依然可以完全离线单测，红线没破。
2. **降级路径也补末班车**。原先只有"高德成功后改判地铁"这条路径会走到 `Leg.metro`，一旦高德挂掉走 Haversine 兜底，末班车又变回 null。现在 `withLastDeparture()` 给兜底地铁段也补上。
3. **缓存 Key 升到 v2**。旧格式（`minutes,meters,mode,fare,estimated`）没存末班车，命中旧缓存会退回 null 让约束再次失效；升版让旧缓存自然作废，不必手工 `FLUSHDB`。

### 防御测试

`MetroLastTrainIntegrationTest` 从矩阵构造一直断言到 `violations` 列表，不复用任何单测替身：

- `endToEndFlagsMissedLastTrain`：mock 高德返回"步行 90 分钟 / 9 公里" → 矩阵改判地铁 → 断言 `lastDeparture()` 非空 → 23:30 出发 → 断言 `feasible=false` 且 violations 含"末班车"。
- `daytimeUnaffected`：同样的距离，早上 9 点出发，断言不受影响（防止修过头把正常行程也卡死）。

## 附：高德字段解析的两个"静默失败"

这两处都不报错、不加日志、不影响启动，只让数据悄悄变成 null —— 是这类代码最阴的地方。

### 1. 读错节点名：`business` vs `biz_ext`

```java
// 错误写法（曾经的真实代码）
number(node.path("business"), "rating"),
number(node.path("business"), "cost")

// 正确写法
JsonNode ext = bizExt(node);          // biz_ext 优先，兼容老式 business
number(ext, "rating"),
number(ext, "cost"),
integer(ext, "star")
```

`JsonNode.path("business")` 找不到字段时返回 `MissingNode`（不是 null），
下游 `text()` 判 `isMissingNode()` 后返回 null —— 全程无异常、无日志。
后果：所有 POI 的评分和消费都是 null，前端表格大段空白。

**防御**：`AmapPoiParsingTest` 用真实接口返回的裁剪 JSON 锁住字段位置。

### 2. 酒店的价位档不能只看 cost

实测越秀—荔湾 4km 内 25 家住宿类 POI：

| 数据来源 | 有值的条数 |
|---|---|
| `biz_ext.cost` | **0 / 25** |
| `biz_ext.star` | 4 / 25 |
| 分类串里的星级字样 | 4 / 25 |

酒店没有"人均消费"这个概念，`cost` 恒为空数组。
单用 cost 会让全部酒店算不出价位，前端渲染成 `undefined`。

**解法：三级退化**

```java
static Integer priceLevelOf(Integer star, Double cost, String type) {
    if (star != null) return clamp(star, 1, 5);   // 最准
    if (cost != null) return levelByCost(cost);   // 民宿偶尔有
    return levelByType(type);                     // 兜底：从分类推断
}
```

分类推断的依据（高德住宿分类体系，越具体挂在越后面）：

| 分类三级标签 | 价位档 |
|---|---|
| 五星级宾馆 / 四星级宾馆 | 5 / 4 |
| 三星级宾馆 / 宾馆酒店（中性） | 3 |
| 经济型连锁酒店 / 住宿服务相关 / 公寓 | 2 |
| 旅馆招待所 / 民宿 / 青年旅舍 | 1 |

中性分类（裸的「宾馆酒店」）给中间档 3，比给 null 有用——前端至少能显示。
实在认不出才返回 null，前端显示「价位未知」。

**注意**：价位档只是给用户看的标签，**真正参与路径规划的只有经纬度**。
`PlannerPoi` 里根本没有价格字段。
