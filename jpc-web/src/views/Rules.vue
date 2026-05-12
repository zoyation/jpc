<template>
  <div class="rules">
    <h2>代理规则配置</h2>
    
    <el-card style="margin-bottom: 20px;">
      <el-button type="primary" @click="showAddDialog">
        <el-icon><Plus /></el-icon>添加规则
      </el-button>
    </el-card>
    
    <el-card>
      <el-table :data="rules" stripe style="width: 100%">
        <el-table-column prop="appName" label="应用名称" min-width="120" />
        <el-table-column prop="appPath" label="应用路径" min-width="150" show-overflow-tooltip />
        <el-table-column label="操作类型" width="90">
          <template #default="{ row }">
            <el-tag v-if="row.action === 'DIRECT'" type="info" size="small">直连</el-tag>
            <el-tag v-else-if="row.action === 'BLOCK'" type="danger" size="small">终止</el-tag>
            <el-tag v-else-if="row.action === 'PROXY'" type="success" size="small">代理</el-tag>
            <el-tag v-else type="info" size="small">{{ row.action }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="targetHosts" label="目标地址" min-width="150" show-overflow-tooltip />
        <el-table-column prop="targetPorts" label="目标端口" width="120">
          <template #default="{ row }">
            {{ row.targetPorts || '所有' }}
          </template>
        </el-table-column>
        <el-table-column label="代理服务器" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">
            <span v-if="row.action === 'PROXY' && row.proxyServerIndex !== undefined && row.proxyServerIndex !== -1">
              {{ getProxyServerName(row.proxyServerIndex) }}
            </span>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="描述" min-width="150" show-overflow-tooltip />
        <el-table-column prop="enabled" label="状态" width="70">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'danger'" size="small">
              {{ row.enabled ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="280" fixed="right">
          <template #default="{ row, $index }">
            <el-button 
              type="primary" 
              size="small" 
              @click="editRule($index)"
            >
              编辑
            </el-button>
            <el-button 
              v-if="$index > 0"
              type="warning" 
              size="small" 
              @click="moveRuleUp($index)"
            >
              <el-icon><ArrowUp /></el-icon>
              上移
            </el-button>
            <el-button 
              v-if="$index < rules.length - 1"
              type="warning" 
              size="small" 
              @click="moveRuleDown($index)"
            >
              <el-icon><ArrowDown /></el-icon>
              下移
            </el-button>
            <el-button 
              type="danger" 
              size="small" 
              @click="deleteRuleLocal($index)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
    
    <!-- 添加/编辑规则对话框 -->
    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑规则' : '添加规则'"
      width="600px"
    >
      <el-form :model="form" label-width="120px">
        <el-form-item label="应用名称" required>
          <el-input v-model="form.appName" placeholder="例如：chrome.exe, idea64.exe" />
        </el-form-item>
        <el-form-item label="应用路径">
          <el-input v-model="form.appPath" placeholder="可选，用于精确匹配" />
        </el-form-item>
        <el-form-item label="操作类型" required>
          <el-radio-group v-model="form.action">
            <el-radio value="DIRECT">直连</el-radio>
            <el-radio value="BLOCK">终止</el-radio>
            <el-radio value="PROXY">代理服务器</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="form.action === 'PROXY'" label="代理协议" required>
          <el-select v-model="form.protocol" style="width: 100%;">
            <el-option label="SOCKS5" value="SOCKS5" />
            <el-option label="SOCKS4" value="SOCKS4" />
            <el-option label="HTTP" value="HTTP" />
            <el-option label="HTTPS" value="HTTPS" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="form.action === 'PROXY'" label="代理服务器" required>
          <el-select
             v-if="proxyServers.length > 0"
            v-model="form.proxyServerIndex" 
            placeholder="请选择代理服务器" 
            clearable 
            style="width: 100%;">
            <el-option
              v-for="(server, index) in proxyServers" 
              :key="index" 
              :label="`${server.host}:${server.port} (${server.protocol})${server.remark ? ' - ' + server.remark : ''}`" 
              :value="index"
            />
          </el-select>
          <el-alert
              v-if="proxyServers.length === 0"
              title="请先添加代理服务器"
              type="warning"
              description='在“代理服务器管理”页面添加代理服务器后，再来配置规则。'
              :closable="false"
              style="margin-bottom: 20px;"
          />
        </el-form-item>
        <el-form-item label="目标地址">
          <el-input v-model="form.targetHosts" placeholder="支持IP、域名及通配符，如：192.168.1.* 或 *.google.com" />
          <div style="color: #909399; font-size: 12px; margin-top: 5px;">
            支持IP地址、域名及通配符匹配，例如：192.168.1.*、*.example.com、10.0.0.1
          </div>
        </el-form-item>
        <el-form-item label="目标端口">
          <el-input 
            v-model="form.targetPorts" 
            placeholder="例如：80 或 8000-9000 或 80,443,8000-9000"
            clearable
          />
          <div style="color: #909399; font-size: 12px; margin-top: 5px;">
            留空或输入 0 表示所有端口；单个端口：80；端口范围：8000-9000；组合：80,443,8000-9000
          </div>
        </el-form-item>
        <el-form-item label="描述">
          <el-input v-model="form.description" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="form.enabled" />
        </el-form-item>
      </el-form>
      
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitForm">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ArrowUp, ArrowDown } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getRules, addRule, updateRule, deleteRule, getProxyServers } from '@/api'

const rules = ref([])
const proxyServers = ref([])
const dialogVisible = ref(false)
const isEdit = ref(false)
const editingIndex = ref(-1)
const form = ref({
  appName: '',
  appPath: '',
  action: 'PROXY',
  protocol: 'SOCKS5',
  proxyServerIndex: -1,
  targetHosts: '',
  targetPorts: '',
  description: '',
  enabled: true
})

// 加载规则列表
const loadRules = async () => {
  try {
    const res = await getRules()
    if (res.success) {
      rules.value = res.data || []
    }
  } catch (error) {
    console.error('加载规则失败:', error)
    ElMessage.error('加载规则失败')
  }
}

// 加载代理服务器列表
const loadProxyServers = async () => {
  try {
    const res = await getProxyServers()
    if (res.success) {
      proxyServers.value = res.data || []
    }
  } catch (error) {
    console.error('加载代理服务器失败:', error)
  }
}

// 显示添加对话框
const showAddDialog = () => {
  isEdit.value = false
  editingIndex.value = -1
  // 如果有代理服务器，默认选中第一个
  const defaultProxyIndex = proxyServers.value.length > 0 ? 0 : -1
  form.value = {
    appName: '',
    appPath: '',
    action: 'PROXY',
    protocol: 'SOCKS5',
    proxyServerIndex: defaultProxyIndex,
    targetHosts: '',
    targetPorts: '',
    description: '',
    enabled: true
  }
  dialogVisible.value = true
}

// 编辑规则
const editRule = (index) => {
  isEdit.value = true
  editingIndex.value = index
  const rule = rules.value[index]
  form.value = {
    id: rule.id,
    appName: rule.appName || '',
    appPath: rule.appPath || '',
    action: rule.action || 'PROXY',
    protocol: rule.protocol || 'SOCKS5',
    proxyServerIndex: rule.proxyServerIndex !== undefined ? rule.proxyServerIndex : -1,
    targetHosts: rule.targetHosts || '',
    targetPorts: rule.targetPorts || '',
    description: rule.description || '',
    enabled: rule.enabled !== undefined ? rule.enabled : true
  }
  dialogVisible.value = true
}

// 提交表单
const submitForm = async () => {
  if (!form.value.appName) {
    ElMessage.warning('请输入应用名称')
    return
  }
  
  // 如果选择了代理服务器类型，必须选择具体的代理服务器
  if (form.value.action === 'PROXY' && (form.value.proxyServerIndex === -1 || form.value.proxyServerIndex === undefined)) {
    ElMessage.warning('请选择代理服务器')
    return
  }
  
  try {
    // 构建提交数据
    const ruleData = {
      appName: form.value.appName,
      appPath: form.value.appPath || '',
      action: form.value.action,
      protocol: form.value.protocol || '',
      proxyServerIndex: form.value.action === 'PROXY' ? form.value.proxyServerIndex : -1,
      targetHosts: form.value.targetHosts || '',
      targetPorts: form.value.targetPorts || '',
      description: form.value.description || '',
      enabled: form.value.enabled
    }
    
    if (isEdit.value) {
      if (!form.value.id) {
        ElMessage.error('规则 ID 不存在')
        return
      }
      await updateRule(form.value.id, ruleData)
      ElMessage.success('更新成功')
    } else {
      await addRule(ruleData)
      ElMessage.success('添加成功')
    }
    dialogVisible.value = false
    loadRules() // 重新加载列表
  } catch (error) {
    console.error('操作失败:', error)
    ElMessage.error('操作失败')
  }
}

// 删除规则
const deleteRuleLocal = async (index) => {
  try {
    await ElMessageBox.confirm('确定要删除此规则吗？', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning'
    })
    
    const rule = rules.value[index]
    if (!rule.id) {
      ElMessage.error('规则 ID 不存在')
      return
    }
    
    // 调用后端 API 删除
    await deleteRule(rule.id)
    ElMessage.success('删除成功')
    loadRules() // 重新加载列表
  } catch (error) {
    if (error !== 'cancel') {
      console.error('删除失败:', error)
      ElMessage.error('删除失败')
    }
  }
}

// 上移规则
const moveRuleUp = async (index) => {
  if (index === 0) return
  
  const rule = rules.value[index]
  if (!rule.id) {
    ElMessage.error('规则 ID 不存在')
    return
  }
  
  // 交换位置
  const temp = rules.value[index]
  rules.value[index] = rules.value[index - 1]
  rules.value[index - 1] = temp
  
  // 重新计算所有规则的优先级并更新到后端
  await updateRulesPriority()
  ElMessage.success('已上移')
}

// 下移规则
const moveRuleDown = async (index) => {
  if (index === rules.value.length - 1) return
  
  const rule = rules.value[index]
  if (!rule.id) {
    ElMessage.error('规则 ID 不存在')
    return
  }
  
  // 交换位置
  const temp = rules.value[index]
  rules.value[index] = rules.value[index + 1]
  rules.value[index + 1] = temp
  
  // 重新计算所有规则的优先级并更新到后端
  await updateRulesPriority()
  ElMessage.success('已下移')
}

// 更新所有规则的优先级
const updateRulesPriority = async () => {
  try {
    // 为每个规则分配新的优先级（索引 + 1）
    const updatePromises = rules.value.map((rule, index) => {
      if (rule.id) {
        return updateRule(rule.id, { ...rule, priority: index + 1 })
      }
      return Promise.resolve()
    })
    
    await Promise.all(updatePromises)
  } catch (error) {
    console.error('更新优先级失败:', error)
    ElMessage.error('更新优先级失败')
    // 重新加载列表以恢复正确顺序
    loadRules()
  }
}

// 获取协议类型标签样式
const getProtocolType = (protocol) => {
  const types = {
    'SOCKS5': '',
    'SOCKS4': 'info',
    'HTTP': 'warning',
    'HTTPS': 'success',
    'DIRECT': 'info'
  }
  return types[protocol] || ''
}

// 根据索引获取代理服务器名称
const getProxyServerName = (serverIndex) => {
  if (serverIndex === -1 || serverIndex === undefined || serverIndex === null) {
    return '-'
  }
  const server = proxyServers.value[serverIndex]
  if (server) {
    return `${server.host}:${server.port} (${server.protocol})`
  }
  return '未知服务器'
}

onMounted(() => {
  loadRules()
  loadProxyServers()
})
</script>

<style scoped>
.rules {
  padding: 20px;
}
</style>
