<template>
  <div class="dashboard">
    <!-- 总流量统计卡片 -->
    <el-card style="margin-bottom: 20px;">
      <template #header>
        <div class="card-header">
          <span style="font-size: 18px; font-weight: bold;">流量监控</span>
          <el-button type="primary" size="small" @click="refreshData">
            <el-icon><Refresh /></el-icon>刷新
          </el-button>
        </div>
      </template>
      
      <el-row :gutter="20">
        <el-col :span="8">
          <div class="stat-card">
            <div class="stat-label">总请求数</div>
            <div class="stat-value">{{ totalStats.totalRequests || 0 }}</div>
          </div>
        </el-col>
        
        <el-col :span="8">
          <div class="stat-card">
            <div class="stat-label">总上传</div>
            <div class="stat-value success">{{ totalStats.uploadBytes || '0 B' }}</div>
          </div>
        </el-col>
        
        <el-col :span="8">
          <div class="stat-card">
            <div class="stat-label">总下载</div>
            <div class="stat-value primary">{{ totalStats.downloadBytes || '0 B' }}</div>
          </div>
        </el-col>
      </el-row>
    </el-card>
    
    <!-- 应用流量排行 -->
    <el-card>
      <template #header>
        <div class="card-header">
          <span style="font-size: 18px; font-weight: bold;">应用流量统计</span>
        </div>
      </template>
      
      <el-table :data="appStats" stripe style="width: 100%">
        <el-table-column prop="appName" label="应用名称" width="180" />
        <el-table-column prop="totalRequests" label="请求数" width="100" />
        <el-table-column prop="uploadBytes" label="上传流量" width="120" />
        <el-table-column prop="downloadBytes" label="下载流量" width="120" />
        <el-table-column prop="activeConnections" label="活跃连接" width="100" />
        <el-table-column prop="lastRequestTime" label="最后请求时间" width="180">
          <template #default="{ row }">
            {{ formatTime(row.lastRequestTime) }}
          </template>
        </el-table-column>
        <el-table-column label="操作">
          <template #default="{ row }">
            <el-button 
              type="danger" 
              size="small" 
              @click="clearAppStats(row.appName)"
            >
              清除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
  </div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import { getTrafficStats, clearTrafficStats } from '@/api'
import dayjs from 'dayjs'

const totalStats = ref({})
const appStats = ref([])

// 加载流量数据
const loadTrafficData = async () => {
  try {
    const res = await getTrafficStats()
    if (res.success) {
      totalStats.value = JSON.parse(res.data.total)
      appStats.value = Object.values(JSON.parse(res.data.apps))
    }
  } catch (error) {
    console.error('加载流量数据失败:', error)
  }
}

// 刷新数据
const refreshData = () => {
  loadTrafficData()
  ElMessage.success('数据已刷新')
}

// 清除应用统计
const clearAppStats = async (appName) => {
  try {
    await clearTrafficStats(appName)
    ElMessage.success('已清除统计')
    loadTrafficData()
  } catch (error) {
    ElMessage.error('清除失败')
  }
}

// 格式化时间
const formatTime = (timestamp) => {
  if (!timestamp) return '-'
  return dayjs(timestamp).format('YYYY-MM-DD HH:mm:ss')
}

// 每 5 秒自动刷新
let refreshTimer = null

onMounted(() => {
  loadTrafficData()
  refreshTimer = setInterval(loadTrafficData, 5000)
})

// 离开页面时停止轮询，避免定时器泄漏继续请求
onBeforeUnmount(() => {
  if (refreshTimer) {
    clearInterval(refreshTimer)
    refreshTimer = null
  }
})
</script>

<style scoped>
.dashboard {
  padding: 0;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.stat-card {
  text-align: center;
  padding: 20px;
  border-radius: 8px;
  background: linear-gradient(135deg, #f5f7fa 0%, #ffffff 100%);
  transition: all 0.3s ease;
}

.stat-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
}

.stat-label {
  font-size: 14px;
  color: #909399;
  margin-bottom: 10px;
}

.stat-value {
  font-size: 36px;
  font-weight: bold;
  padding: 10px 0;
}

.stat-value.success {
  color: #67C23A;
}

.stat-value.primary {
  color: #409EFF;
}
</style>
