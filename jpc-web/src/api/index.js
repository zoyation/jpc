import request from '@/utils/request'

// 获取配置
export function getConfig() {
  return request({
    url: '/config',
    method: 'get'
  })
}

// 获取所有代理服务器
export function getProxyServers() {
  return request({
    url: '/proxy-servers',
    method: 'get'
  })
}

// 添加代理服务器
export function addProxyServer(data) {
  return request({
    url: '/proxy-servers',
    method: 'post',
    data
  })
}

// 更新代理服务器
export function updateProxyServer(id, data) {
  return request({
    url: `/proxy-servers/${id}`,
    method: 'put',
    data
  })
}

// 删除代理服务器
export function deleteProxyServer(id) {
  return request({
    url: `/proxy-servers/${id}`,
    method: 'delete'
  })
}

// 设置默认代理服务器
export function setDefaultProxyServer(id) {
  return request({
    url: `/proxy-servers/${id}/default`,
    method: 'post'
  })
}

// 测试代理连接
export function testProxyConnection(data) {
  return request({
    url: '/proxy-servers/test',
    method: 'post',
    data
  })
}

// 获取所有规则
export function getRules() {
  return request({
    url: '/rules',
    method: 'get'
  })
}

// 添加规则
export function addRule(data) {
  return request({
    url: '/rules',
    method: 'post',
    data
  })
}

// 更新规则
export function updateRule(id, data) {
  return request({
    url: `/rules/${id}`,
    method: 'put',
    data
  })
}

// 删除规则
export function deleteRule(id) {
  return request({
    url: `/rules/${id}`,
    method: 'delete'
  })
}

// 获取流量统计
export function getTrafficStats() {
  return request({
    url: '/traffic/stats',
    method: 'get'
  })
}

// 清除流量统计
export function clearTrafficStats() {
  return request({
    url: '/traffic/clear',
    method: 'post'
  })
}
