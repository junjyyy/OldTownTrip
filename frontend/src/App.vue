<template>
  <el-container class="app-shell">
    <el-header class="app-header">
      <div class="brand">
        <span class="logo">越</span>
        <div class="titles">
          <h1>广州老城核心区行程规划</h1>
          <p>多约束分层 TSP-TW · 越秀 — 荔湾</p>
        </div>
      </div>
      <nav class="nav">
        <router-link to="/plan" class="nav-item" active-class="active">行程规划</router-link>
        <router-link to="/data" class="nav-item" active-class="active">知识库</router-link>
        <router-link to="/experiment" class="nav-item" active-class="active">对比实验</router-link>
      </nav>
    </el-header>
    <el-main class="app-main">
      <router-view />
    </el-main>
  </el-container>
</template>

<script setup>
</script>

<style>
* {
  box-sizing: border-box;
}

body {
  margin: 0;
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', 'PingFang SC',
    'Hiragino Sans GB', 'Microsoft YaHei', sans-serif;
  background: #f5f7fa;
  color: #303133;
}

.app-shell {
  min-height: 100vh;
}

.app-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  background: #fff;
  border-bottom: 1px solid #e4e7ed;
  padding: 0 28px;
  height: 68px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 12px;
}

.logo {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: linear-gradient(135deg, #c0392b, #e07a5f);
  color: #fff;
  font-size: 20px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}

.titles h1 {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
}

.titles p {
  margin: 2px 0 0;
  font-size: 12px;
  color: #909399;
}

.nav {
  display: flex;
  gap: 6px;
}

.nav-item {
  padding: 8px 16px;
  border-radius: 8px;
  font-size: 14px;
  color: #606266;
  text-decoration: none;
  transition: all 0.15s;
}

.nav-item:hover {
  background: #f2f6fc;
  color: #c0392b;
}

.nav-item.active {
  background: #fdf0ed;
  color: #c0392b;
  font-weight: 600;
}

.app-main {
  padding: 22px 28px 48px;
  max-width: 1440px;
  margin: 0 auto;
  width: 100%;
}


/* ---------- 高德地图 Marker 样式 ----------
   高德把 Marker 的 content 插到自己的图层容器里，不在本组件的 DOM 子树中，
   所以 PlanView 的 <style scoped> 对这里不生效，必须写成全局样式。 */
.map-pin {
  position: relative;
  width: 24px;
  height: 24px;
  pointer-events: auto;
  cursor: pointer;
}

.map-pin-icon {
  width: 24px;
  height: 24px;
  line-height: 24px;
  text-align: center;
  border-radius: 50%;
  background: var(--pin-color, #c0392b);
  color: #fff;
  font-size: 12px;
  font-weight: 600;
  box-shadow: 0 2px 6px rgba(0, 0, 0, 0.25);
  border: 2px solid #fff;
}

/* 名称绝对定位挂在圆点下方，不占布局盒 —— 这样 anchor:'center' 正好落在圆点中心 */
.map-pin-label {
  position: absolute;
  top: 100%;
  left: 50%;
  transform: translateX(-50%);
  margin-top: 3px;
  padding: 1px 6px;
  border-radius: 3px;
  background: rgba(255, 255, 255, 0.94);
  color: #333;
  font-size: 11px;
  white-space: nowrap;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.15);
}

/* 酒店：方形深色 + "宿"字，和景点圆形针区分 */
.map-pin-hotel {
  width: 28px;
  height: 28px;
}

.map-pin-hotel .map-pin-icon {
  background: #1f2d3d;
  border-radius: 4px;
}

.map-pin-hotel .map-pin-label {
  background: #1f2d3d;
  color: #fff;
  font-weight: 600;
}

</style>
