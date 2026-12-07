<template>
  <div class="proxy-config">
    <!-- 上半部分：代理服务器管理 -->
    <el-card style="margin-bottom: 20px;">
      <template #header>
        <div style="display: flex; justify-content: space-between; align-items: center;">
          <span style="font-size: 18px; font-weight: bold;">代理服务器列表</span>
          <el-button type="primary" @click="showAddServerDialog">
            <el-icon><Plus /></el-icon>添加代理服务器
          </el-button>
        </div>
      </template>
      
      <!-- 代理服务器卡片列表 -->
      <div class="server-cards-container">
        <el-row :gutter="12">
          <el-col 
            v-for="(server, index) in servers" 
            :key="index" 
            :xs="12" 
            :sm="8" 
            :md="6" 
            :lg="4"
            style="margin-bottom: 12px;"
          >
            <el-card class="server-card" shadow="hover">
              <template #header>
                <div class="card-header">
                  <div class="server-info">
                    <span class="server-title">{{ server.host }}:{{ server.port }}</span>
                    <el-button 
                      type="primary" 
                      link 
                      size="small"
                      @click="copyServerAddress(server)"
                      class="copy-btn"
                    >
                      <el-icon><DocumentCopy /></el-icon>
                    </el-button>
                  </div>
                  <el-switch
                    :model-value="server.enabled"
                    @change="toggleServerStatus(index, !server.enabled)"
                    :active-text="'启用'"
                    :inactive-text="'禁用'"
                    inline-prompt
                    size="small"
                  />
                </div>
              </template>
              
              <div class="card-content">
                <div class="info-row">
                  <div class="info-item-inline">
                    <span class="label">协议:</span>
                    <el-tag type="success" size="small">{{ server.protocol }}</el-tag>
                  </div>
                  
                  <div class="info-item-inline">
                    <span class="label">认证:</span>
                    <el-tag :type="server.authEnabled ? 'success' : 'info'" size="small">
                      {{ server.authEnabled ? '是' : '否' }}
                    </el-tag>
                  </div>
                  
                  <div v-if="server.authEnabled && server.username" class="info-item-inline">
                    <span class="label">用户:</span>
                    <span class="value-inline">{{ server.username }}</span>
                  </div>
                </div>
                
                <div v-if="server.remark" class="info-item remark-item">
                  <span class="label">备注:</span>
                  <span class="value">{{ server.remark }}</span>
                </div>
              </div>
              
              <template #footer>
                <div class="card-actions">
                  <el-button 
                    type="primary" 
                    size="small" 
                    @click="editServer(index)"
                  >
                    编辑
                  </el-button>
                  <el-button 
                    type="warning"
                    size="small"
                    @click="cloneServer(index)"
                  >
                    克隆
                  </el-button>
                  <el-button 
                    type="info"
                    size="small"
                    @click="testServerConnection(server, index)"
                    :loading="testingIndex === index"
                  >
                    测试连接
                  </el-button>
                  <el-button
                    type="danger"
                    size="small" 
                    @click="deleteServer(index)"
                  >
                    删除
                  </el-button>
                </div>
              </template>
            </el-card>
          </el-col>
        </el-row>
        
        <!-- 空状态提示 -->
        <el-empty 
          v-if="servers.length === 0" 
          description="暂无代理服务器，请点击右上角添加"
        />
      </div>
    </el-card>
    
    <!-- 下半部分：代理规则配置 -->
    <el-card>
      <template #header>
        <div style="display: flex; justify-content: space-between; align-items: center;">
          <span style="font-size: 18px; font-weight: bold;">代理规则列表</span>
          <el-button type="primary" @click="showAddRuleDialog">
            <el-icon><Plus /></el-icon>添加规则
          </el-button>
        </div>
      </template>
      
      <!-- 执行顺序说明 -->
      <el-alert
        title="代理规则按从上到下的顺序依次匹配，第一条命中的规则生效。规则需同时满足“应用名称或应用路径匹配”和“目标地址匹配”才命中。可通过“上移”、“下移”按钮调整规则优先级。"
        type="warning"
        :closable="false"
        show-icon
        style="margin-bottom: 15px;"
      />
      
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
        <el-table-column prop="enabled" label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'danger'" size="small">
              {{ row.enabled ? '启用' : '停用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="420" fixed="right">
          <template #default="{ row, $index }">
            <el-button 
              type="primary" 
              size="small" 
              @click="editRule($index)"
            >
              编辑
            </el-button>
            <el-button 
              type="warning"
              size="small" 
              @click="cloneRule($index)"
            >
              克隆
            </el-button>
            <el-button 
              :type="row.enabled ? 'warning' : 'success'" 
              size="small" 
              @click="toggleRuleStatus($index)"
            >
              {{ row.enabled ? '停用' : '启用' }}
            </el-button>
            <el-button 
              v-if="$index > 0"
              type="info" 
              size="small" 
              @click="moveRuleUp($index)"
            >
              <el-icon><ArrowUp /></el-icon>
              上移
            </el-button>
            <el-button 
              v-if="$index < rules.length - 1"
              type="info" 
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
    
    <!-- 添加/编辑代理服务器对话框 -->
    <el-dialog
      v-model="serverDialogVisible"
      :title="isEditServer ? '编辑代理服务器' : '添加代理服务器'"
      width="500px"
      :close-on-click-modal="false"
    >
      <el-form :model="form" label-width="100px">
        <el-form-item label="主机地址" required>
          <el-input v-model="form.host" placeholder="例如：192.168.1.100" />
        </el-form-item>
        <el-form-item label="端口" required>
          <el-input-number v-model="form.port" :min="1" :max="65535" style="width: 100%;" />
        </el-form-item>
        <el-form-item label="协议类型" required>
          <el-select v-model="form.protocol" style="width: 100%;">
            <el-option label="SOCKS5" value="SOCKS5" />
            <el-option label="SOCKS4" value="SOCKS4" />
            <el-option label="HTTP" value="HTTP" />
            <el-option label="HTTPS" value="HTTPS" />
            <el-option label="JRP_P2P" value="JRP_P2P" />
          </el-select>
        </el-form-item>
        <el-form-item label="启用认证">
          <el-switch v-model="form.authEnabled" :disabled="isJrpP2pProtocol" />
        </el-form-item>
        <el-alert
          v-if="isJrpP2pProtocol"
          type="info"
          :closable="false"
          show-icon
          style="margin-bottom: 15px; width: 100%; padding: 8px 12px;"
        >
          <template #default>
            <span style="font-size: 13px; white-space: nowrap;">
              JRP P2P 模式强制启用用户名密码认证，用于打洞身份验证。
            </span>
          </template>
        </el-alert>
        <el-form-item v-if="shouldShowUsernameField" label="用户名/ID" required>
          <el-input v-model="form.username" :placeholder="getUsernamePlaceholder" style="width: 100%;" />
        </el-form-item>
        <el-form-item v-if="shouldShowPasswordField" label="密码" required>
          <el-input v-model="form.password" type="password" placeholder="请输入密码" style="width: 100%;" />
        </el-form-item>
        <el-form-item v-if="isSocks4Protocol" label="使用SOCKS4A">
          <el-switch v-model="form.socks4a" />
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="form.remark" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="测试地址">
          <el-input v-model="form.testAddress" placeholder="例如：https://www.baidu.com" style="width: 100%;">
            <template #append>
              <el-button @click="testProxy" :loading="testing">测试</el-button>
            </template>
          </el-input>
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="form.enabled" />
        </el-form-item>
      </el-form>
      
      <template #footer>
        <el-button @click="closeServerDialog">取消</el-button>
        <el-button type="primary" @click="submitServerForm">确定</el-button>
      </template>
    </el-dialog>
    
    <!-- 添加/编辑规则对话框 -->
    <el-dialog
      v-model="ruleDialogVisible"
      :title="isEditRule ? '编辑规则' : '添加规则'"
      width="700px"
      :close-on-click-modal="false"
    >
      <el-form :model="ruleForm" label-width="100px">
        <el-form-item label="应用名称" required>
          <el-input v-model="ruleForm.appName" placeholder="例如：chrome.exe, idea64.exe" clearable>
            <template #append>
              <el-button @click="selectAppName">
                <el-icon><FolderOpened /></el-icon>
                选择
              </el-button>
            </template>
          </el-input>
          <input
            ref="fileInputRef"
            type="file"
            accept=".exe,.bat,.cmd,.com,.msi"
            style="display: none;"
            @change="handleAppNameSelect"
          />
        </el-form-item>
        <el-form-item label="应用路径">
          <el-input v-model="ruleForm.appPath" placeholder="可选，用于精确匹配" />
        </el-form-item>
        <el-form-item label="操作类型" required>
          <el-radio-group v-model="ruleForm.action">
            <el-radio value="DIRECT">直连</el-radio>
            <el-radio value="BLOCK">终止</el-radio>
            <el-radio value="PROXY">代理服务器</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-row :gutter="20" v-if="ruleForm.action === 'PROXY'">
          <el-col :span="9">
            <el-form-item label="代理协议" required>
              <el-select v-model="ruleForm.protocol" style="width: 100%;" @change="onProtocolChange">
                <el-option label="SOCKS5" value="SOCKS5" />
                <el-option label="SOCKS4" value="SOCKS4" />
                <el-option label="HTTP" value="HTTP" />
                <el-option label="HTTPS" value="HTTPS" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="15">
            <el-form-item label="代理服务器" required>
              <div style="display: flex; gap: 10px; align-items: center; width: 100%;">
                <el-select
                  v-if="filteredServers.length > 0"
                  v-model="ruleForm.proxyServerIndex" 
                  placeholder="请选择代理服务器" 
                  clearable 
                  :key="ruleForm.protocol"
                  style="flex: 1;">
                  <el-option
                    v-for="(server, index) in filteredServers" 
                    :key="index" 
                    :label="`${server.host}:${server.port}${server.remark ? ' - ' + server.remark : ''}`" 
                    :value="server.originalIndex"
                  />
                </el-select>
                <el-input
                  v-else
                  placeholder="没有匹配的代理服务器"
                  disabled
                  style="flex: 1;"
                />
                <el-button type="primary" @click="showAddServerDialogFromRule">
                  <el-icon><Plus /></el-icon>
                  新增
                </el-button>
              </div>
            </el-form-item>
          </el-col>
        </el-row>
        <el-alert
            v-if="ruleForm.action === 'PROXY' && servers.length === 0"
            type="warning"
            :closable="false"
            show-icon
            style="margin-bottom: 20px; width: 100%; padding: 8px 12px;"
        >
          <template #default>
            <span style="font-size: 13px; white-space: nowrap;">
              请先添加代理服务器，点击下方“新增”按钮添加。
            </span>
          </template>
        </el-alert>
        <el-alert
            v-if="ruleForm.action === 'PROXY' && servers.length > 0 && filteredServers.length === 0"
            type="warning"
            :closable="false"
            show-icon
            style="margin-bottom: 20px; width: 100%; padding: 8px 12px;"
        >
          <template #default>
            <span style="font-size: 13px; white-space: nowrap;">
              当前选择的协议没有匹配的代理服务器，请点击新增按钮添加或修改现有服务器协议。
            </span>
          </template>
        </el-alert>
        <el-form-item label="目标地址">
          <el-input 
            v-model="ruleForm.targetHosts" 
            placeholder="例如：192.168.1.* 或 *.google.com 或 192.168.1.*,*.google.com,10.0.0.1"
            clearable
          />
        </el-form-item>
        <el-alert
          type="success"
          :closable="false"
          show-icon
          style="margin-bottom: 20px; width: 100%; padding: 8px 12px;"
        >
          <template #default>
            <span style="font-size: 13px; white-space: nowrap;">
              留空表示所有地址；单个地址：<code>192.168.1.*</code>；多个地址用逗号分隔：<code>192.168.1.*,*.example.com,10.0.0.1</code>
            </span>
          </template>
        </el-alert>
        <el-form-item label="目标端口">
          <el-input 
            v-model="ruleForm.targetPorts" 
            placeholder="例如：80 或 8000-9000 或 80,443,8000-9000"
            clearable
          />
        </el-form-item>
        <el-alert
          type="success"
          :closable="false"
          show-icon
          style="margin-bottom: 20px; width: 100%; padding: 8px 12px;"
        >
          <template #default>
            <span style="font-size: 13px; white-space: nowrap;">
              留空或输入 0 表示所有端口；单个端口：<code>80</code>；端口范围：<code>8000-9000</code>；组合：<code>80,443,8000-9000</code>
            </span>
          </template>
        </el-alert>
        <el-form-item label="描述">
          <el-input v-model="ruleForm.description" type="textarea" :rows="2" />
        </el-form-item>
        <el-form-item label="启用">
          <el-switch v-model="ruleForm.enabled" />
        </el-form-item>
      </el-form>
      
      <template #footer>
        <el-button @click="ruleDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitRuleForm">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted, computed, watch } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { ArrowUp, ArrowDown, FolderOpened, DocumentCopy } from '@element-plus/icons-vue'
import { getProxyServers, addProxyServer, updateProxyServer, deleteProxyServer, testProxyConnection, getRules, addRule, updateRule, deleteRule, getProcessPathsByName } from '@/api'

// 代理服务器相关
const servers = ref([])
const serverDialogVisible = ref(false)
const isEditServer = ref(false)
const editingServerIndex = ref(-1)
const testingIndex = ref(-1)
// 标记是否从规则对话框打开的代理服务器对话框
const openedFromRuleDialog = ref(false)
const form = ref({
  host: '',
  port: 8080,
  protocol: 'SOCKS5',
  username: '',
  password: '',
  authEnabled: false,
  userId: '',
  socks4a: false,
  remark: '',
  testAddress: '',
  enabled: true
})

const testing = ref(false)

// 文件选择相关
const fileInputRef = ref(null)

// 规则相关
const rules = ref([])
const ruleDialogVisible = ref(false)
const isEditRule = ref(false)
const editingRuleIndex = ref(-1)
const ruleForm = ref({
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

// 监听操作类型变化，当选择直连且目标地址为空时设置默认值
watch(() => ruleForm.value.action, (newAction) => {
  if (newAction === 'DIRECT' && (!ruleForm.value.targetHosts || ruleForm.value.targetHosts.trim() === '')) {
    ruleForm.value.targetHosts = 'localhost,127.0.0.1'
  }
})

// ==================== 代理服务器管理函数 ====================

// 加载代理服务器列表
const loadServers = async () => {
  try {
    const res = await getProxyServers()
    if (res.success) {
      servers.value = res.data || []
    }
  } catch (error) {
    console.error('加载代理服务器失败:', error)
    ElMessage.error('加载代理服务器失败')
  }
}

// 显示添加代理服务器对话框
const showAddServerDialog = () => {
  isEditServer.value = false
  editingServerIndex.value = -1
  openedFromRuleDialog.value = false // 标记为从主页面打开
  form.value = {
    host: '',
    port: 8080,
    protocol: 'SOCKS5',
    username: '',
    password: '',
    authEnabled: false,
    userId: '',
    socks4a: false,
    remark: '',
    testAddress: '',
    enabled: true
  }
  serverDialogVisible.value = true
}

// 监听协议变化，JRP_P2P 自动启用认证
watch(() => form.value.protocol, (newProtocol) => {
  if (newProtocol === 'JRP_P2P') {
    form.value.authEnabled = true
  }
})

// 从规则对话框中显示添加代理服务器对话框
const showAddServerDialogFromRule = () => {
  // 记录当前是否在规则编辑模式下
  isEditServer.value = false
  editingServerIndex.value = -1
  openedFromRuleDialog.value = true // 标记为从规则对话框打开
  form.value = {
    host: '',
    port: 8080,
    protocol: 'SOCKS5',
    username: '',
    password: '',
    authEnabled: false,
    userId: '',
    socks4a: false,
    remark: '',
    testAddress: '',
    enabled: true
  }
  serverDialogVisible.value = true
}

// 关闭代理服务器对话框
const closeServerDialog = () => {
  serverDialogVisible.value = false
  // 重置标志
  openedFromRuleDialog.value = false
}

// 编辑服务器
const editServer = (index) => {
  isEditServer.value = true
  editingServerIndex.value = index
  // 使用 Object.assign 确保正确复制所有字段
  const server = servers.value[index]
  form.value = {
    host: server.host || '',
    port: server.port || 8080,
    protocol: server.protocol || 'SOCKS5',
    username: server.username || '',
    password: server.password || '',
    authEnabled: server.authEnabled !== undefined ? server.authEnabled : false,
    userId: server.userId || '',
    socks4a: server.socks4a !== undefined ? server.socks4a : false,
    remark: server.remark || '',
    testAddress: server.testAddress || '',
    enabled: server.enabled !== undefined ? server.enabled : true,
    connectTimeout: server.connectTimeout || 10000,
    readTimeout: server.readTimeout || 30000
  }
  serverDialogVisible.value = true
}

// 提交代理服务器表单
const submitServerForm = async () => {
  if (!form.value.host) {
    ElMessage.warning('请输入主机地址')
    return
  }
  
  // 验证认证相关字段
  if (form.value.authEnabled || isJrpP2pProtocol.value) {
    if (isSocks4Protocol.value && !form.value.username) {
      ElMessage.warning('SOCKS4代理启用认证时必须输入用户ID')
      return
    }
    if ((form.value.protocol === 'SOCKS5' || form.value.protocol === 'HTTP' || 
         form.value.protocol === 'HTTPS' || form.value.protocol === 'JRP_P2P') && 
        (!form.value.username || !form.value.password)) {
      ElMessage.warning(`${form.value.protocol}代理必须输入用户名和密码`)
      return
    }
  }
  
  try {
    // 过滤掉 valid 字段，只保留需要的字段
    const serverData = {
      host: form.value.host,
      port: form.value.port,
      protocol: form.value.protocol,
      username: form.value.username || '',
      password: form.value.password || '',
      authEnabled: form.value.authEnabled,
      userId: form.value.userId || '',
      socks4a: form.value.socks4a,
      enabled: form.value.enabled,
      connectTimeout: form.value.connectTimeout || 10000,
      readTimeout: form.value.readTimeout || 30000,
      remark: form.value.remark || '',
      testAddress: form.value.testAddress || ''
    }
    
    if (isEditServer.value) {
      // 将索引转换为字符串传递给后端
      await updateProxyServer(String(editingServerIndex.value), serverData)
      servers.value[editingServerIndex.value] = { ...serverData }
      ElMessage.success('更新成功')
    } else {
      await addProxyServer(serverData)
      ElMessage.success('添加成功')
      
      // 如果是从规则对话框打开的，重新加载后自动选中新添加的服务器
      if (openedFromRuleDialog.value) {
        // 等待数据加载完成
        await loadServers()
        // 选中新添加的服务器（最后一个）
        if (servers.value.length > 0 && ruleDialogVisible.value) {
          ruleForm.value.proxyServerIndex = servers.value.length - 1
          ElMessage.success('已自动选中新添加的代理服务器')
        }
      }
    }
    serverDialogVisible.value = false
    if (!openedFromRuleDialog.value) {
      loadServers()
    }
  } catch (error) {
    ElMessage.error(isEditServer.value ? '更新失败' : '添加失败')
  }
}

// 删除服务器
const deleteServer = async (index) => {
  try {
    await ElMessageBox.confirm('确定要删除此代理服务器吗？', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning'
    })
    
    // 调用后端 API 删除
    await deleteProxyServer(String(index))
    ElMessage.success('删除成功')
    loadServers() // 重新加载列表
  } catch (error) {
    if (error !== 'cancel') {
      console.error('删除失败:', error)
      ElMessage.error('删除失败')
    }
  }
}

// 克隆服务器
const cloneServer = (index) => {
  const server = servers.value[index]
  isEditServer.value = false
  editingServerIndex.value = -1
  openedFromRuleDialog.value = false
  // 复制服务器配置，但清空备注并添加克隆标记
  form.value = {
    host: server.host || '',
    port: server.port || 8080,
    protocol: server.protocol || 'SOCKS5',
    username: server.username || '',
    password: server.password || '',
    authEnabled: server.authEnabled !== undefined ? server.authEnabled : false,
    userId: server.userId || '',
    socks4a: server.socks4a !== undefined ? server.socks4a : false,
    remark: server.remark ? `${server.remark} (克隆)` : '(克隆)',
    testAddress: server.testAddress || '',
    enabled: server.enabled !== undefined ? server.enabled : true,
    connectTimeout: server.connectTimeout || 10000,
    readTimeout: server.readTimeout || 30000
  }
  serverDialogVisible.value = true
  ElMessage.info('已复制配置，请修改后保存为新服务器')
}

// 切换服务器启用/禁用状态
const toggleServerStatus = async (index, newStatus) => {
  const server = servers.value[index]
  const action = newStatus ? '启用' : '禁用'
  
  try {
    await ElMessageBox.confirm(`确定要${action}此代理服务器吗？`, '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning'
    })
    
    // 更新本地状态
    server.enabled = newStatus
    
    // 调用后端 API 更新状态
    await updateProxyServer(String(index), { ...server })
    
    ElMessage.success(`${action}成功`)
  } catch (error) {
    if (error !== 'cancel') {
      console.error('更新状态失败:', error)
      ElMessage.error('更新状态失败')
      // 重新加载以恢复正确状态
      loadServers()
    }
    // 用户取消时不做任何操作，开关状态保持不变
  }
}

// ==================== 规则管理函数 ====================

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

// 显示添加规则对话框
const showAddRuleDialog = () => {
  isEditRule.value = false
  editingRuleIndex.value = -1
  // 如果有代理服务器，默认选中第一个
  const defaultProxyIndex = servers.value.length > 0 ? 0 : -1
  ruleForm.value = {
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
  ruleDialogVisible.value = true
}

// 编辑规则
const editRule = (index) => {
  isEditRule.value = true
  editingRuleIndex.value = index
  const rule = rules.value[index]
  ruleForm.value = {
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
  ruleDialogVisible.value = true
}

// 提交规则表单
const submitRuleForm = async () => {
  if (!ruleForm.value.appName) {
    ElMessage.warning('请输入应用名称')
    return
  }
  
  // 如果选择了代理服务器类型，必须选择具体的代理服务器
  if (ruleForm.value.action === 'PROXY' && (ruleForm.value.proxyServerIndex === -1 || ruleForm.value.proxyServerIndex === undefined)) {
    ElMessage.warning('请选择代理服务器')
    return
  }
  
  try {
    // 构建提交数据
    const ruleData = {
      appName: ruleForm.value.appName,
      appPath: ruleForm.value.appPath || '',
      action: ruleForm.value.action,
      protocol: ruleForm.value.protocol || '',
      proxyServerIndex: ruleForm.value.action === 'PROXY' ? ruleForm.value.proxyServerIndex : -1,
      targetHosts: ruleForm.value.targetHosts || '',
      targetPorts: ruleForm.value.targetPorts || '',
      description: ruleForm.value.description || '',
      enabled: ruleForm.value.enabled
    }
    
    if (isEditRule.value) {
      if (!ruleForm.value.id) {
        ElMessage.error('规则 ID 不存在')
        return
      }
      await updateRule(ruleForm.value.id, ruleData)
      ElMessage.success('更新成功')
    } else {
      await addRule(ruleData)
      ElMessage.success('添加成功')
    }
    ruleDialogVisible.value = false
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

// 克隆规则
const cloneRule = (index) => {
  const rule = rules.value[index]
  isEditRule.value = false
  editingRuleIndex.value = -1
  // 复制规则配置，添加克隆标记到描述中
  ruleForm.value = {
    appName: rule.appName || '',
    appPath: rule.appPath || '',
    action: rule.action || 'PROXY',
    protocol: rule.protocol || 'SOCKS5',
    proxyServerIndex: rule.proxyServerIndex !== undefined ? rule.proxyServerIndex : -1,
    targetHosts: rule.targetHosts || '',
    targetPorts: rule.targetPorts || '',
    description: rule.description ? `${rule.description} (克隆)` : '(克隆)',
    enabled: rule.enabled !== undefined ? rule.enabled : true
  }
  ruleDialogVisible.value = true
  ElMessage.info('已复制配置，请修改后保存为新规则')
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

// 切换规则启用/停用状态
const toggleRuleStatus = async (index) => {
  const rule = rules.value[index]
  const action = rule.enabled ? '启用' : '停用'
  
  if (!rule.id) {
    ElMessage.error('规则 ID 不存在')
    return
  }
  
  try {
    await ElMessageBox.confirm(`确定要${action}此规则吗？`, '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning'
    })
    
    const newStatus = !rule.enabled
    // 调用后端 API 更新状态
    await updateRule(rule.id, { ...rule, enabled: newStatus })
    
    // 更新本地数据
    rules.value[index].enabled = newStatus
    
    ElMessage.success(`${action}成功`)
  } catch (error) {
    if (error !== 'cancel') {
      console.error('更新状态失败:', error)
      ElMessage.error('更新状态失败')
      // 重新加载以恢复正确状态
      loadRules()
    }
  }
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

// 根据索引获取代理服务器名称
const getProxyServerName = (serverIndex) => {
  if (serverIndex === -1 || serverIndex === undefined || serverIndex === null) {
    return '-'
  }
  const server = servers.value[serverIndex]
  if (server) {
    return `${server.host}:${server.port} (${server.protocol})`
  }
  return '未知服务器'
}


// 测试代理连接
const testProxy = async () => {
  if (!form.value.host || !form.value.port) {
    ElMessage.warning('请先填写代理服务器地址和端口')
    return
  }
  
  const testAddress = form.value.testAddress || 'https://www.baidu.com'
  
  testing.value = true
  try {
    // 构建代理配置对象
    const proxyConfig = {
      host: form.value.host,
      port: form.value.port,
      protocol: form.value.protocol,
      username: form.value.username || '',
      password: form.value.password || '',
      authEnabled: form.value.authEnabled,
      userId: form.value.userId || '',
      socks4a: form.value.socks4a,
      connectTimeout: form.value.connectTimeout || 10000,
      readTimeout: form.value.readTimeout || 30000,
      testAddress: testAddress
    }
    
    // 调用后端测试接口
    const res = await testProxyConnection(proxyConfig)
    
    if (res.success) {
      ElMessage.success({
        message: `代理测试成功！响应时间：${res.data.responseTime}ms`,
        duration: 3000
      })
    } else {
      // 处理多行错误消息
      const errorMessage = res.message || '未知错误'
      ElMessage.error({
        message: errorMessage,
        duration: 5000,
        showClose: true
      })
    }
  } catch (error) {
    // 处理多行错误消息
    const errorMessage = error.response?.data?.message || error.message || '网络连接失败'
    ElMessage.error({
      message: errorMessage,
      duration: 5000,
      showClose: true
    })
  } finally {
    testing.value = false
  }
}

// 测试列表中的代理连接
const testServerConnection = async (server, index) => {
  const testAddress = server.testAddress || 'https://www.baidu.com'

  testingIndex.value = index
  try {
    const proxyConfig = {
      host: server.host,
      port: server.port,
      protocol: server.protocol,
      username: server.username || '',
      password: server.password || '',
      authEnabled: server.authEnabled,
      userId: server.userId || '',
      socks4a: server.socks4a,
      connectTimeout: server.connectTimeout || 10000,
      readTimeout: server.readTimeout || 30000,
      testAddress: testAddress
    }

    const res = await testProxyConnection(proxyConfig)

    if (res.success) {
      ElMessage.success({
        message: `代理 ${server.host}:${server.port} 测试成功！响应时间：${res.data.responseTime}ms`,
        duration: 3000
      })
    } else {
      // 处理多行错误消息
      const errorMessage = res.message || '未知错误'
      ElMessage.error({
        message: errorMessage,
        duration: 5000,
        showClose: true
      })
    }
  } catch (error) {
    // 处理多行错误消息
    const errorMessage = error.response?.data?.message || error.message || '网络连接失败'
    ElMessage.error({
      message: errorMessage,
      duration: 5000,
      showClose: true
    })
  } finally {
    testingIndex.value = -1
  }
}

// 获取协议类型标签样式
const getProtocolType = (protocol) => {
  const types = {
    'SOCKS5': '',
    'SOCKS4': 'info',
    'HTTP': 'warning',
    'HTTPS': 'success'
  }
  return types[protocol] || ''
}

// 计算属性：是否为SOCKS4协议
const isSocks4Protocol = computed(() => {
  return form.value.protocol === 'SOCKS4'
})

// 计算属性：是否为JRP P2P协议
const isJrpP2pProtocol = computed(() => {
  return form.value.protocol === 'JRP_P2P'
})

// 计算属性：是否应该显示用户名字段
const shouldShowUsernameField = computed(() => {
  if (!form.value.authEnabled) return false
  // SOCKS4需要用户ID，其他协议需要用户名
  return true
})

// 计算属性：是否应该显示密码字段
const shouldShowPasswordField = computed(() => {
  if (!form.value.authEnabled) return false
  // JRP P2P、SOCKS5、HTTP、HTTPS需要密码
  return form.value.protocol !== 'SOCKS4'
})

// 计算属性：获取用户名占位符文本
const getUsernamePlaceholder = computed(() => {
  return form.value.protocol === 'SOCKS4' ? '请输入用户ID' : '请输入用户名'
})

// 计算属性：根据选择的协议过滤代理服务器
const filteredServers = computed(() => {
  if (ruleForm.value.action !== 'PROXY' || !ruleForm.value.protocol) {
    return servers.value.map((server, index) => ({ ...server, originalIndex: index }))
  }
  
  console.log('filteredServers 计算:', {
    当前协议: ruleForm.value.protocol,
    服务器列表: servers.value.map(s => ({ host: s.host, port: s.port, protocol: s.protocol })),
    过滤结果: servers.value.filter(s => s.protocol === ruleForm.value.protocol).length
  })
  
  // 过滤出与选择协议匹配的服务器
  return servers.value
    .map((server, index) => ({ ...server, originalIndex: index }))
    .filter(server => server.protocol === ruleForm.value.protocol)
})

// 当协议改变时，重新加载代理服务器数据并自动选中第一个匹配的
const onProtocolChange = async () => {
  // 清空当前选择
  ruleForm.value.proxyServerIndex = -1
  
  // 重新加载代理服务器数据
  try {
    const res = await getProxyServers()
    if (res.success) {
      // 强制更新 servers，确保响应式
      servers.value = [...(res.data || [])]
      
      console.log('协议切换后重新加载服务器:', ruleForm.value.protocol, '总数:', servers.value.length, '过滤后:', filteredServers.value.length)
      
      // 等待 Vue 更新 DOM
      await new Promise(resolve => setTimeout(resolve, 0))
      
      // 如果有匹配的服务器，默认选中第一个
      if (filteredServers.value.length > 0) {
        ruleForm.value.proxyServerIndex = filteredServers.value[0].originalIndex
        console.log('自动选中第一个服务器:', filteredServers.value[0])
      } else {
        console.log('没有匹配的服务器')
      }
    }
  } catch (error) {
    console.error('重新加载代理服务器失败:', error)
    ElMessage.error('重新加载代理服务器失败')
  }
}

// 选择应用名称
const selectAppName = () => {
  if (fileInputRef.value) {
    fileInputRef.value.click()
  }
}

// 处理应用名称文件选择
const handleAppNameSelect = async (event) => {
  const file = event.target.files[0]
  // 清空 input，允许重复选择同一文件
  event.target.value = ''
  if (!file) return

  // 浏览器只提供文件名，拿不到真实路径；只有在桌面壳（如 Electron）里才有 file.path
  const fullPath = file.path || ''
  ruleForm.value.appName = fullPath.split(/[\\/]/).pop() || file.name
  ruleForm.value.appPath = fullPath

  if (!fullPath) {
    await fillAppPathFromRunningProcess(ruleForm.value.appName)
  }
}

// 从正在运行的进程里查找同名进程，自动填充应用路径
const fillAppPathFromRunningProcess = async (appName) => {
  try {
    const res = await getProcessPathsByName(appName)
    const paths = (res.success && res.data && res.data.paths) || []
    if (paths.length > 0) {
      ruleForm.value.appPath = paths[0]
      ElMessage.success({
        message: paths.length > 1
          ? `已选择: ${appName}，有 ${paths.length} 个同名进程，已填入第一个的路径`
          : `已选择: ${appName}，已自动填入应用路径`,
        duration: 3000
      })
    } else {
      ElMessage.info(`已选择: ${appName}，未找到运行中的同名进程，请手动填写应用路径`)
    }
  } catch (error) {
    console.error('查找应用路径失败:', error)
    ElMessage.warning(`已选择: ${appName}，查找应用路径失败，请手动填写`)
  }
}

// 复制服务器地址
const copyServerAddress = async (server) => {
  const address = `${server.host}:${server.port}`
  try {
    await navigator.clipboard.writeText(address)
    ElMessage.success(`已复制: ${address}`)
  } catch (error) {
    // 降级方案：使用传统方法复制
    const textarea = document.createElement('textarea')
    textarea.value = address
    textarea.style.position = 'fixed'
    textarea.style.opacity = '0'
    document.body.appendChild(textarea)
    textarea.select()
    try {
      document.execCommand('copy')
      ElMessage.success(`已复制: ${address}`)
    } catch (err) {
      ElMessage.error('复制失败')
    }
    document.body.removeChild(textarea)
  }
}

onMounted(() => {
  loadServers()
  loadRules()
})
</script>

<style scoped>
.proxy-config {
  padding: 0;
}

.server-cards-container {
  min-height: 200px;
}

.server-card {
  height: 100%;
  transition: all 0.3s ease;
  border-radius: 6px;
}

.server-card :deep(.el-card__header) {
  padding: 10px 12px;
}

.server-card :deep(.el-card__body) {
  padding: 8px 12px;
}

.server-card :deep(.el-card__footer) {
  padding: 8px 12px;
}

.server-card:hover {
  transform: translateY(-5px);
  box-shadow: 0 10px 25px rgba(0, 0, 0, 0.1);
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.server-info {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 1;
  min-width: 0;
}

.server-title {
  font-weight: bold;
  font-size: 14px;
  color: #303133;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.copy-btn {
  flex-shrink: 0;
  padding: 2px;
}

.card-content {
  padding: 5px 0;
}

.info-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 6px;
  padding: 3px 0;
  border-bottom: 1px solid #f5f5f5;
  min-height: 24px;
  flex-wrap: wrap;
}

.info-item-inline {
  display: flex;
  align-items: center;
  gap: 4px;
}

.value-inline {
  color: #909399;
  font-size: 12px;
  max-width: 80px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.info-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
  padding: 3px 0;
  border-bottom: 1px solid #f5f5f5;
  min-height: 24px;
}

.info-item:last-child {
  border-bottom: none;
  margin-bottom: 0;
}

.remark-item {
  margin-top: 4px;
}

.label {
  font-weight: 500;
  color: #606266;
  font-size: 12px;
  flex-shrink: 0;
}

.value {
  color: #909399;
  font-size: 12px;
  text-align: right;
  max-width: 100px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  flex: 1;
  margin-left: 8px;
}

.card-actions {
  display: flex;
  justify-content: space-between;
  gap: 6px;
}

.card-actions .el-button {
  flex: 1;
  padding: 5px 8px;
  font-size: 12px;
}
</style>
