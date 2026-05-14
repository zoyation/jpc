<template>
  <div id="app">
    <el-container class="layout-container">
      <!-- 顶部系统名称和介绍 -->
      <el-header class="app-header">
        <div class="header-content">
          <div class="header-left">
            <div class="title-wrapper">
              <h1 class="system-title">JPC - Java Proxy Client</h1>
              <el-tag type="success" size="large" class="version-tag">v1.0.0</el-tag>
            </div>
            <p class="system-description">一款基于 Java 开发的智能代理客户端，支持多协议代理、P2P穿透、流量监控和应用级网络拦截</p>
          </div>
        </div>
      </el-header>
      
      <el-container class="main-container">
        <!-- 左侧菜单 -->
        <el-aside width="200px" class="app-aside">
          <el-menu
            :default-active="$route.path"
            router
            background-color="#304156"
            text-color="#bfcbd9"
            active-text-color="#409EFF"
          >
            <el-menu-item index="/dashboard">
              <el-icon><DataAnalysis /></el-icon>
              <span>流量监控</span>
            </el-menu-item>
            <el-menu-item index="/proxy-config">
              <el-icon><Setting /></el-icon>
              <span>代理配置管理</span>
            </el-menu-item>
            <el-menu-item index="/about">
              <el-icon><InfoFilled /></el-icon>
              <span>JPC 介绍</span>
            </el-menu-item>
            <el-menu-item index="/jrp">
              <el-icon><Connection /></el-icon>
              <span>JRP 介绍</span>
            </el-menu-item>
          </el-menu>
        </el-aside>
        
        <!-- 右侧内容区域 -->
        <el-main class="app-main">
          <router-view />
        </el-main>
      </el-container>
      
      <!-- 底部作者信息 -->
      <el-footer class="app-footer">
        <div class="footer-content">
          <span class="author-name">作者：zoyation</span>
          <span class="divider">|</span>
          <span class="author-wechat">
            <el-icon size="14"><ChatDotRound /></el-icon>
            微信公众号：java-tony
          </span>
        </div>
      </el-footer>
    </el-container>
  </div>
</template>

<script setup>
import { RouterView } from 'vue-router'
import { DataAnalysis, Connection, InfoFilled, Setting, ChatDotRound } from '@element-plus/icons-vue'
</script>

<style scoped>
* {
  margin: 0;
  padding: 0;
  box-sizing: border-box;
}

html, body {
  height: 100%;
  margin: 0;
  padding: 0;
  overflow: hidden;
}

#app {
  font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Oxygen, Ubuntu, Cantarell, 'Helvetica Neue', sans-serif;
  height: 100vh;
  width: 100vw;
  font-size: 32px;
  background-color: #f5f7fa;
  overflow: hidden;
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
}

.layout-container {
  height: 100%;
  flex-direction: column;
  overflow: hidden;
}

.app-footer {
  background-color: #2c3e50;
  color: #bdc3c7;
  padding: 12px 0;
  text-align: center;
  flex-shrink: 0;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
}

.footer-content {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 15px;
  font-size: 14px;
}

.author-name {
  color: #bdc3c7;
}

.divider {
  color: #7f8c8d;
}

.author-wechat {
  color: #95a5a6;
  display: flex;
  align-items: center;
  gap: 5px;
}

.app-header {
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  padding: 10px 0px;
  min-height: 180px;
  color: white;
  box-shadow: 0 2px 12px rgba(102, 126, 234, 0.15);
  flex-shrink: 0;
}

.header-content {
  display: flex;
  justify-content: center;
  align-items: center;
  margin-bottom: 15px;
  text-align: center;
}

.header-left {
  width: 100%;
}

.title-wrapper {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 12px;
  margin-bottom: 8px;
}

.system-title {
  margin: 0;
  font-size: 64px;
  font-weight: bold;
  letter-spacing: 0.5px;
}

.system-description {
  margin: 0;
  font-size: 34px;
  opacity: 0.95;
  line-height: 1.6;
}

.header-features {
  padding: 15px 0 0 0;
  border-top: 1px solid rgba(255, 255, 255, 0.2);
}

.feature-item {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 32px;
  opacity: 0.95;
}

.main-container {
  flex: 1;
  overflow: hidden;
  display: flex;
}

.app-aside {
  background: linear-gradient(180deg, #2c3e50 0%, #34495e 100%);
  overflow-y: auto;
  box-shadow: 2px 0 8px rgba(0, 0, 0, 0.08);
}

.el-menu {
  border-right: none;
  background: transparent;
}

:deep(.el-menu-item) {
  color: #bdc3c7;
  transition: all 0.3s ease;
  margin: 4px 8px;
  border-radius: 6px;
  font-size: 18px;
}

:deep(.el-menu-item:hover) {
  background-color: rgba(102, 126, 234, 0.15) !important;
  color: #fff;
}

:deep(.el-menu-item.is-active) {
  background: linear-gradient(135deg, rgba(102, 126, 234, 0.2) 0%, rgba(118, 75, 162, 0.2) 100%) !important;
  color: #fff;
  font-weight: 500;
}

.app-main {
  padding: 24px;
  background-color: #f5f7fa;
  overflow-y: auto;
  overflow-x: hidden;
  height: 100%;
}

/* 确保 Element Plus 组件不产生额外滚动条 */
:deep(.el-container) {
  height: 100%;
  overflow: hidden;
}

:deep(.el-main) {
  padding: 0;
  overflow: hidden;
}

:deep(.el-aside) {
  overflow-y: auto;
  overflow-x: hidden;
}
</style>
