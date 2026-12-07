<template>
  <div>
    <el-tabs v-model="tab" class="data-tabs">
      <!-- ==================== 景点 ==================== -->
      <el-tab-pane label="景点" name="attraction">
        <div class="toolbar">
          <el-select v-model="category" clearable placeholder="按类别筛选" style="width: 180px" @change="loadAttractions">
            <el-option v-for="c in categories" :key="c" :value="c" :label="c" />
          </el-select>
          <span class="count">共 {{ attractions.length }} 条</span>
        </div>
        <el-table :data="attractions" stripe size="small" height="620">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="name" label="名称" min-width="150" show-overflow-tooltip />
          <el-table-column label="坐标" width="180">
            <template #default="{ row }">
              {{ row.lng.toFixed(4) }}, {{ row.lat.toFixed(4) }}
            </template>
          </el-table-column>
          <el-table-column label="营业时间" width="140">
            <template #default="{ row }">
              {{ row.openTime }}–{{ row.closeTime }}
            </template>
          </el-table-column>
          <el-table-column prop="visitMinutes" label="建议停留" width="90" align="right" />
          <el-table-column label="门票" width="80" align="right">
            <template #default="{ row }">
              {{ row.ticketPrice > 0 ? '¥' + row.ticketPrice : '免费' }}
            </template>
          </el-table-column>
          <el-table-column prop="rating" label="评分" width="70" align="right" />
          <el-table-column prop="tags" label="标签" min-width="180">
            <template #default="{ row }">
              <el-tag
                v-for="t in row.tags"
                :key="t"
                size="small"
                effect="plain"
                class="tag"
              >{{ t }}</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ==================== 餐厅 ==================== -->
      <el-tab-pane label="餐厅" name="restaurant">
        <div class="toolbar">
          <span class="count">共 {{ restaurants.length }} 条</span>
        </div>
        <el-table :data="restaurants" stripe size="small" height="620">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="name" label="名称" min-width="180" show-overflow-tooltip />
          <el-table-column label="人均" width="90" align="right">
            <template #default="{ row }">¥{{ row.ticketPrice.toFixed(0) }}</template>
          </el-table-column>
          <el-table-column label="营业时间" width="140">
            <template #default="{ row }">
              {{ row.openTime }}–{{ row.closeTime }}
            </template>
          </el-table-column>
          <el-table-column prop="rating" label="评分" width="70" align="right" />
          <el-table-column prop="tags" label="标签" min-width="200">
            <template #default="{ row }">
              <el-tag v-for="t in row.tags" :key="t" size="small" effect="plain" class="tag">{{ t }}</el-tag>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ==================== 酒店 ==================== -->
      <el-tab-pane label="酒店（Depot）" name="hotel">
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="酒店是每天的起点和终点，但不参与景点排序（分层设计的一部分）"
          class="mb"
        />
        <el-table :data="hotels" stripe size="small">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="name" label="名称" min-width="180" />
          <el-table-column label="坐标" width="190">
            <template #default="{ row }">{{ row.lng }}, {{ row.lat }}</template>
          </el-table-column>
          <el-table-column prop="priceLevel" label="价位" width="90" align="center" />
          <el-table-column prop="tags" label="标签" min-width="160" />
        </el-table>
      </el-tab-pane>

      <!-- ==================== 地铁 ==================== -->
      <el-tab-pane label="地铁首末班" name="metro">
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="首末班车是硬约束：一旦赶不上末班车，这条路线就会被判为不可行"
          class="mb"
        />
        <el-table :data="metro" stripe size="small" height="560">
          <el-table-column prop="stationName" label="站点" min-width="120" />
          <el-table-column prop="lineName" label="线路" width="100" />
          <el-table-column prop="firstTrain" label="首班" width="100" />
          <el-table-column prop="lastTrain" label="末班" width="100" />
          <el-table-column label="坐标" width="200">
            <template #default="{ row }">{{ row.lng }}, {{ row.lat }}</template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <!-- ==================== 用例 ==================== -->
      <el-tab-pane label="实验用例" name="case">
        <el-table :data="testCases" stripe size="small">
          <el-table-column prop="id" label="ID" width="60" />
          <el-table-column prop="name" label="用例名" min-width="160" />
          <el-table-column prop="days" label="天数" width="70" align="center" />
          <el-table-column label="预算" width="100" align="right">
            <template #default="{ row }">¥{{ row.budget }}</template>
          </el-table-column>
          <el-table-column prop="companion" label="同行" width="90" />
          <el-table-column prop="tags" label="偏好标签" min-width="160" />
          <el-table-column prop="hotelId" label="酒店" width="70" align="center" />
          <el-table-column prop="expected" label="预期" min-width="200" show-overflow-tooltip />
        </el-table>
      </el-tab-pane>
    </el-tabs>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import {
  getAttractions, getHotels, getMetro, getRestaurants, getTestCases
} from '../api'

const tab = ref('attraction')
const category = ref('')
const categories = ['历史文化', '自然景观', '城市地标', '美食', '博物馆', '建筑']

const attractions = ref([])
const restaurants = ref([])
const hotels = ref([])
const metro = ref([])
const testCases = ref([])

async function loadAttractions() {
  attractions.value = await getAttractions(category.value || undefined)
}

onMounted(async () => {
  const [a, r, h, m, c] = await Promise.allSettled([
    getAttractions(), getRestaurants(), getHotels(), getMetro(), getTestCases()
  ])
  if (a.status === 'fulfilled') attractions.value = a.value
  if (r.status === 'fulfilled') restaurants.value = r.value
  if (h.status === 'fulfilled') hotels.value = h.value
  if (m.status === 'fulfilled') metro.value = m.value
  if (c.status === 'fulfilled') testCases.value = c.value
})
</script>

<style scoped>
.data-tabs {
  background: #fff;
  border-radius: 14px;
  padding: 18px 22px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.04);
}

.toolbar {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 12px;
}

.count {
  font-size: 13px;
  color: #909399;
}

.tag {
  margin-right: 4px;
}

.mb {
  margin-bottom: 14px;
}
</style>
