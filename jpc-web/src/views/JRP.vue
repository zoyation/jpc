<template>
  <div class="jrp-intro">
    <!-- 工具简介 -->
    <el-card class="intro-card" shadow="hover">
      <template #header>
        <div class="card-header">
          <el-icon size="24" color="#667eea"><InfoFilled /></el-icon>
          <span>JRP 工具简介</span>
        </div>
      </template>
      <p class="intro-text">
        JRP (Java Reverse Proxy) 是一款基于 Java 开发的开源、免费、跨平台内网穿透工具。
        它采用服务中转方式实现，支持 HTTP/HTTPS（WebSocket、SSE）、TCP（SSH、数据库连接、Windows 远程桌面）、UDP 等多种协议的穿透。
        JRP 由服务端（jrp-server）和客户端（jrp-client）组成，通过 Web 界面或配置文件进行管理，配置修改后自动生效，无需重启客户端。
      </p>
    </el-card>

    <!-- 核心特色 -->
    <el-card class="features-card" shadow="hover">
      <template #header>
        <div class="card-header">
          <el-icon size="24" color="#667eea"><Star /></el-icon>
          <span>核心特色</span>
        </div>
      </template>
      
      <el-row :gutter="20">
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><Platform /></el-icon>
            </div>
            <h3>跨平台部署</h3>
            <p>基于 Java 开发，只需安装 JDK/JRE 1.8+ 即可运行，支持 Windows、Linux 等多平台</p>
          </div>
        </el-col>
        
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><Monitor /></el-icon>
            </div>
            <h3>Web 配置管理</h3>
            <p>提供友好的 Web 管理界面，可视化配置穿透规则，支持 JSON 文件和 Redis 存储配置</p>
          </div>
        </el-col>
        
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><Connection /></el-icon>
            </div>
            <h3>多协议支持</h3>
            <p>支持 HTTP、HTTPS、TCP、UDP 穿透，HTTP/HTTPS 可穿透为 HTTPS，满足多种场景需求</p>
          </div>
        </el-col>
      </el-row>
      
      <el-row :gutter="20" style="margin-top: 20px;">
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><Refresh /></el-icon>
            </div>
            <h3>热加载配置</h3>
            <p>配置修改后自动重新注册，无需重启客户端，支持断线重连，可配置重连次数</p>
          </div>
        </el-col>
        
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><Lock /></el-icon>
            </div>
            <h3>安全可靠</h3>
            <p>服务注册需要 Token 验证，外网访问需用户名密码认证，支持 SSL 加密传输</p>
          </div>
        </el-col>
        
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><Cpu /></el-icon>
            </div>
            <h3>轻量易维护</h3>
            <p>基于 Vert.x 开发，代码量少，易于维护和扩展，部署简单仅需三步</p>
          </div>
        </el-col>
      </el-row>
    </el-card>

    <!-- 技术架构 -->
    <el-card class="architecture-card" shadow="hover">
      <template #header>
        <div class="card-header">
          <el-icon size="24" color="#667eea"><Cpu /></el-icon>
          <span>技术架构</span>
        </div>
      </template>
      
      <div class="architecture-content">
        <div class="tech-stack">
          <h4>技术栈：</h4>
          <div class="tech-items">
            <el-tag size="large" type="primary">Spring Boot 2.7.14</el-tag>
            <el-tag size="large" type="success">Vert.x 4.5.3</el-tag>
            <el-tag size="large" type="warning">Vue 3 + Element Plus</el-tag>
            <el-tag size="large" type="info">WebSocket</el-tag>
          </div>
        </div>
        
        <div class="arch-diagram">
          <div class="arch-component server-component">
            <h4>JRP Server（服务端）</h4>
            <ul>
              <li>部署在具有公网 IP 的服务器</li>
              <li>提供注册端口（默认 2000）</li>
              <li>提供 Web 管理页面（默认 10086）</li>
              <li>持久化客户端注册信息</li>
              <li>流量中转服务</li>
            </ul>
          </div>
          
          <div class="arch-connection">
            <div class="connection-line">
              <el-icon size="30" color="#667eea"><Connection /></el-icon>
              <span>WebSocket 通信</span>
            </div>
          </div>
          
          <div class="arch-component client-component">
            <h4>JRP Client（客户端）</h4>
            <ul>
              <li>部署在内网环境</li>
              <li>自动注册到服务端</li>
              <li>支持 Web 界面或配置文件管理</li>
              <li>配置热加载，无需重启</li>
              <li>支持断线重连</li>
            </ul>
          </div>
        </div>
      </div>
    </el-card>

    <!-- 使用场景 -->
    <el-card class="scenarios-card" shadow="hover">
      <template #header>
        <div class="card-header">
          <el-icon size="24" color="#667eea"><Grid /></el-icon>
          <span>使用场景</span>
        </div>
      </template>
      
      <el-timeline>
        <el-timeline-item
          timestamp="场景一"
          placement="top"
          type="primary"
        >
          <el-card>
            <h4>远程访问内网服务</h4>
            <p>在外网访问内网的 Web 应用、API 服务等，通过 JRP 将内网服务暴露到公网，支持 HTTP/HTTPS 协议。</p>
          </el-card>
        </el-timeline-item>
        
        <el-timeline-item
          timestamp="场景二"
          placement="top"
          type="success"
        >
          <el-card>
            <h4>SSH 远程登录</h4>
            <p>通过 TCP 穿透功能，从外网 SSH 登录内网 Linux 服务器，进行远程管理和维护操作。</p>
          </el-card>
        </el-timeline-item>
        
        <el-timeline-item
          timestamp="场景三"
          placement="top"
          type="warning"
        >
          <el-card>
            <h4>数据库远程连接</h4>
            <p>开发人员可以从外网连接内网的数据库（MySQL、PostgreSQL 等），方便进行数据查询和调试。</p>
          </el-card>
        </el-timeline-item>
        
        <el-timeline-item
          timestamp="场景四"
          placement="top"
          type="danger"
        >
          <el-card>
            <h4>Windows 远程桌面</h4>
            <p>通过 TCP 穿透实现外网访问内网 Windows 电脑的远程桌面（RDP），方便远程办公。</p>
          </el-card>
        </el-timeline-item>
        
        <el-timeline-item
          timestamp="场景五"
          placement="top"
          type="info"
        >
          <el-card>
            <h4>WebSocket/SSE 服务穿透</h4>
            <p>支持 WebSocket 和 SSE（Server-Sent Events）实时通信服务的穿透，适用于聊天应用、实时通知等场景。</p>
          </el-card>
        </el-timeline-item>
      </el-timeline>
    </el-card>

    <!-- 工作流程图 -->
    <el-card class="workflow-card" shadow="hover">
      <template #header>
        <div class="card-header">
          <el-icon size="24" color="#667eea"><Share /></el-icon>
          <span>工作流程</span>
        </div>
      </template>
      
      <div class="workflow-description">
        <h4>JRP 工作原理：</h4>
        <ol>
          <li><strong>服务端部署：</strong>在具有固定公网 IP 和开放端口的服务器上部署 jrp-server</li>
          <li><strong>客户端注册：</strong>在内网部署 jrp-client，配置服务端地址和 Token，客户端通过 WebSocket 连接到服务端并注册</li>
          <li><strong>配置穿透规则：</strong>通过 Web 界面或配置文件设置需要穿透的内网服务（如本地 8080 端口的 Web 应用）</li>
          <li><strong>外网访问：</strong>外网用户访问服务端提供的公网地址和端口，请求通过服务端中转到客户端，再转发到内网服务</li>
          <li><strong>响应返回：</strong>内网服务的响应沿相反路径返回给外网用户，完成一次完整的穿透访问</li>
        </ol>
      </div>
      
      <div class="workflow-diagram">
        <div class="workflow-step external-step">
          <div class="step-icon">
            <el-icon size="40" color="#fff"><Monitor /></el-icon>
          </div>
          <div class="step-content">
            <h4>外网用户</h4>
            <p>访问公网地址</p>
          </div>
        </div>
        
        <div class="workflow-arrow">→</div>
        
        <div class="workflow-step server-step">
          <div class="step-icon">
            <el-icon size="40" color="#fff"><Cloudy /></el-icon>
          </div>
          <div class="step-content">
            <h4>JRP Server</h4>
            <p>公网服务器中转</p>
          </div>
        </div>
        
        <div class="workflow-arrow">→</div>
        
        <div class="workflow-step websocket-step">
          <div class="step-icon">
            <el-icon size="40" color="#fff"><Connection /></el-icon>
          </div>
          <div class="step-content">
            <h4>WebSocket</h4>
            <p>安全隧道传输</p>
          </div>
        </div>
        
        <div class="workflow-arrow">→</div>
        
        <div class="workflow-step client-step">
          <div class="step-icon">
            <el-icon size="40" color="#fff"><House /></el-icon>
          </div>
          <div class="step-content">
            <h4>JRP Client</h4>
            <p>内网客户端接收</p>
          </div>
        </div>
        
        <div class="workflow-arrow">→</div>
        
        <div class="workflow-step internal-step">
          <div class="step-icon">
            <el-icon size="40" color="#fff"><Service /></el-icon>
          </div>
          <div class="step-content">
            <h4>内网服务</h4>
            <p>实际业务服务</p>
          </div>
        </div>
      </div>
    </el-card>

    <!-- 与 JPC 结合使用 -->
    <el-card class="integration-card" shadow="hover">
      <template #header>
        <div class="card-header">
          <el-icon size="24" color="#667eea"><Link /></el-icon>
          <span>JPC + JRP 协同工作</span>
        </div>
      </template>
      
      <div class="integration-content">
        <el-alert
          title="JPC 与 JRP 完美结合"
          type="success"
          :closable="false"
          show-icon
        >
          <p>JPC（Java Proxy Client）可以与 JRP（Java Reverse Proxy）结合使用，实现更强大的网络功能：</p>
          <ul>
            <li><strong>结合 JRP 实现内网访问：</strong>JPC 利用 JRP 的服务端中转穿透能力访问内网资源，无需复杂 VPN 配置，部署简单、访问稳定</li>
            <li><strong>内网服务代理：</strong>通过 JRP 将内网服务进行 SOCKS/HTTP/HTTPS 正向代理穿透后，JPC 可以配置代理服务信息、代理规则实现通过内网地址访问这些服务</li>
            <li><strong>灵活的网络方案：</strong>JPC 负责应用级代理和流量控制，JRP 负责内网穿透，两者配合提供完整的网络解决方案</li>
          </ul>
        </el-alert>
        
        <div class="integration-benefits">
          <h4>协同优势：</h4>
          <el-row :gutter="20">
            <el-col :span="12">
              <div class="benefit-item">
                <el-icon size="24" color="#67c23a"><CircleCheck /></el-icon>
                <span>便捷的内网访问</span>
              </div>
            </el-col>
            <el-col :span="12">
              <div class="benefit-item">
                <el-icon size="24" color="#67c23a"><CircleCheck /></el-icon>
                <span>精细的流量控制</span>
              </div>
            </el-col>
            <el-col :span="12">
              <div class="benefit-item">
                <el-icon size="24" color="#67c23a"><CircleCheck /></el-icon>
                <span>可视化的配置管理</span>
              </div>
            </el-col>
            <el-col :span="12">
              <div class="benefit-item">
                <el-icon size="24" color="#67c23a"><CircleCheck /></el-icon>
                <span>跨平台统一部署</span>
              </div>
            </el-col>
          </el-row>
        </div>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { InfoFilled, Star, Platform, Monitor, Connection, Refresh, Lock, Cpu, Grid, Share, Cloudy, House, Service, Link, CircleCheck } from '@element-plus/icons-vue'
</script>

<style scoped>
.jrp-intro {
  padding: 0;
  max-width: 100%;
  height: 100%;
  overflow-y: auto;
  overflow-x: hidden;
}

.card-header {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 20px;
  font-weight: 600;
}

.intro-card {
  margin-bottom: 30px;
}

.intro-card :deep(.el-card__body) {
  overflow: visible;
}

.intro-text {
  font-size: 18px;
  line-height: 2;
  color: #606266;
  margin: 0;
  text-align: justify;
}

.features-card {
  margin-bottom: 30px;
}

.features-card :deep(.el-card__body) {
  overflow: visible;
}

.feature-box {
  text-align: center;
  padding: 20px 15px;
  border-radius: 12px;
  background: linear-gradient(135deg, #f5f7fa 0%, #ffffff 100%);
  transition: all 0.3s ease;
  height: 100%;
  border: 1px solid #e4e7ed;
}

.feature-box:hover {
  transform: translateY(-8px);
  box-shadow: 0 8px 24px rgba(102, 126, 234, 0.2);
  border-color: #667eea;
}

.feature-icon {
  margin-bottom: 12px;
}

.feature-box h3 {
  margin: 10px 0;
  font-size: 20px;
  color: #303133;
  font-weight: 600;
}

.feature-box p {
  margin: 0;
  font-size: 15px;
  color: #909399;
  line-height: 1.6;
}

.architecture-card {
  margin-bottom: 30px;
}

.architecture-card :deep(.el-card__body) {
  overflow: visible;
}

.architecture-content {
  padding: 20px 0;
}

.tech-stack {
  margin-bottom: 30px;
  padding: 20px;
  background-color: #f5f7fa;
  border-radius: 12px;
}

.tech-stack h4 {
  margin: 0 0 15px 0;
  font-size: 18px;
  color: #303133;
  font-weight: 600;
}

.tech-items {
  display: flex;
  gap: 15px;
  flex-wrap: wrap;
}

.arch-diagram {
  display: flex;
  align-items: center;
  justify-content: space-around;
  gap: 20px;
  padding: 20px 0;
}

.arch-component {
  flex: 1;
  padding: 25px;
  border-radius: 12px;
  min-width: 280px;
}

.server-component {
  background: linear-gradient(135deg, #667eea20 0%, #764ba220 100%);
  border: 2px solid #667eea;
}

.client-component {
  background: linear-gradient(135deg, #52c41a20 0%, #73d13d20 100%);
  border: 2px solid #52c41a;
}

.arch-component h4 {
  margin: 0 0 15px 0;
  font-size: 20px;
  color: #303133;
  font-weight: 600;
  text-align: center;
}

.arch-component ul {
  margin: 0;
  padding-left: 20px;
}

.arch-component li {
  margin: 10px 0;
  line-height: 1.8;
  color: #606266;
  font-size: 15px;
}

.arch-connection {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}

.connection-line {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  color: #667eea;
  font-weight: 600;
}

.scenarios-card {
  margin-bottom: 30px;
}

.scenarios-card :deep(.el-card__body) {
  overflow: visible;
}

.workflow-card {
  margin-bottom: 30px;
}

.workflow-card :deep(.el-card__body) {
  overflow: visible;
}

.workflow-description {
  padding: 20px;
  background-color: #f5f7fa;
  border-radius: 12px;
  margin-bottom: 30px;
  border-left: 4px solid #667eea;
}

.workflow-description h4 {
  margin: 0 0 15px 0;
  font-size: 18px;
  color: #303133;
  font-weight: 600;
}

.workflow-description ol {
  margin: 0;
  padding-left: 20px;
}

.workflow-description li {
  margin: 10px 0;
  line-height: 1.8;
  color: #606266;
  font-size: 15px;
}

.workflow-diagram {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 30px 20px;
  overflow-x: auto;
  gap: 15px;
}

.workflow-step {
  display: flex;
  flex-direction: column;
  align-items: center;
  min-width: 140px;
  flex: 1;
  transition: all 0.3s ease;
}

.workflow-step:hover {
  transform: translateY(-5px);
}

.step-icon {
  width: 70px;
  height: 70px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 15px;
  box-shadow: 0 6px 16px rgba(0, 0, 0, 0.15);
}

.external-step .step-icon {
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
}

.server-step .step-icon {
  background: linear-gradient(135deg, #409eff 0%, #66b1ff 100%);
}

.websocket-step .step-icon {
  background: linear-gradient(135deg, #67c23a 0%, #85ce61 100%);
}

.client-step .step-icon {
  background: linear-gradient(135deg, #e6a23c 0%, #ebb563 100%);
}

.internal-step .step-icon {
  background: linear-gradient(135deg, #f56c6c 0%, #f78989 100%);
}

.step-content {
  text-align: center;
}

.step-content h4 {
  margin: 0 0 8px 0;
  font-size: 16px;
  color: #303133;
  font-weight: 600;
}

.step-content p {
  margin: 0;
  font-size: 13px;
  color: #909399;
  line-height: 1.5;
}

.workflow-arrow {
  font-size: 32px;
  color: #667eea;
  font-weight: bold;
  flex-shrink: 0;
}

.integration-card {
  margin-bottom: 30px;
}

.integration-card :deep(.el-card__body) {
  overflow: visible;
}

.integration-content {
  padding: 10px 0;
}

.integration-content :deep(.el-alert) {
  margin-bottom: 25px;
}

.integration-content :deep(.el-alert__content) {
  font-size: 15px;
}

.integration-content p {
  margin: 10px 0;
  line-height: 1.8;
}

.integration-content ul {
  margin: 10px 0;
  padding-left: 20px;
}

.integration-content li {
  margin: 8px 0;
  line-height: 1.8;
  color: #606266;
}

.integration-benefits {
  padding: 20px;
  background-color: #f5f7fa;
  border-radius: 12px;
}

.integration-benefits h4 {
  margin: 0 0 20px 0;
  font-size: 18px;
  color: #303133;
  font-weight: 600;
}

.benefit-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  margin-bottom: 10px;
  background-color: #fff;
  border-radius: 8px;
  font-size: 16px;
  color: #606266;
  transition: all 0.3s ease;
}

.benefit-item:hover {
  background-color: #e8f5e9;
  transform: translateX(5px);
}

@media (max-width: 1200px) {
  .arch-diagram {
    flex-direction: column;
  }
  
  .arch-connection {
    transform: rotate(90deg);
  }
  
  .workflow-diagram {
    flex-direction: column;
  }
  
  .workflow-arrow {
    transform: rotate(90deg);
  }
  
  .workflow-step {
    margin: 15px 0;
    width: 100%;
  }
}

@media (max-width: 768px) {
  .feature-box {
    margin-bottom: 15px;
  }
  
  .tech-items {
    justify-content: center;
  }
}
</style>
