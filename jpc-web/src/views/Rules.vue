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
        <el-table-column prop="appName" label="应用名称" width="180" />
        <el-table-column prop="appPath" label="应用路径" width="250" />
        <el-table-column prop="protocol" label="代理协议" width="100">
          <template #default="{ row }">
            <el-tag :type="getProtocolType(row.protocol)">{{ row.protocol }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="domainPattern" label="域名模式" width="180" />
        <el-table-column prop="enabled" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'danger'">
              {{ row.enabled ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="priority" label="优先级" width="80" />
        <el-table-column prop="description" label="描述" />
        <el-table-column label="操作" width="200">
          <template #default="{ row, $index }">
            <el-button 
              type="primary" 
              size="small" 
              @click="editRule($index)"
            >
              编辑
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
        <el-form-item label="代理协议" required>
          <el-select v-model="form.protocol" style="width: 100%;">
            <el-option label="SOCKS5" value="SOCKS5" />
            <el-option label="SOCKS4" value="SOCKS4" />
            <el-option label="HTTP" value="HTTP" />
            <el-option label="HTTPS" value="HTTPS" />
            <el-option label="直连" value="DIRECT" />
          </el-select>
        </el-form-item>
        <el-form-item label="域名模式">
          <el-input v-model="form.domainPattern" placeholder="支持通配符，如：*.google.com" />
        </el-form-item>
        <el-form-item label="URL 模式">
          <el-input v-model="form.urlPattern" placeholder="可选" />
        </el-form-item>
        <el-form-item label="优先级">
          <el-input-number v-model="form.priority" :min="1" :max="999" style="width: 100%;" />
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
import { ElMessage, ElMessageBox } from 'element-plus'
import { getRules, addRule, updateRule, deleteRule } from '@/api'

const rules = ref([])
const dialogVisible = ref(false)
const isEdit = ref(false)
const editingIndex = ref(-1)
const form = ref({
  appName: '',
  appPath: '',
  protocol: 'SOCKS5',
  domainPattern: '',
  urlPattern: '',
  priority: 100,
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

// 显示添加对话框
const showAddDialog = () => {
  isEdit.value = false
  editingIndex.value = -1
  form.value = {
    appName: '',
    appPath: '',
    protocol: 'SOCKS5',
    domainPattern: '',
    urlPattern: '',
    priority: 100,
    description: '',
    enabled: true
  }
  dialogVisible.value = true
}

// 编辑规则
const editRule = (index) => {
  isEdit.value = true
  editingIndex.value = index
  form.value = { ...rules.value[index] }
  dialogVisible.value = true
}

// 提交表单
const submitForm = async () => {
  if (!form.value.appName) {
    ElMessage.warning('请输入应用名称')
    return
  }
  
  try {
    if (isEdit.value) {
      await updateRule(form.value.id, form.value)
      rules.value[editingIndex.value] = { ...form.value }
      ElMessage.success('更新成功')
    } else {
      await addRule(form.value)
      rules.value.push({ ...form.value })
      ElMessage.success('添加成功')
    }
    dialogVisible.value = false
  } catch (error) {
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
    
    // TODO: 需要后端支持 ID
    rules.value.splice(index, 1)
    ElMessage.success('删除成功')
  } catch (error) {
    if (error !== 'cancel') {
      console.error('删除失败:', error)
    }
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

onMounted(() => {
  loadRules()
})
</script>

<style scoped>
.rules {
  padding: 20px;
}
</style>
