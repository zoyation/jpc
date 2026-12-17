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

// 按进程名查找运行中进程的完整路径
export function getProcessPathsByName(name) {
  return request({
    url: '/processes/path',
    method: 'get',
    params: { name }
  })
}

// 获取流量统计
export function getTrafficStats() {
  return request({
    url: '/traffic/stats',
    method: 'get'
  })
}

// 清除指定应用的流量统计；不传 appName 时清除全部
export function clearTrafficStats(appName) {
  return request({
    url: appName ? `/traffic/clear/${encodeURIComponent(appName)}` : '/traffic/clear',
    method: 'post'
  })
}

// 实时监控聚合数据：统计、应用流量、活跃/历史连接、连接日志
export function getRealtimeTraffic() {
  return request({
    url: '/traffic/realtime',
    method: 'get'
  })
}
