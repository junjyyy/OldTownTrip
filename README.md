# 广州老城多约束分层行程规划系统

基于 Spring Boot 3.5 + Vue 3 的广州老城核心区（越秀—荔湾）**多约束分层行程规划系统**。

> 不是旅游 App，是一个带约束的路径优化问题：**多约束 + 分层 + 可评估**。
>
> 当前进度：**主体功能全部完成**。可以不配任何 API Key 跑通全流程（降级路径完整）。

## 现在还剩什么

代码全部写完了，**只剩填 Key**。三个 Key 都是可选的，不填也能跑：

| 变量 | 不填的后果 | 填了的变化 |
|---|---|---|
| `AMAP_WEB_KEY` | 交通时间用直线距离 × 1.3/1.2 估算，标注「估算值」 | 真实路径、真实里程、真实首末班车 |
| `DEEPSEEK_API_KEY` | `aiProviderEffective` 显示 `rule-based`，偏好靠关键词规则 | 自然语言理解明显更准（尤其是模糊表述） |
| `VITE_AMAP_JS_KEY` | 不显示地图，其余功能正常 | 行程页显示真实地图折线与 Marker |
| `OFFLINE` | 设为 `true` 时短路高德/天气/AI/Redis，全程本地估算 | 无需联网即可演示（答辩兜底开关） |

填法见 [§三 外部 API 配置](#三外部-api-配置可选不配也能跑)。

---


## 快速开始

```bash
# 1. 建库灌数据（只需一次）
cd backend/src/main/resources/db
"/c/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe" -uroot -pqwertyuiop --default-character-set=utf8mb4 oldtown_trip -e "source schema.sql"
"/c/Program Files/MySQL/MySQL Server 8.0/bin/mysql.exe" -uroot -pqwertyuiop --default-character-set=utf8mb4 oldtown_trip -e "source data.sql"

# 2. 起后端（注意用 JAVA_HOME 里的 java，PATH 首个是 JDK 8）
cd backend
mvn -Dmaven.repo.local='D:\java\project\OldTownTrip\.m2repo' -DskipTests package
"$JAVA_HOME/bin/java.exe" -jar target/oldtown-trip-0.0.1-SNAPSHOT.jar

# 3. 起前端
cd frontend
npm install --cache .npm-cache --no-audit --no-fund --ignore-scripts
npx vite

# 4. 打开 http://localhost:5173  （必须 localhost，不要 127.0.0.1）
```

---

## 一、目录结构

```
OldTownTrip/
├── 项目.txt                      # 需求书原文
├── README.md
├── docs/
│   ├── algorithm.md              # 算法设计（分层/TSP-TW/模拟器/复杂度）
│   ├── ortools-baseline.md       # 为什么 OR-Tools 不进生产路径
│   └── defense-script.md         # 答辩演示脚本 + 预判问题
├── backend/                      # Spring Boot 3.5.16 + Java 21
│   └── src/main/
│       ├── java/com/oldtown/trip/
│       │   ├── api/              # HTTP 接口层
│       │   │   ├── PlanController.java        # 行程规划（主接口）
│       │   │   ├── DataController.java        # 静态数据查询
│       │   │   ├── ExperimentController.java  # 对比实验
│       │   │   ├── AdminController.java       # 运维 / 缓存 / 探针
│       │   │   ├── AmapController.java        # 高德 POI 搜索
│       │   │   └── HealthController.java
│       │   ├── planner/          # ★ 算法核心（纯 Java，零外部依赖）
│       │   │   ├── model/        # PlannerPoi / Leg / Stop / Itinerary / ...
│       │   │   └── core/
│       │   │       ├── TimelineSimulator.java  # 时间轴推演（项目 80% 难点）
│       │   │       ├── TspTwSolver.java        # 最近邻 + 2-opt
│       │   │       ├── MealPlanner.java        # 餐厅插入
│       │   │       ├── ItineraryAssembler.java # 分层拼装
│       │   │       ├── ConstraintChecker.java  # 硬/软约束分离
│       │   │       ├── FareCalculator.java     # 广州地铁阶梯票价
│       │   │       └── TravelMatrix.java       # 距离矩阵接口 + Haversine 兜底
│       │   ├── plan/             # 编排层：把各层串起来
│       │   ├── infra/
│       │   │   ├── amap/         # 高德 Web 服务封装
│       │   │   ├── routing/      # Caffeine + Redis 两级缓存
│       │   │   └── weather/      # Open-Meteo / 广东气象
│       │   ├── ai/               # AI 层（双 provider + 规则降级）
│       │   │   ├── llm/          # DeepSeek / Qwen / 抽象基类
│       │   │   └── rule/         # 规则引擎（AI 挂了用它）
│       │   ├── data/             # MyBatis-Plus 实体 / Mapper / Repository
│       │   └── experiment/       # 对比实验执行器
│       └── resources/
│           ├── application.yml
│           └── db/{schema.sql,data.sql}
└── frontend/                     # Vue 3.5.45 + Vite 7.3.8 + Element Plus 2.14.8
    └── src/
        ├── views/
        │   ├── PlanView.vue        # 偏好输入 + 时间轴 + 地图
        │   ├── DataView.vue        # 知识库浏览
        │   └── ExperimentView.vue  # 对比实验 + 图表
        ├── router/
        └── api/
```

**红线**：`planner/` 不允许 import 任何 `amap` / `ai` / Spring 的东西。
它只吃 `List<PlannerPoi>` + `TravelMatrix`，吐 `Itinerary`。
守住这条，阶段 2 的 JUnit 才跑得通、答辩才敢断网演示。

---

## 二、环境要求（本机已确认）

| 组件 | 版本 / 位置 | 说明 |
|---|---|---|
| JDK | 21.0.1，`JAVA_HOME=D:\java\javaJDK21` | ⚠️ PATH 首位是 JDK 8，见"已知坑" |
| Maven | 3.9.16，`D:\java\apache-maven-3.9.16` | 已配 aliyun 镜像 |
| Node | v24.19.0 / npm 11.17.0 | npm 需用国内镜像 + 特殊参数 |
| MySQL | 8.0.21，端口 3306 | 库 `oldtown_trip`；root / qwertyuiop |
| Redis | 端口 **6380**（不是 6379） | 密码 123456 |

---

## 三、外部 API 配置（可选，不配也能跑）

全部通过环境变量注入，**不写进代码**。

| 变量 | 用途 | 不配的后果 |
|---|---|---|
| `AMAP_WEB_KEY` | 高德 Web 服务 Key（POI + 路径规划） | 交通时间用 Haversine 直线距离估算，标注"估算值" |
| `VITE_AMAP_JS_KEY` | 高德 Web 端 JS API Key（地图渲染） | 不显示地图，行程照常可用 |
| `VITE_AMAP_SECURITY_CODE` | 高德 JS API 安全密钥 | 同上 |
| `DEEPSEEK_API_KEY` | DeepSeek | 偏好解析降级为规则引擎 |
| `DASHSCOPE_API_KEY` | 通义千问（备 provider） | 同上 |
| `AI_PROVIDER` | `deepseek` / `qwen` / `rule` | 默认 deepseek |
| `WEATHER_PROVIDER` | `open-meteo`（免 Key）/ `gd121` | 默认 open-meteo，免 Key |
| `GD121_KEY` | 广东应急气象 | 仅当 provider=gd121 时需要 |
| `OFFLINE` | 离线开关，`true` 时短路高德/天气/AI/Redis | 默认 false |

### 配置方式（三选一）

**方式 A：环境变量**（推荐，答辩最稳）

```bash
# Windows PowerShell
$env:AMAP_WEB_KEY = "你的Key"
$env:DEEPSEEK_API_KEY = "sk-xxx"
```

**方式 B：application-local.yml**

复制 `backend/src/main/resources/application-local.yml.example` 为 `application-local.yml`，
填入 Key，然后用 `--spring.profiles.active=local` 启动。
（该文件已在 `.gitignore` 中，不会提交）

**方式 C：前端 `.env.local`**

```
VITE_AMAP_JS_KEY=你的JS_API_Key
VITE_AMAP_SECURITY_CODE=你的安全密钥
```

### 高德 Key 申请要点

1. 去 [高德开放平台](https://lbs.amap.com/) → 控制台 → 应用管理 → 创建应用
2. 添加 Key 时**选两个类型**：
   - **Web 服务**（给后端用，无域名限制）
   - **Web 端 (JS API)**（给前端用，**必须绑 `localhost` 到白名单**，否则地图加载失败）
3. JS API 2.0 还要求配**安全密钥**（securityJsCode），在 Key 详情页能看到

---

## 四、接口一览

启动后打开 <http://localhost:8080/swagger-ui.html> 看完整交互文档。

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/health` | 基础健康检查 |
| GET | `/api/admin/health` | 依赖健康度（`aiProviderConfigured` 配置值 vs `aiProviderEffective` 实际生效值，`aiDegraded` 为 true 表示正在降级；另含 `amapBusinessMissingRate` 高德业务字段缺失率、`aiDegradedCount` AI 降级次数、`offline` 离线开关状态） |
| POST | `/api/plan` | **生成行程**（主接口，可只传 `naturalLanguage`） |
| GET | `/api/plan/parse?text=` | 只解析偏好，不排线（前端预览用） |
| GET | `/api/plan/explain?reason=` | 让 AI 解释一个冲突 |
| GET | `/api/data/attractions?category=` | 景点列表 |
| GET | `/api/data/restaurants` | 餐厅列表 |
| GET | `/api/data/hotels` | 酒店列表 |
| GET | `/api/data/metro` | 地铁首末班车 |
| GET | `/api/data/test-cases` | 实验用例 |
| POST | `/api/experiment/run` | 跑 6 用例 × 3 算法对比实验 |
| GET | `/api/experiment/info` | 实验说明（算法/指标列表） |
| POST | `/api/admin/cache/ai/clear` | 清空 AI 缓存 |
| GET | `/api/admin/amap/probe?keyword=` | 测高德 Key 是否可用 |
| GET | `/api/amap/poi?keyword=` | 高德 POI 搜索 |

### 最简调用

```bash
curl -X POST http://localhost:8080/api/plan \
  -H "Content-Type: application/json" \
  -d '{"naturalLanguage":"想带爸妈两天，少走路，看看老广州","budget":800}'
```

两天行程常常"第 1 天全玩、第 2 天只玩半天"，所以每天的起止时刻可以分开传：

```json
{
  "naturalLanguage": "两天，看历史建筑",
  "days": 2,
  "hotelId": 1,
  "startDate": "2026-11-24",
  "dailyStartList": ["09:00", "10:00"],
  "dailyEndList": ["19:00", "14:00"]
}
```

- 两个列表的下标 0 是第 1 天；**列表比 `days` 短时，缺的那几天回落到 `dailyStart`/`dailyEnd`**，所以老调用方不传列表也照常工作。
- 不传 `maxDailyMinutes` 时，每天的时长上限自动按那一天自己的起止间隔算——第 2 天只玩半天，就不会被第 1 天的长时段拖累。
- **天数上限是 2 天**（需求书用例即一日游／两日游）。`days` 传 3 会被钳到 2，不报错。

---

## 五、核心设计

### 5.1 分层

```
酒店（Depot，不参与 TSP）
  → 景点层：最近邻 + 2-opt（TSP-TW）
  → 餐厅层：在午/晚餐窗口就近插入
  → 校验：硬约束 / 软约束分离
```

详见 [docs/algorithm.md](docs/algorithm.md)。

### 5.2 AI 只做翻译和解释，不做优化

| AI 做什么 | AI 不做什么 |
|---|---|
| 把"想带爸妈少走路"翻译成 `{companion:长辈, lowWalking:true}` | 不排景点顺序 |
| 解释"为什么这个景点排不进去" | 不计算交通时间、不判断可行性 |

**为什么**：大模型排不出可验证的时间窗、结果不可复现、挂了系统就没了。
真正的排线是纯 Java 的 2-opt，AI 只是外围。

### 5.3 三层降级

```
AI 超时（5s/10s）→ 重试 1 次（仅 429/5xx，400 不重试）
  → 仍失败 / 返回脏 JSON → 规则引擎（关键词映射）
    → 规则也没识别 → 安全默认值（不报错）
```

**任何时候都不会因为 AI 挂了而拒绝服务。**

### 5.4 两级缓存

| 层 | 实现 | TTL | 作用 |
|---|---|---|---|
| L1 | Caffeine | 5~10 分钟 | 同一请求内的重复查询 |
| L2 | Redis（Key = MD5(起点+终点+方式)） | 3 天（**不设永久**） | 跨请求复用 |

不设永久是为了防止高德数据更新后本地一直用旧值。

### 5.5 地铁票价自算

不调 API，按广州地铁规则分段累进：

- 起步 4 公里 2 元
- 4–12 公里：每 4 公里加 1 元
- 12–24 公里：每 6 公里加 1 元
- 24 公里后：每 8 公里加 1 元
- APM 线：2 元单一票制

边界测试：`7999m → 3 元`，`8000m → 3 元`，`12001m → 4 元`。

---

## 六、测试

```bash
cd backend
mvn -Dmaven.repo.local='D:\java\project\OldTownTrip\.m2repo' test
```

当前：**66 个测试全绿**。

| 测试类 | 数量 | 覆盖 |
|---|---|---|
| `FareCalculatorTest` | 7 | 票价分段边界、APM |
| `TimelineSimulatorTest` | 9 | 末班车、逛不完、超时长、等开门 |
| `TspTwSolverTest` | 7 | 2-opt 拒绝不可行交换、偏好影响 |
| `ItineraryAssemblerTest` | 7 | 分层拼装端到端、可解释性 |
| `PoiIdCollisionTest` | 7 | 三张表的主键不撞号、自定义坐标 id 稳定 |
| `DbMetroTimetableTest` | 6 | 末班车查表：半径内/外、多线取最晚、空表 |
| `CachedTravelMatrixMetroTest` | 5 | `lastDeparture` 真的非空、步行段不被误改 |
| `MetroLastTrainIntegrationTest` | 2 | 端到端：矩阵→模拟器→violations 含「末班车」 |
| `AmapPoiParsingTest` | 5 | 高德 `biz_ext` 字段解析、老式 `business` 兼容 |
| `HotelPriceLevelTest` | 7 | 酒店价位档：星级 → 消费 → 分类三级退化 |
| `OrtoolsBaselineSolverTest` | 1 | OR-Tools native 库加载 + 解出不含 depot 的访问顺序 |

**这些测试不启动 Spring、不连数据库、不调外部 API**，断网也能跑。

后两个测试类的来历值得说一句：项目早期 `CachedTravelMatrix` 里写的是
`Leg.metro(metroMinutes, metroMeters, fare, null)`，末班车参数恒为 null，
导致 `TimelineSimulator` 里那条硬约束因为 `leg.lastDeparture() != null` 永远短路。
**代码看着对、测试也全绿，但那条约束一次都没执行过。**
单元测试抓不到这种契约断裂，所以补了一条从矩阵构造一直断言到 violations 的用例——
只要有人再把末班车写成 null，它就会红。

---

## 七、对比实验

访问 `/experiment` 页点「跑一遍」，或：

```bash
curl -X POST http://localhost:8080/api/experiment/run
```

三种算法：

| 算法 | 说明 |
|---|---|
| `two_opt` | 本项目生产路径（最近邻 + 2-opt + 时间窗校验） |
| `manual` | 人工规则基线（按评分排序，**不做路径优化**） |
| `ortools` | 对照基线（OR-Tools Routing 库求最优顺序；native 库缺失时如实标注跳过） |

实测结果（历史文化型用例）：

| 算法 | 交通时间 | 可行性 | 说明 |
|---|---|---|---|
| two_opt | **29 分钟** | 可行 | |
| manual | 94 分钟 | **不可行** | 按名气顺序走，从荔湾跑到天河再回来 |
| ortools | 与 two_opt 接近 | 可行 | 小规模下两者解质量差距小，但 OR-Tools 含建模开销 |

OR-Tools 为什么不进生产、只做对照基线：[docs/ortools-baseline.md](docs/ortools-baseline.md)。

### 数据质量指标与离线开关

系统内置了两个"答辩时能现场演示"的数据质量指标，都通过 `GET /api/admin/health` 暴露：

- `amapBusinessMissingRate`：高德返回的 POI 里，评分/人均消费/星级三项全空的占比
  （0~1 小数）。这是外部数据质量的一面镜子——高德对很多 POI 就是没有评分，
  这本身不是解析 bug，但值得如实量化。
- `aiDegradedCount`：大模型降级到规则引擎的累计次数（无 Key / 调用失败 / 脏 JSON
  兜底都会 +1）。`aiDegraded`（bool）表示"当前正在降级"。

离线开关 `OFFLINE=true`（或 `app.offline=true`）会让高德、天气、大模型、Redis
全部短路，交通矩阵退回 Haversine 估算、天气返回空、AI 走规则引擎——
**完全不联网也能跑通全流程**，是答辩断网演示的兜底。

---

## 八、已知坑（本机环境特有）

### 1. PATH 首个 java 是 JDK 8

```bash
$ where java
C:\Program Files\Eclipse Adoptium\jdk-8.0.504.1-hotspot\bin\java.exe   # ← JDK 8
# 但 JAVA_HOME 是 21
```

裸 `java -jar` 会报：

```
UnsupportedClassVersionError: ... class file version 61.0,
this version of the Java Runtime only recognizes ... up to 52.0
```

**解决**：用 `"$JAVA_HOME/bin/java.exe" -jar ...`。

### 2. npm 缓存目录不可写

```bash
npm install --cache .npm-cache --no-audit --no-fund --ignore-scripts
```

三个参数都必要：
- `--cache .npm-cache`：绕开工作区外的全局缓存
- `--ignore-scripts`：绕开 esbuild postinstall 的 spawn 权限问题
- `--no-audit --no-fund`：加速

### 3. Vite 只监听 IPv6

`http://127.0.0.1:5173` 会被拒绝，**必须用 `http://localhost:5173`**。

### 4. 构建时 esbuild 临时目录权限

如果 `npx vite build` 报 `Access is denied`，把临时目录指到工作区内：

```bash
TEMP="D:\java\project\OldTownTrip\frontend\.tmp" TMP="..." npx vite build
```

### 5. 高德数据的四个陷阱

1. 评分/消费/星级在 **`biz_ext`** 节点里，**不是** `business`。
   写成 `business` 不会报错——`JsonNode.path()` 找不到字段时返回 MissingNode，
   `text()` 安静地返回 null，于是所有 POI 的 `rating`/`cost` 恒为 null 且没有一行日志。
   （这个 bug 真实存在过，现由 `AmapPoiParsingTest` 5 个用例锁住。）
2. 返回的数字全是**字符串**，空值是 `[]` 而不是 `null`。
   景点的 `rating` 经常就是空数组——高德没有该 POI 的评分，这不是解析失败。
3. **酒店的 `biz_ext.cost` 永远是空数组**（酒店没有"人均消费"），
   `biz_ext.star` 也只有约 16% 的酒店有值。所以价位档必须三级退化：
   星级 → 人均消费 → 分类推断（`四星级宾馆`→4、`经济型连锁酒店`→2、`旅馆招待所`→1）。
   详见 `HotelController.priceLevelOf`。
4. 坐标是 **GCJ-02**（火星坐标系），不要和 WGS-84 混用

### 6. Redis 端口是 6380 不是 6379

```bash
D:\java\Redis\redis-cli.exe -p 6380 -a 123456 ping   # → PONG
```

### 7. deepseek starter 无 Key 时不产 `DeepSeekClient` bean

`DeepSeekAutoConfiguration#deepSeekClient` 上标了 `@ConditionalOnProperty(prefix="deepseek", name="api-key")`，
**`deepseek.api-key` 为空时容器里根本没有这个 bean**。所以 `DeepSeekAiService` 用 `ObjectProvider<DeepSeekClient>` 可选注入
（不能直接写在构造器参数上，否则未配 Key 的机器启动就崩）。同理，`AiConfig` 在无 Key 时直接返回规则引擎实例，
让 `/api/admin/health` 的 `aiProviderEffective` 如实显示 `rule-based`。

### 8. 重新打包前必须先停后端

Spring Boot 的 jar 跑起来后会锁住 `target/*.jar`，此时 `mvn package` 报
`Unable to rename 'target/oldtown-trip-0.0.1-SNAPSHOT.jar' to '...jar.original'`。
**解决**：先停进程再 package。

---

## 九、进一步的文档

- [docs/algorithm.md](docs/algorithm.md) — 算法设计与复杂度分析
- [docs/ortools-baseline.md](docs/ortools-baseline.md) — OR-Tools 选型说明
- [docs/defense-script.md](docs/defense-script.md) — 答辩演示脚本 + 预判问答
