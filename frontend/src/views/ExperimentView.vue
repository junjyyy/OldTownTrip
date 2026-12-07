<template>
  <div class="exp-page">
    <section class="panel">
      <div class="head">
        <div>
          <h2 class="title">对比实验</h2>
          <p class="sub">
            6 个用例 × 3 种算法 × 7 个指标。数据由后端真实求解得出，
            同名用例重复跑会追加记录到 plan_result 表。
          </p>
        </div>
        <el-button type="primary" :loading="running" @click="run">跑一遍</el-button>
      </div>

      <el-alert
        v-if="!rows.length"
        type="info"
        :closable="false"
        show-icon
        title="还没跑过"
        description="点右上角「跑一遍」，会依次用 2-opt、人工基线、OR-Tools 三种算法解每个用例，并记录指标。"
      />
    </section>

    <template v-if="rows.length">
      <!-- ==================== 指标卡 ==================== -->
      <section class="cards">
        <div class="metric-card">
          <p class="label">可行解比例</p>
          <p class="value">{{ feasibleRate }}%</p>
          <p class="foot">{{ feasibleCount }} / {{ attempted }}</p>
        </div>
        <div class="metric-card">
          <p class="label">平均求解耗时</p>
          <p class="value">{{ avgElapsed }} <small>ms</small></p>
          <p class="foot">2-opt 生产路径</p>
        </div>
        <div class="metric-card">
          <p class="label">平均交通时间</p>
          <p class="value">{{ avgTravel }} <small>分钟</small></p>
          <p class="foot">所有成功案例</p>
        </div>
        <div class="metric-card">
          <p class="label">跳过项</p>
          <p class="value">{{ skippedCount }}</p>
          <p class="foot">native 库不可用或求解失败</p>
        </div>
      </section>

      <!-- ==================== 图表 ==================== -->
      <section class="charts">
        <div class="panel chart-panel">
          <h3 class="chart-title">交通时间对比（越短越好）</h3>
          <div ref="travelChart" class="chart"></div>
        </div>
        <div class="panel chart-panel">
          <h3 class="chart-title">求解耗时对比（毫秒）</h3>
          <div ref="timeChart" class="chart"></div>
        </div>
      </section>

      <!-- ==================== 明细表 ==================== -->
      <section class="panel">
        <h3 class="chart-title">明细</h3>
        <el-table :data="rows" stripe size="small" height="460">
          <el-table-column prop="caseName" label="用例" min-width="130" fixed />
          <el-table-column prop="algorithm" label="算法" width="100">
            <template #default="{ row }">
              <el-tag :type="tagType(row.algorithm)" size="small" effect="plain">
                {{ row.algorithm }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="状态" width="90">
            <template #default="{ row }">
              <el-tag v-if="!row.success" type="info" size="small">跳过/失败</el-tag>
              <el-tag v-else :type="row.feasible ? 'success' : 'danger'" size="small">
                {{ row.feasible ? '可行' : '不可行' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="elapsedMs" label="耗时(ms)" width="100" align="right" />
          <el-table-column prop="travelMinutes" label="交通(min)" width="110" align="right" />
          <el-table-column prop="stops" label="景点数" width="90" align="right" />
          <el-table-column prop="ticketTotal" label="门票" width="90" align="right">
            <template #default="{ row }">¥{{ row.ticketTotal.toFixed(0) }}</template>
          </el-table-column>
          <el-table-column label="预算偏差" width="110" align="right">
            <template #default="{ row }">
              {{ (row.budgetDeviation * 100).toFixed(0) }}%
            </template>
          </el-table-column>
          <el-table-column label="偏好满足" width="110" align="right">
            <template #default="{ row }">
              {{ (row.preferenceScore * 100).toFixed(0) }}%
            </template>
          </el-table-column>
          <el-table-column prop="note" label="备注" min-width="240" show-overflow-tooltip />
        </el-table>
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, nextTick, ref } from 'vue'
import * as echarts from 'echarts'
import { runExperiment } from '../api'

const rows = ref([])
const running = ref(false)
const travelChart = ref(null)
const timeChart = ref(null)

const attempted = computed(() => rows.value.filter((r) => r.success).length)
const feasibleCount = computed(() => rows.value.filter((r) => r.success && r.feasible).length)
const feasibleRate = computed(() =>
  attempted.value ? ((feasibleCount.value / attempted.value) * 100).toFixed(0) : 0
)
const skippedCount = computed(() => rows.value.filter((r) => !r.success).length)

const avgElapsed = computed(() => {
  const v = rows.value.filter((r) => r.success && r.algorithm === 'two_opt')
  if (!v.length) return 0
  return Math.round(v.reduce((s, r) => s + r.elapsedMs, 0) / v.length)
})

const avgTravel = computed(() => {
  const v = rows.value.filter((r) => r.success)
  if (!v.length) return 0
  return Math.round(v.reduce((s, r) => s + r.travelMinutes, 0) / v.length)
})

function tagType(algo) {
  if (algo === 'two_opt') return 'success'
  if (algo === 'manual') return 'warning'
  if (algo === 'ortools') return 'primary'
  return 'info'
}

async function run() {
  running.value = true
  try {
    rows.value = await runExperiment()
    await nextTick()
    drawCharts()
  } catch (e) {
    // 拦截器已提示
  } finally {
    running.value = false
  }
}

function drawCharts() {
  const ok = rows.value.filter((r) => r.success)
  const cases = [...new Set(ok.map((r) => r.caseName))]
  const algos = ['two_opt', 'manual', 'ortools']
  const colors = { two_opt: '#c0392b', manual: '#8e9aaf', ortools: '#2d6cdf' }

  if (travelChart.value) {
    const chart = echarts.init(travelChart.value)
    chart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: algos, bottom: 0 },
      grid: { left: 50, right: 20, top: 20, bottom: 56 },
      xAxis: {
        type: 'category',
        data: cases,
        axisLabel: { interval: 0, rotate: cases.length > 4 ? 22 : 0, fontSize: 11 }
      },
      yAxis: { type: 'value', name: '分钟' },
      series: algos.map((a) => ({
        name: a,
        type: 'bar',
        itemStyle: { color: colors[a], borderRadius: [4, 4, 0, 0] },
        data: cases.map((c) => ok.find((r) => r.caseName === c && r.algorithm === a)?.travelMinutes ?? null)
      }))
    })
  }

  if (timeChart.value) {
    const chart = echarts.init(timeChart.value)
    chart.setOption({
      tooltip: { trigger: 'axis' },
      legend: { data: algos, bottom: 0 },
      grid: { left: 55, right: 20, top: 20, bottom: 56 },
      xAxis: {
        type: 'category',
        data: cases,
        axisLabel: { interval: 0, rotate: cases.length > 4 ? 22 : 0, fontSize: 11 }
      },
      yAxis: { type: 'value', name: 'ms' },
      series: algos.map((a) => ({
        name: a,
        type: 'bar',
        itemStyle: { color: colors[a], borderRadius: [4, 4, 0, 0] },
        data: cases.map((c) => ok.find((r) => r.caseName === c && r.algorithm === a)?.elapsedMs ?? null)
      }))
    })
  }
}
</script>

<style scoped>
.exp-page {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.panel {
  background: #fff;
  border-radius: 14px;
  padding: 20px 22px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.04);
}

.head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 20px;
}

.title {
  margin: 0 0 6px;
  font-size: 17px;
}

.sub {
  margin: 0;
  font-size: 12.5px;
  color: #909399;
  line-height: 1.6;
  max-width: 720px;
}

.cards {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: 14px;
}

.metric-card {
  background: #fff;
  border-radius: 14px;
  padding: 18px 20px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.04);
}

.metric-card .label {
  margin: 0;
  font-size: 12.5px;
  color: #909399;
}

.metric-card .value {
  margin: 8px 0 4px;
  font-size: 26px;
  font-weight: 600;
  color: #303133;
}

.metric-card .value small {
  font-size: 13px;
  font-weight: 400;
  color: #909399;
}

.metric-card .foot {
  margin: 0;
  font-size: 11.5px;
  color: #b0b3b8;
}

.charts {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 18px;
}

@media (max-width: 1100px) {
  .charts {
    grid-template-columns: 1fr;
  }
}

.chart-title {
  margin: 0 0 12px;
  font-size: 14px;
  font-weight: 600;
}

.chart {
  height: 300px;
}
</style>
