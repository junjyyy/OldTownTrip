# OR-Tools 对照基线说明

## 为什么不进生产路径

OR-Tools（`com.google.ortools:ortools-java`）底层是 C++ 的原生库，通过 JNI 加载。
对于一个课程项目 / 答辩演示来说，这带来三个具体问题：

1. **跨平台分发**：jar 里带 `libjniortools.so` / `.dll` / `.dylib`，
   不同操作系统、不同 CPU 架构都要单独处理。Windows 上还要注意 MSVC 运行库。
2. **启动开销**：JNI 库加载 + `Loader.loadNativeLibraries()` 在冷启动时明显变慢，
   和"前后端一键起"的演示目标冲突。
3. **不可控的失败面**：一旦原生库加载失败，报错信息是 `UnsatisfiedLinkError` 这类
   对答非所问的异常，排查成本远高于纯 Java 代码。

课程需求书原文的口径是：**"OR-Tools 仅作实验对照基线"**。
所以 OR-Tools 只跑在对比实验里做参照，绝不进入生产排线路径。

## 现在的状态

**OR-Tools 已真实接入**。`/api/experiment/run` 返回的 `ortools` 那一行不再是跳过，
而是真实求解出来的指标（交通时间、可行性、耗时等）。

实现要点：

- `OrtoolsBaselineSolver`（`backend/.../experiment/OrtoolsBaselineSolver.java`）用
  OR-Tools 的 Routing 库解单日 TSP-TW，输出"访问顺序"；
- 顺序拿回来之后，仍交给本项目自己的 `TimelineSimulator` 推演、`ItineraryAssembler`
  出指标——三个算法同口径，才有可比性；
- native 库（`jniortools.dll`）加载失败时，`runOrtools` 捕获 `LinkageError` 并如实
  标注"跳过"，而不是编数据（降级承诺不破）。

OR-Tools 建模与生产路径（最近邻 + 2-opt）的唯一差异就是"顺序怎么来"：
2-opt 用启发式构造 + 局部交换，OR-Tools 用整数规划 + 引导式局部搜索求最优。

## 关键实现细节

### 依赖

`backend/pom.xml` 主 `<dependencies>` 里直接加了 `ortools-java 9.11.4210`
（不用 profile 隔离，因为对照基线本来就要真实跑）。native 库由
`ortools-java` 的传递依赖 `ortools-win32-x86-64`（`jniortools.dll`）提供。

### native 库加载

```java
static {
    com.google.ortools.Loader.loadNativeLibraries();
}
```

### 求解参数（9.11 的一个坑）

OR-Tools 9.11 会校验 local search neighborhood operators 的 `use_relocate` 等标志，
必须显式设为 `BOOL_TRUE` / `BOOL_FALSE`，不能留 `BOOL_UNSPECIFIED`，否则求解器
直接返回空解并在 stderr 报：

```
Invalid RoutingSearchParameters: local_search_neighborhood_operator.use_relocate
should be set to BOOL_TRUE or BOOL_FALSE instead of BOOL_UNSPECIFIED (value: 0)
```

解决办法是用官方默认参数做底，再覆盖关心的字段：

```java
RoutingSearchParameters params = com.google.ortools.constraintsolver.main
        .defaultRoutingSearchParameters().toBuilder()
        .setFirstSolutionStrategy(FirstSolutionStrategy.Value.PATH_CHEAPEST_ARC)
        .setLocalSearchMetaheuristic(LocalSearchMetaheuristic.Value.GUIDED_LOCAL_SEARCH)
        .setTimeLimit(Duration.newBuilder().setSeconds(3).build())
        .build();
```

### 时间窗建模

- `cumulVar` 表示"到达时刻"，把当前点的停留时长并入指向下一段的弧，
  于是 `cumulVar[next] = 到达[next]`，与本项目时间轴语义一致；
- 候选点：到达时刻下界 = 开门时刻，上界 = `min(关门, 结束, 时长) - 停留时长`；
- 实在排不进去的点用 `addDisjunction` 加一个较大的丢弃惩罚（对应 2-opt 的"跳过不可行点"）。

## 预期结论

在 5～10 个景点的规模上，两者解的质量差距很小，但：

- 2-opt 求解耗时在 **毫秒到百毫秒级**，OR-Tools 通常需要 **数百毫秒到数秒**（含建模开销）
- 2-opt 的代码是 **约 200 行纯 Java**，可读、可改、可单测
- OR-Tools 的优势要到几十个点、多车辆、复杂约束时才会显现

**这个规模下自己写更划算** —— 这就是选型理由，而不是"OR-Tools 不好"。

## 版本参考

| 项 | 版本 |
| --- | --- |
| OR-Tools Java | 9.11.4210 |
| JDK | 21（OR-Tools 9.11 支持 8+） |
| 平台 | Windows x86_64 需 MSVC 2019+ 运行库 |
