<template>
  <div class="plan-page">
    <!-- ==================== 左：偏好输入 ==================== -->
    <section class="panel input-panel">
      <h2 class="panel-title">告诉我你的偏好</h2>

      <el-form label-position="top" :model="form" class="pref-form">
        <el-form-item label="用一句话说说你想怎么玩">
          <el-input
            v-model="form.naturalLanguage"
            type="textarea"
            :rows="3"
            maxlength="180"
            show-word-limit
            placeholder="例如：想带爸妈两天，少走路，看看老广州的建筑和历史"
          />
        </el-form-item>

        <el-form-item>
          <div class="quick-tags">
            <el-tag
              v-for="sample in samples"
              :key="sample"
              class="quick-tag"
              effect="plain"
              @click="form.naturalLanguage = sample"
            >{{ sample }}</el-tag>
          </div>
        </el-form-item>

        <el-divider content-position="left">或者直接选（会覆盖 AI 推断）</el-divider>

        <el-row :gutter="12">
          <el-col :span="12">
            <el-form-item label="天数">
              <el-input-number v-model="form.days" :min="1" :max="2" controls-position="right" class="full" />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="总预算（元）">
              <el-input-number v-model="form.budget" :min="0" :step="100" controls-position="right" class="full" />
            </el-form-item>
          </el-col>
        </el-row>

        <el-form-item label="同行类型">
          <el-radio-group v-model="form.companion" size="small">
            <el-radio-button value="朋友">朋友</el-radio-button>
            <el-radio-button value="亲子">亲子</el-radio-button>
            <el-radio-button value="长辈">长辈</el-radio-button>
            <el-radio-button value="情侣">情侣</el-radio-button>
            <el-radio-button value="独自">独自</el-radio-button>
          </el-radio-group>
        </el-form-item>

        <el-form-item label="偏好标签">
          <el-checkbox-group v-model="form.tags">
            <el-checkbox v-for="t in allTags" :key="t" :value="t" :label="t" />
          </el-checkbox-group>
        </el-form-item>

        <el-form-item label="住在哪（起点/终点）">
          <el-select
            v-model="hotelKey"
            class="full"
            filterable
            placeholder="选择或搜索酒店"
            :loading="hotelLoading"
          >
            <el-option-group label="库里预置">
              <el-option
                v-for="h in storedHotels"
                :key="'db-' + h.hotelId"
                :value="'db-' + h.hotelId"
                :label="`${h.name}${priceLabel(h.priceLevel)}`"
              />
            </el-option-group>
            <el-option-group v-if="liveHotels.length" label="高德周边搜索">
              <el-option
                v-for="(h, i) in liveHotels"
                :key="'amap-' + i"
                :value="'amap-' + i"
                :label="`${h.name}${priceLabel(h.priceLevel)}${h.tags ? ' · ' + h.tags : ''}`"
              />
            </el-option-group>
          </el-select>
          <el-button
            class="search-live-btn"
            size="small"
            :loading="hotelLoading"
            @click="searchLiveHotels"
          >
            {{ amapOn ? '搜索周边酒店' : '搜索周边酒店（需高德 Key）' }}
          </el-button>
        </el-form-item>

        <el-form-item label="出发日期">
          <el-date-picker
            v-model="form.startDate"
            type="date"
            placeholder="选择出发日期"
            value-format="YYYY-MM-DD"
            :disabled-date="disabledDate"
            class="full"
          />
          <p class="field-hint">
            天气按这个日期往后取 {{ form.days }} 天；不选则默认明天
          </p>
        </el-form-item>

        <el-form-item
          v-for="(t, i) in form.dayTimes.slice(0, form.days)"
          :key="i"
          :label="`第 ${i + 1} 天`"
        >
          <div class="day-time-row">
            <el-time-select
              v-model="t.start"
              start="06:00"
              step="00:30"
              end="14:00"
              placeholder="出发"
              class="time-pick"
            />
            <span class="time-sep">→</span>
            <el-time-select
              v-model="t.end"
              start="12:00"
              step="00:30"
              end="23:30"
              placeholder="结束"
              class="time-pick"
            />
          </div>
          <p v-if="t.start && t.end && t.end <= t.start" class="field-hint warn">
            结束时刻必须晚于出发时刻
          </p>
        </el-form-item>

        <el-button
          type="primary"
          class="submit-btn"
          :loading="loading"
          @click="submit"
        >生成行程</el-button>

        <el-button text class="ghost-btn" @click="preview">先看看 AI 理解成了什么</el-button>
      </el-form>

      <el-alert
        v-if="health && !health.amapConfigured"
        type="warning"
        :closable="false"
        show-icon
        title="未配置高德 Key"
        description="正在使用直线距离估算交通时间（标注为“估算”）。配置 AMAP_WEB_KEY 后会自动使用真实路径。"
        class="mt"
      />

      <el-alert
        v-if="health && health.aiDegraded"
        type="info"
        :closable="false"
        show-icon
        title="AI 已降级为规则引擎"
        description="配置了 ai.provider 但没找到 API Key。偏好解析与冲突解释仍可用，只是不再由大模型生成。"
        class="mt"
      />

      <el-alert
        v-if="parsed"
        type="info"
        :closable="false"
        class="mt"
        title="AI / 规则引擎的理解结果"
      >
        <pre class="parsed">{{ JSON.stringify(parsed, null, 2) }}</pre>
      </el-alert>
    </section>

    <!-- ==================== 右：结果 ==================== -->
    <section class="panel result-panel">
      <template v-if="!plan">
        <div class="empty">
          <div class="empty-icon">🗺️</div>
          <h3>还没有行程</h3>
          <p>在左边写下你的偏好，点「生成行程」</p>
          <p class="hint">
            不填任何东西也能直接生成 —— AI 不可用时系统会退回规则引擎，照样出结果
          </p>
        </div>
      </template>

      <template v-else>
        <header class="result-head">
          <div>
            <h2 class="result-title">
              {{ plan.metrics.totalStops }} 个地点 · {{ plan.metrics.totalTravelMinutes }} 分钟交通
            </h2>
            <p class="result-sub">
              求解耗时 {{ plan.metrics.elapsedMs }} ms ·
              AI：{{ plan.aiProvider }} ·
              偏好满足度 {{ (plan.metrics.preferenceScore * 100).toFixed(0) }}%
            </p>
          </div>
          <div class="head-tags">
            <el-tag :type="plan.feasible ? 'success' : 'danger'" effect="dark">
              {{ plan.feasible ? '满足全部硬约束' : '存在冲突' }}
            </el-tag>
            <el-tag v-if="plan.weather && plan.weather.rainy" type="info">
              有雨
            </el-tag>
            <el-tag v-if="plan.weather && plan.weather.hot" type="warning">
              高温
            </el-tag>
          </div>
        </header>

        <!-- 逐日天气：哪天有雨、哪天热，一眼能看到 -->
        <div v-if="plan.weather && plan.weather.days && plan.weather.days.length" class="weather-strip">
          <div
            v-for="(w, i) in plan.weather.days"
            :key="'wx' + i"
            class="weather-day"
            :class="{ rainy: w.rainy, hot: w.hot }"
          >
            <span class="weather-day-index">第 {{ i + 1 }} 天</span>
            <span class="weather-day-date">{{ w.date || '' }}</span>
            <span class="weather-day-text">{{ w.text || '—' }}</span>
            <span class="weather-day-metrics">
              <template v-if="w.rainy">🌧 {{ w.rainMm.toFixed(1) }}mm</template>
              <template v-else>☁️ {{ w.rainMm.toFixed(1) }}mm</template>
              <template v-if="w.maxTempC > 0"> · 🌡 {{ w.maxTempC.toFixed(0) }}℃</template>
            </span>
          </div>
        </div>

        <el-alert
          v-for="(s, i) in plan.suggestions"
          :key="'sg' + i"
          :title="s"
          type="warning"
          :closable="false"
          show-icon
          class="suggestion"
        />

        <el-alert
          v-if="plan.conflictExplanation"
          :title="'为什么排不进：' + plan.conflictExplanation"
          type="error"
          :closable="false"
          show-icon
          class="suggestion"
        />

        <!-- 地图 -->
        <div class="map-legend">
          <span class="legend-item"><i class="legend-dot hotel"></i>酒店（出发点）</span>
          <span class="legend-item"><i class="legend-dot stop"></i>景点 / 餐厅</span>
          <span class="legend-item"><i class="legend-line"></i>当天路线</span>
          <span class="legend-note">点 Marker 可看详情</span>
          <el-switch
            v-if="plan.days && plan.days.length > 1"
            v-model="showAllDays"
            size="small"
            active-text="全部天"
            inactive-text="仅当天"
            class="legend-switch"
          />
        </div>
        <div ref="mapEl" class="map"></div>
        <p v-if="!mapReady" class="map-hint">
          {{ mapHint }}
        </p>

        <!-- 时间轴 -->
        <el-tabs v-model="activeDay" class="day-tabs">
          <el-tab-pane
            v-for="day in plan.days"
            :key="day.dayIndex"
            :label="`第 ${day.dayIndex} 天`"
            :name="String(day.dayIndex)"
          >
            <div class="day-summary">
              <span>{{ day.stops.length }} 个停留点</span>
              <span>交通 {{ day.travelMinutes }} 分钟</span>
              <span>门票 ¥{{ day.ticketTotal.toFixed(0) }}</span>
              <el-tag v-if="!day.feasible" type="danger" size="small">不可行</el-tag>
            </div>

            <el-alert
              v-for="(v, i) in day.violations"
              :key="'v' + i"
              :title="v"
              type="error"
              :closable="false"
              show-icon
              class="violation"
            />

            <el-timeline class="timeline">
              <el-timeline-item
                v-for="(stop, idx) in day.stops"
                :key="stop.id + '-' + idx"
                :timestamp="`${stop.start} – ${stop.leave}`"
                placement="top"
                :type="stop.tags.includes('用餐') ? 'success' : 'primary'"
                :hollow="stop.tags.includes('用餐')"
              >
                <el-card class="stop-card" shadow="hover">
                  <div class="stop-head">
                    <span class="stop-name">{{ stop.name }}</span>
                    <span class="stop-badges">
                      <el-tag v-if="stop.waitMinutes > 0" size="small" type="info">
                        等 {{ stop.waitMinutes }} 分钟开门
                      </el-tag>
                      <el-tag v-if="stop.ticketPrice > 0" size="small" type="warning">
                        ¥{{ stop.ticketPrice }}
                      </el-tag>
                      <el-tag v-if="stop.rating > 0" size="small" effect="plain">
                        ★ {{ stop.rating }}
                      </el-tag>
                    </span>
                  </div>

                  <div class="stop-meta">
                    <span>停留 {{ stop.visitMinutes }} 分钟</span>
                    <span>{{ stop.arrive }} 到达</span>
                    <span v-for="t in stop.tags" :key="t" class="tag-dot">{{ t }}</span>
                  </div>

                  <!-- 交通：从上一站怎么过来 -->
                  <div v-if="stop.legFromPrev" class="leg">
                    <div class="leg-row">
                      <span class="leg-mode">{{ stop.legFromPrev.modeLabel }}</span>
                      <span>{{ stop.legFromPrev.minutes }} 分钟</span>
                      <span>{{ stop.legFromPrev.meters }} 米</span>
                      <span v-if="stop.legFromPrev.fareYuan > 0">¥{{ stop.legFromPrev.fareYuan }}</span>
                      <el-tag v-if="stop.legFromPrev.estimated" size="small" type="info">估算值</el-tag>
                    </div>

                    <!-- 地铁：坐哪一路、在哪换、出口 -->
                    <div v-if="stop.legFromPrev.transfer && stop.legFromPrev.transfer.length" class="metro-detail">
                      <div class="metro-exit">
                        <span v-if="stop.legFromPrev.entryExit">
                          <template v-if="stop.legFromPrev.entryExit.exitName">
                            上车站 <b>{{ stop.legFromPrev.entryExit.station }}</b>
                            <b class="exit-badge">{{ stop.legFromPrev.entryExit.exitName }}</b> 进站
                          </template>
                          <template v-else>
                            上车站 <b>{{ stop.legFromPrev.entryExit.station }}</b>
                            <span class="exit-unknown">出口未知</span>
                          </template>
                          <span v-if="stop.legFromPrev.entryExit.walkMeters > 0" class="walk-hint">
                            步行约 {{ stop.legFromPrev.entryExit.walkMeters }} 米
                          </span>
                        </span>
                      </div>
                      <div
                        v-for="(r, ri) in stop.legFromPrev.transfer"
                        :key="'ride' + ri"
                        class="metro-ride"
                      >
                        <span class="metro-line" :title="r.line">{{ r.lineShort }}</span>
                        <span>{{ r.fromStation }} → {{ r.toStation }}</span>
                        <span class="metro-stops">{{ r.stopCount }} 站 · {{ r.minutes }} 分钟</span>
                        <span v-if="r.endTime" class="metro-last">末班 {{ r.endTime }}</span>
                        <span v-if="ri < stop.legFromPrev.transfer.length - 1" class="transfer-mark">换乘</span>
                      </div>
                    </div>
                  </div>

                  <!-- 为什么这样排 -->
                  <div v-if="stop.reason" class="reason">
                    <span class="reason-label">为什么这样排</span>
                    {{ stop.reason }}
                  </div>
                </el-card>
              </el-timeline-item>
            </el-timeline>
          </el-tab-pane>
        </el-tabs>
      </template>
    </section>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, nextTick, watch } from 'vue'
import { ElMessage } from 'element-plus'
import {
  createPlan, getAdminHealth, getHotelOptions, parsePreference
} from '../api'

const samples = [
  '想带爸妈两天，少走路，看看老广州',
  '一个人预算不多，想吃小吃，一天',
  '下雨天，带孩子，室内为主',
  '情侣两天，想看夜景和珠江'
]

const allTags = [
  '历史文化', '博物馆', '自然景观', '建筑', '夜景',
  '美食', '小吃', '购物', '本地', '室内', '室外', '免费', '低步行'
]

const form = reactive({
  naturalLanguage: '想带爸妈两天，少走路，看看老广州',
  days: 2,
  budget: 800,
  companion: '长辈',
  tags: ['历史文化'],
  hotelId: 1,
  /** 出发日期（yyyy-MM-dd）。天气按这个日期往后取 days 天 */
  startDate: '',
  /**
   * 每天各自的起止时刻，下标 0 = 第 1 天。
   *
   * 固定留两格，模板按 form.days 截取前 N 个——这样用户把天数从 2 改回 1
   * 再改回 2 时，第 2 天填过的时刻还在，不用重填。
   */
  dayTimes: [
    { start: '09:00', end: '19:00' },
    { start: '09:00', end: '19:00' }
  ]
})


/** 不允许选过去的日期——天气接口只给未来，选了也没意义 */
function disabledDate(date) {
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  return date.getTime() < today.getTime()
}

const loading = ref(false)
const plan = ref(null)
const parsed = ref(null)
const health = ref(null)
const hotelOptions = ref([])
const hotelKey = ref('db-1')
const hotelLoading = ref(false)
const activeDay = ref('1')
/** false = 地图上只显示当前选中的那一天；true = 全部天一起显示 */
const showAllDays = ref(true)

// 库里预置的（source=db）与高德搜到的（source=amap）分开，下拉里分两组显示
/** 价位档 → 下拉里括号里的说明。拿不到档位时明确写"未知"，不要渲染 undefined。 */
function priceLabel(level) {
  if (level === null || level === undefined || level === '') return '（价位未知）'
  return `（价位 ${level}）`
}

const storedHotels = computed(() => hotelOptions.value.filter(h => h.source === 'db'))
const liveHotels = computed(() => hotelOptions.value.filter(h => h.source === 'amap'))
const amapOn = computed(() => health.value && health.value.amapConfigured)

const mapEl = ref(null)
const mapReady = ref(false)
const mapHint = ref('地图需要配置 VITE_AMAP_JS_KEY（Web 端 JS API Key）')

onMounted(async () => {
  try {
    health.value = await getAdminHealth()
    hotelOptions.value = await getHotelOptions(false)
    if (storedHotels.value.length) {
      hotelKey.value = 'db-' + storedHotels.value[0].hotelId
    }
  } catch (e) {
    // 忽略：健康检查失败不阻断页面
  }
  initMap()
})

/**
 * 把当前选中的酒店翻译成后端参数。
 * 库里预置的传 hotelId；高德搜到的传名称 + 经纬度。
 */
function hotelPayload() {
  if (hotelKey.value.startsWith('db-')) {
    return { hotelId: Number(hotelKey.value.slice(3)) }
  }
  const idx = Number(hotelKey.value.slice(5))
  const h = liveHotels.value[idx]
  if (!h) {
    return { hotelId: 1 }
  }
  return { hotelName: h.name, hotelLng: h.lng, hotelLat: h.lat }
}

/** 调高德搜周边酒店；没配 Key 时后端只回库里的，不会报错。 */
async function searchLiveHotels() {
  hotelLoading.value = true
  try {
    const all = await getHotelOptions(true)
    hotelOptions.value = all
    const live = all.filter(h => h.source === 'amap')
    if (live.length) {
      hotelKey.value = 'amap-0'
      ElMessage.success(`搜到 ${live.length} 家周边酒店`)
    } else if (!amapOn.value) {
      ElMessage.warning('未配置高德 Key，只能选库里预置的酒店')
    } else {
      ElMessage.info('周边没有搜到更多酒店')
    }
  } catch (e) {
    // 拦截器已提示
  } finally {
    hotelLoading.value = false
  }
}

async function submit() {
  const days = form.dayTimes.slice(0, form.days)
  if (days.some(t => !t.start || !t.end || t.end <= t.start)) {
    ElMessage.warning('请检查每天的出发 / 结束时刻：结束时刻必须晚于出发时刻')
    return
  }
  loading.value = true
  try {
    const payload = {
      naturalLanguage: form.naturalLanguage,
      days: form.days,
      budget: form.budget,
      companion: form.companion,
      tags: form.tags,
      ...hotelPayload(),
      startDate: form.startDate || undefined,
      // 第 1 天的时刻同时传给 dailyStart/dailyEnd，兼容不下发列表的调用方
      dailyStart: days[0].start,
      dailyEnd: days[0].end,
      dailyStartList: days.map(t => t.start),
      dailyEndList: days.map(t => t.end)
    }
    plan.value = await createPlan(payload)
    activeDay.value = '1'
    await nextTick()
    drawRoute()
  } catch (e) {
    // http 拦截器已提示
  } finally {
    loading.value = false
  }
}

async function preview() {
  if (!form.naturalLanguage) {
    ElMessage.warning('先写一句偏好')
    return
  }
  try {
    parsed.value = await parsePreference(form.naturalLanguage)
  } catch (e) {
    // 已提示
  }
}

// ==================== 高德地图 ====================
// 没有 Key 时完全不加载脚本，页面照常可用（只是没有地图）。
let amap = null

function initMap() {
  const key = import.meta.env.VITE_AMAP_JS_KEY
  if (!key) {
    mapHint.value = '未配置 VITE_AMAP_JS_KEY：行程仍完整可用，只是不显示地图'
    return
  }
  if (window.AMap) {
    amap = window.AMap
    return
  }
  const script = document.createElement('script')
  script.src = `https://webapi.amap.com/maps?v=2.0&key=${key}&securityJsCode=${import.meta.env.VITE_AMAP_SECURITY_CODE || ''}`
  script.onload = () => {
    amap = window.AMap
    if (plan.value) drawRoute()
  }
  script.onerror = () => {
    mapHint.value = '高德 JS API 加载失败（检查 Key 与域名白名单）'
  }
  document.head.appendChild(script)
}

let mapInstance = null

/** 每天的折线颜色，按天区分，避免两天混成一条看不出顺序的线。 */
const DAY_COLORS = ['#c0392b', '#2980b9', '#27ae60', '#8e44ad']

/**
 * 画地图。
 *
 * <p>三件事必须同时做到，少一件用户就会觉得"地图上什么都没标"：
 * <ol>
 *   <li><b>酒店单独画</b>——它是每天的出发点，和景点的样式要能一眼区分；</li>
 *   <li><b>每天一条折线</b>，各自用自己的颜色；跨天连线只会让人误解顺序；</li>
 *   <li><b>站点序号每天从 1 开始</b>，和右侧时间轴对得上。</li>
 * </ol>
 */
function drawRoute() {
  if (!amap || !mapEl.value || !plan.value) return

  const hotel = plan.value.hotel
  const allDays = plan.value.days || []
  const days = showAllDays.value
    ? allDays
    : allDays.filter((d) => String(d.dayIndex) === String(activeDay.value))

  // 所有坐标点，用来决定视野范围
  const allPoints = []
  if (hotel) allPoints.push([hotel.lng, hotel.lat])
  days.forEach((d) => (d.stops || []).forEach((s) => allPoints.push([s.lng, s.lat])))
  if (allPoints.length === 0) return

  if (!mapInstance) {
    mapInstance = new amap.Map(mapEl.value, {
      zoom: 13,
      center: allPoints[0],
      mapStyle: 'amap://styles/whitesmoke'
    })
  } else {
    mapInstance.clearMap()
  }

  // ---------- 酒店：起点方标 ----------
  if (hotel) {
    const hotelMarker = new amap.Marker({
      position: [hotel.lng, hotel.lat],
      title: hotel.name,
      zIndex: 200,
      // 酒店用方形深色 Marker，和景点的圆形针一眼区分
      content: `<div class="map-pin map-pin-hotel" title="${escapeHtml(hotel.name)}">
                  <span class="map-pin-icon">宿</span>
                  <span class="map-pin-label">${escapeHtml(hotel.name)}</span>
                </div>`,
      anchor: 'center',
      map: mapInstance
    })
    hotelMarker.on('click', () => {
      new amap.InfoWindow({
        content: `<div style="padding:6px 10px;font-size:13px">
                    <b>${escapeHtml(hotel.name)}</b><br/>
                    <span style="color:#888">每日出发点</span>
                  </div>`,
        offset: new amap.Pixel(0, -20)
      }).open(mapInstance, [hotel.lng, hotel.lat])
    })
  }

  // ---------- 每天：一条折线 + 一串站点 Marker ----------
  days.forEach((day, dayIdx) => {
    const color = DAY_COLORS[dayIdx % DAY_COLORS.length]
    const stops = day.stops || []
    if (stops.length === 0) return

    // 路径 = 酒店 → 当天各站。
    // 后端不返回"回酒店"这一段，所以这里也不臆造返程线，免得画出一条不存在的路。
    const path = []
    if (hotel) path.push([hotel.lng, hotel.lat])
    stops.forEach((s) => path.push([s.lng, s.lat]))

    new amap.Polyline({
      path,
      strokeColor: color,
      strokeWeight: 4,
      strokeOpacity: 0.85,
      showDir: true,
      map: mapInstance
    })

    // 站点序号每天从 1 开始，和右边时间轴一致
    stops.forEach((s, i) => {
      const isMeal = (s.tags || []).includes('用餐')
      const marker = new amap.Marker({
        position: [s.lng, s.lat],
        title: s.name,
        zIndex: 100 + i,
        content: `<div class="map-pin" style="--pin-color:${color}" title="${escapeHtml(s.name)}">
                    <span class="map-pin-icon">${i + 1}</span>
                    <span class="map-pin-label">${escapeHtml(s.name)}</span>
                  </div>`,
        anchor: 'center',
        map: mapInstance
      })
      marker.on('click', () => {
        new amap.InfoWindow({
          content: `<div style="padding:8px 12px;font-size:13px;line-height:1.7">
                      <b>${i + 1}. ${escapeHtml(s.name)}</b><br/>
                      <span style="color:#888">${escapeHtml(s.arrive || '')} 到 · 停留 ${s.visitMinutes} 分钟</span><br/>
                      ${isMeal ? '<span style="color:#e67e22">用餐</span><br/>' : ''}
                      ${s.ticketPrice > 0 ? `<span style="color:#c0392b">门票 ¥${s.ticketPrice}</span><br/>` : ''}
                      ${s.reason ? `<span style="color:#666;font-size:12px">${escapeHtml(s.reason)}</span>` : ''}
                    </div>`,
          offset: new amap.Pixel(0, -20)
        }).open(mapInstance, [s.lng, s.lat])
      })
    })
  })

  mapInstance.setFitView(null, false, [80, 80, 80, 80])
  mapReady.value = true
}

/** 高德 InfoWindow / Marker content 是 innerHTML，必须转义用户可控的名称。 */
function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
}

watch(() => plan.value, () => {
  nextTick(drawRoute)
})

// 切换天数 tab 或"全部天/仅当天"开关时重画地图
watch([activeDay, showAllDays], () => {
  nextTick(drawRoute)
})
</script>

<style scoped>
.plan-page {
  display: grid;
  grid-template-columns: 400px 1fr;
  gap: 20px;
  align-items: start;
}

@media (max-width: 1100px) {
  .plan-page {
    grid-template-columns: 1fr;
  }
}

.panel {
  background: #fff;
  border-radius: 14px;
  padding: 22px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.04);
}

.input-panel {
  position: sticky;
  top: 20px;
}

.panel-title {
  margin: 0 0 16px;
  font-size: 16px;
  font-weight: 600;
}

.full {
  width: 100%;
}

.quick-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.quick-tag {
  cursor: pointer;
}

.quick-tag:hover {
  color: #c0392b;
  border-color: #c0392b;
}

.submit-btn {
  width: 100%;
  margin-bottom: 8px;
  background: #c0392b;
  border-color: #c0392b;
}

.ghost-btn {
  width: 100%;
}

.mt {
  margin-top: 12px;
}

.parsed {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  color: #606266;
}

.empty {
  text-align: center;
  padding: 90px 20px;
  color: #909399;
}

.empty-icon {
  font-size: 44px;
  margin-bottom: 8px;
}

.empty h3 {
  margin: 0 0 6px;
  font-size: 16px;
  color: #606266;
}

.empty p {
  margin: 4px 0;
  font-size: 13px;
}

.hint {
  margin-top: 18px !important;
  color: #b0b3b8;
  font-size: 12px !important;
}

.search-live-btn {
  margin-top: 6px;
  width: 100%;
}

.result-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 14px;
}

.result-title {
  margin: 0;
  font-size: 18px;
}

.result-sub {
  margin: 4px 0 0;
  font-size: 12px;
  color: #909399;
}

.head-tags {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.suggestion {
  margin-bottom: 8px;
}

.map {
  height: 320px;
  border-radius: 10px;
  background: #f5f7fa;
  margin-bottom: 6px;
}

/* 图例 */
.map-legend {
  display: flex;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  margin: 10px 0 8px;
  font-size: 12px;
  color: #666;
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.legend-dot {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  display: inline-block;
}

.legend-dot.hotel {
  background: #1f2d3d;
  border-radius: 3px;
}

.legend-dot.stop {
  background: #c0392b;
}

.legend-line {
  width: 18px;
  height: 3px;
  background: #c0392b;
  display: inline-block;
  border-radius: 2px;
}

.legend-note {
  margin-left: auto;
  color: #b0b3b8;
}

.legend-switch {
  --el-switch-on-color: #c0392b;
}

/* 逐日天气条 */
.weather-strip {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin: 12px 0 4px;
}

.weather-day {
  flex: 1 1 160px;
  display: flex;
  flex-direction: column;
  gap: 2px;
  padding: 8px 12px;
  border-radius: 8px;
  background: #f5f7fa;
  border-left: 3px solid #b0b3b8;
  font-size: 12px;
  color: #555;
}

.weather-day.rainy {
  background: #eef4fb;
  border-left-color: #2980b9;
}

.weather-day.hot {
  background: #fdf3ec;
  border-left-color: #e67e22;
}

.weather-day-index {
  font-weight: 600;
  color: #333;
}

.weather-day-date {
  color: #999;
}

.weather-day-metrics {
  color: #666;
}

.field-hint {
  margin: 4px 0 0;
  font-size: 12px;
  color: #b0b3b8;
}

/* 地铁换乘详情 */
.leg-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.metro-detail {
  margin-top: 6px;
  padding-top: 6px;
  border-top: 1px dashed #e4e7ed;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.metro-exit {
  font-size: 12px;
  color: #555;
}

.exit-badge {
  display: inline-block;
  margin: 0 2px;
  padding: 0 6px;
  border-radius: 3px;
  background: #c0392b;
  color: #fff;
  font-weight: 600;
}

.exit-unknown {
  color: #b0b3b8;
  font-size: 12px;
}

.walk-hint {
  margin-left: 6px;
  color: #999;
  font-size: 12px;
}

.metro-ride {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  font-size: 12px;
  color: #555;
}

.metro-line {
  padding: 1px 8px;
  border-radius: 10px;
  background: #2980b9;
  color: #fff;
  font-weight: 600;
  font-size: 11px;
  cursor: help;
}

.metro-stops {
  color: #999;
}

.metro-last {
  color: #e67e22;
  font-size: 11px;
}

.transfer-mark {
  padding: 0 6px;
  border-radius: 3px;
  background: #fdf3ec;
  color: #e67e22;
  font-size: 11px;
}

.map-hint {
  margin: 0 0 14px;
  font-size: 12px;
  color: #b0b3b8;
}

.day-summary {
  display: flex;
  gap: 16px;
  font-size: 13px;
  color: #606266;
  padding: 8px 0 14px;
  align-items: center;
}

.violation {
  margin-bottom: 8px;
}

.timeline {
  padding-left: 4px;
}

.stop-card {
  border-radius: 10px;
  margin-bottom: 4px;
}

.stop-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
}

.stop-name {
  font-size: 15px;
  font-weight: 600;
}

.stop-badges {
  display: flex;
  gap: 4px;
  flex-wrap: wrap;
}

.stop-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 6px;
  font-size: 12px;
  color: #909399;
}

.tag-dot {
  color: #c8c9cc;
}

.leg {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 10px;
  padding: 6px 10px;
  background: #f7f9fc;
  border-radius: 8px;
  font-size: 12px;
  color: #606266;
}

.leg-mode {
  font-weight: 600;
  color: #409eff;
}

.reason {
  margin-top: 10px;
  padding: 8px 10px;
  background: #fdf6ec;
  border-left: 3px solid #e6a23c;
  border-radius: 4px;
  font-size: 12px;
  line-height: 1.6;
  color: #7d5a1f;
}

.reason-label {
  font-weight: 600;
  margin-right: 6px;
}

.day-time-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.time-pick {
  flex: 1;
  min-width: 0;
}

.time-sep {
  color: #909399;
  flex: 0 0 auto;
}

.field-hint.warn {
  color: #e6a23c;
  margin: 4px 0 0;
}
</style>
