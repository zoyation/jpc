<template>
  <div class="dashboard">
    <!-- 实时统计卡片 -->
    <el-card style="margin-bottom: 20px;">
      <template #header>
        <div class="card-header">
          <span class="title">流量监控</span>
          <div class="header-actions">
            <span class="refresh-time" v-if="lastRefresh">上次刷新：{{ lastRefresh }}</span>
            <el-switch v-model="autoRefresh" size="small" active-text="自动刷新" />
            <el-button type="primary" size="small" @click="refreshData">
              <el-icon><Refresh /></el-icon>刷新
            </el-button>
            <el-button size="small" @click="clearAll">
              <el-icon><Delete /></el-icon>清空
            </el-button>
          </div>
        </div>
      </template>

      <el-row :gutter="16">
        <el-col v-for="card in statCards" :key="card.label" :span="4">
          <div class="stat-card">
            <div class="stat-label">{{ card.label }}</div>
            <div class="stat-value" :class="card.className">{{ card.value }}</div>
          </div>
        </el-col>
      </el-row>
    </el-card>

    <!-- 连接信息 / 日志 / 应用流量 -->
    <el-card>
      <el-tabs v-model="activeTab">
        <!-- 实时连接信息 -->
        <el-tab-pane label="连接信息" name="connections">
          <div class="toolbar">
            <el-button-group>
              <el-button size="small" :type="connectionScope === 'active' ? 'primary' : ''"
                         @click="connectionScope = 'active'">
                活跃连接 {{ connectionStats.activeConnections || 0 }}
              </el-button>
              <el-button size="small" :type="connectionScope === 'history' ? 'primary' : ''"
                         @click="connectionScope = 'history'">
                历史连接 {{ recentConnections.length }}
              </el-button>
            </el-button-group>
          </div>

          <el-table :data="displayConnections" stripe border size="small" style="width: 100%"
                    max-height="520">
            <el-table-column prop="appName" label="应用" width="130" show-overflow-tooltip />
            <el-table-column prop="targetAddress" label="目标地址" width="180" show-overflow-tooltip />
            <el-table-column prop="formattedStartTime" label="时间" width="130" />
            <el-table-column label="状态" width="100" align="center">
              <template #default="{ row }">
                <el-tag :type="statusType(row.status)" size="small" effect="dark">
                  {{ statusText(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="proxyRule" label="代理规则" min-width="160" show-overflow-tooltip />
            <el-table-column label="代理" width="190" show-overflow-tooltip>
              <template #default="{ row }">
                {{ row.proxyServer }} {{ row.protocol }}
              </template>
            </el-table-column>
            <el-table-column prop="formattedSent" label="发送" width="100" align="right" />
            <el-table-column prop="formattedReceived" label="接收" width="100" align="right" />
            <el-table-column prop="formattedDuration" label="持续时间" width="100" align="right" />
            <el-table-column v-if="connectionScope === 'history'" prop="failReason"
                             label="失败原因" min-width="160" show-overflow-tooltip />
            <template #empty>
              <el-empty description="暂无连接信息" :image-size="60" />
            </template>
          </el-table>
        </el-tab-pane>

        <!-- 连接日志 -->
        <el-tab-pane label="连接日志" name="logs">
          <div class="log-toolbar">
            <span>共 {{ logs.length }} 条（最新在前）</span>
          </div>
          <div class="log-panel">
            <div v-for="(line, index) in logs" :key="index" class="log-line">{{ line }}</div>
            <el-empty v-if="!logs.length" description="暂无连接日志" :image-size="60" />
          </div>
        </el-tab-pane>

        <!-- 应用流量统计 -->
        <el-tab-pane label="应用流量" name="apps">
          <el-table :data="appStats" stripe border size="small" style="width: 100%" max-height="520">
            <el-table-column prop="appName" label="应用名称" min-width="160" show-overflow-tooltip />
            <el-table-column prop="totalRequests" label="连接数" width="100" align="right" />
            <el-table-column prop="formattedUpload" label="上传流量" width="120" align="right" />
            <el-table-column prop="formattedDownload" label="下载流量" width="120" align="right" />
            <el-table-column prop="formattedTotal" label="总流量" width="120" align="right" />
            <el-table-column prop="activeConnections" label="活跃连接" width="100" align="right" />
            <el-table-column label="最后请求时间" width="170">
              <template #default="{ row }">
                {{ formatTime(row.lastRequestTime) }}
              </template>
            </el-table-column>
            <template #empty>
              <el-empty description="暂无应用流量数据" :image-size="60" />
            </template>
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, watch } from 'vue'
import dayjs from 'dayjs'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getRealtimeTraffic, clearTrafficStats } from '@/api'

const stats = ref({})
const appStats = ref([])
const connectionStats = ref({})
const connections = ref([])
const recentConnections = ref([])
const logs = ref([])

const activeTab = ref('connections')
const connectionScope = ref('active')
const autoRefresh = ref(true)
const lastRefresh = ref('')

let timer = null

const statCards = computed(() => [
  { label: '总连接数', value: connectionStats.value.totalConnections || 0, className: 'primary' },
  { label: '活跃连接', value: connectionStats.value.activeConnections || 0, className: 'success' },
  { label: '失败连接', value: connectionStats.value.failedConnections || 0, className: 'danger' },
  { label: '总请求数', value: stats.value.totalRequests || 0, className: '' },
  { label: '总上传', value: stats.value.formattedUpload || '0 B', className: 'success' },
  { label: '总下载', value: stats.value.formattedDownload || '0 B', className: 'primary' }
])

const displayConnections = computed(() =>
  connectionScope.value === 'active' ? connections.value : recentConnections.value
)

function statusType(status) {
  return {
    CONNECTING: 'warning',
    ACTIVE: 'success',
    CLOSED: 'info',
    FAILED: 'danger'
  }[status] || 'info'
}

function statusText(status) {
  return {
    CONNECTING: '连接中',
    ACTIVE: '活跃',
    CLOSED: '已关闭',
    FAILED: '失败'
  }[status] || status || '-'
}

function formatTime(ms) {
  return ms ? dayjs(ms).format('MM.DD HH:mm:ss') : '-'
}

async function refreshData() {
  try {
    const res = await getRealtimeTraffic()
    if (res && res.success && res.data) {
      const data = res.data
      stats.value = data.stats || {}
      appStats.value = data.apps || []
      connectionStats.value = data.connectionStats || {}
      connections.value = data.connections || []
      recentConnections.value = data.recentConnections || []
      logs.value = data.logs || []
      lastRefresh.value = dayjs().format('HH:mm:ss')
    }
  } catch (e) {
    console.error('刷新流量监控数据失败', e)
  }
}

async function clearAll() {
  try {
    await ElMessageBox.confirm('确定清空所有流量统计、连接信息与日志吗？', '提示', {
      type: 'warning',
      confirmButtonText: '确定',
      cancelButtonText: '取消'
    })
    await clearTrafficStats()
    ElMessage.success('已清空')
    refreshData()
  } catch (e) {
    // 用户取消，不处理
  }
}

function startPolling() {
  stopPolling()
  timer = setInterval(refreshData, 3000)
}

function stopPolling() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

watch(autoRefresh, (val) => {
  if (val) startPolling()
  else stopPolling()
})

onMounted(() => {
  refreshData()
  if (autoRefresh.value) startPolling()
})

onUnmounted(stopPolling)
</script>

<style scoped>
.dashboard {
  padding: 4px;
}

.card-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.card-header .title {
  font-size: 18px;
  font-weight: bold;
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 12px;
}

.refresh-time {
  font-size: 12px;
  color: #909399;
}

.stat-card {
  text-align: center;
  padding: 18px 8px;
  border-radius: 8px;
  background: linear-gradient(135deg, #f5f7fa 0%, #ffffff 100%);
  transition: all 0.3s ease;
}

.stat-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.08);
}

.stat-label {
  font-size: 13px;
  color: #606266;
  margin-bottom: 8px;
}

.stat-value {
  font-size: 24px;
  font-weight: bold;
  color: #303133;
}

.stat-value.success { color: #67C23A; }
.stat-value.primary { color: #409EFF; }
.stat-value.danger { color: #F56C6C; }

.toolbar,
.log-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
  font-size: 12px;
  color: #909399;
}

.log-panel {
  height: 480px;
  overflow: auto;
  background: #f5f7fa;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  padding: 10px 12px;
}

.log-line {
  font-family: 'Consolas', 'Courier New', monospace;
  font-size: 12px;
  line-height: 22px;
  color: #303133;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
