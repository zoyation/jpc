<template>
  <div class="proxy-servers">
    <h2>代理服务器管理</h2>
    
    <el-card style="margin-bottom: 20px;">
      <el-button type="primary" @click="showAddDialog">
        <el-icon><Plus /></el-icon>添加代理服务器
      </el-button>
    </el-card>
    
    <el-card>
      <el-table :data="servers" stripe style="width: 100%">
        <el-table-column prop="host" label="主机地址" width="180" />
        <el-table-column prop="port" label="端口" width="80" />
        <el-table-column prop="protocol" label="协议类型" width="100">
          <template #default="{ row }">
            <el-tag :type="getProtocolType(row.protocol)">{{ row.protocol }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="authEnabled" label="启用认证" width="100">
          <template #default="{ row }">
            <el-tag :type="row.authEnabled ? 'success' : 'info'">
              {{ row.authEnabled ? '是' : '否' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="username" label="用户名" width="120" />
        <el-table-column prop="enabled" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'danger'">
              {{ row.enabled ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="remark" label="备注" />
        <el-table-column label="操作" width="400">
          <template #default="{ row, $index }">
            <el-button 
              type="primary" 
              size="small" 
              @click="editServer($index)"
            >
              编辑
            </el-button>
            <el-button 
              v-if="!isDefaultServer($index)"
              type="warning" 
              size="small" 
              @click="setDefaultServer($index)"
            >
              设为默认
            </el-button>
            <el-button 
              v-else
              type="success" 
              size="small" 
              disabled
            >
              当前默认
            </el-button>
            <el-button 
              type="info"
              size="small"
              @click="testServerConnection(row)"
              :loading="testingIndex === $index"
            >
              测试连接
            </el-button>
            <el-button
              type="danger"
              size="small" 
              @click="deleteServer($index)"
            >
              删除
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>
    
    <!-- 添加/编辑代理服务器对话框 -->
    <el-dialog
      v-model="dialogVisible"
      :title="isEdit ? '编辑代理服务器' : '添加代理服务器'"
      width="500px"
    >
      <el-form :model="form" label-width="120px">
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
          </el-select>
        </el-form-item>
        <el-form-item label="启用认证">
          <el-switch v-model="form.authEnabled" />
        </el-form-item>
        <el-form-item v-if="shouldShowUsernameField" label="用户名/用户ID" required>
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
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitForm">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted, computed } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getProxyServers, addProxyServer, updateProxyServer, deleteProxyServer, setDefaultProxyServer, testProxyConnection } from '@/api'

const servers = ref([])
const dialogVisible = ref(false)
const isEdit = ref(false)
const editingIndex = ref(-1)
const defaultServerIndex = ref(-1)
const testingIndex = ref(-1)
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

// 显示添加对话框
const showAddDialog = () => {
  isEdit.value = false
  editingIndex.value = -1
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
  dialogVisible.value = true
}

// 编辑服务器
const editServer = (index) => {
  isEdit.value = true
  editingIndex.value = index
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
  dialogVisible.value = true
}

// 提交表单
const submitForm = async () => {
  if (!form.value.host) {
    ElMessage.warning('请输入主机地址')
    return
  }
  
  // 验证认证相关字段
  if (form.value.authEnabled) {
    if (isSocks4Protocol.value && !form.value.username) {
      ElMessage.warning('SOCKS4代理启用认证时必须输入用户ID')
      return
    }
    if ((form.value.protocol === 'SOCKS5' || form.value.protocol === 'HTTP' || form.value.protocol === 'HTTPS') && 
        (!form.value.username || !form.value.password)) {
      ElMessage.warning('SOCKS5/HTTP/HTTPS代理启用认证时必须输入用户名和密码')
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
    
    if (isEdit.value) {
      // 将索引转换为字符串传递给后端
      await updateProxyServer(String(editingIndex.value), serverData)
      servers.value[editingIndex.value] = { ...serverData }
      ElMessage.success('更新成功')
    } else {
      await addProxyServer(serverData)
      ElMessage.success('添加成功')
    }
    dialogVisible.value = false
    loadServers()
  } catch (error) {
    ElMessage.error(isEdit.value ? '更新失败' : '添加失败')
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

// 设为默认服务器
const setDefaultServer = async (index) => {
  try {
    // TODO: 需要后端支持 ID
    defaultServerIndex.value = index
    ElMessage.success('已设置为默认代理服务器')
  } catch (error) {
    ElMessage.error('设置失败')
  }
}

// 判断是否为默认服务器
const isDefaultServer = (index) => {
  return index === defaultServerIndex.value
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
      ElMessage.error(`代理测试失败：${res.message}`)
    }
  } catch (error) {
    ElMessage.error('代理测试失败：' + (error.response?.data?.message || error.message))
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
      ElMessage.error(`代理 ${server.host}:${server.port} 测试失败：${res.message}`)
    }
  } catch (error) {
    ElMessage.error(`代理 ${server.host}:${server.port} 测试失败：` + (error.response?.data?.message || error.message))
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

// 计算属性：是否应该显示用户名字段
const shouldShowUsernameField = computed(() => {
  if (!form.value.authEnabled) return false
  // SOCKS4需要用户ID，其他协议需要用户名
  return true
})

// 计算属性：是否应该显示密码字段
const shouldShowPasswordField = computed(() => {
  if (!form.value.authEnabled) return false
  // 只有SOCKS5、HTTP、HTTPS需要密码
  return form.value.protocol !== 'SOCKS4'
})

// 计算属性：获取用户名占位符文本
const getUsernamePlaceholder = computed(() => {
  return form.value.protocol === 'SOCKS4' ? '请输入用户ID' : '请输入用户名'
})

onMounted(() => {
  loadServers()
})
</script>

<style scoped>
.proxy-servers {
  padding: 20px;
}
</style>
