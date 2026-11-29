<template>
  <div class="about">

    
    <!-- 工具简介 -->
    <el-card class="intro-card" shadow="hover">
      <template #header>
        <div class="card-header">
          <el-icon size="24" color="#667eea"><InfoFilled /></el-icon>
          <span>JPC 工具简介</span>
        </div>
      </template>
      <p class="intro-text">
        JPC (Java Proxy Client) 是一款基于 Java 开发的智能代理客户端，提供强大的网络代理、流量监控和应用级网络拦截功能。
        它支持跨平台部署，提供 Web 配置界面，能与 JRP (Java Reverse Proxy) 结合实现内网访问，为用户提供灵活、高效的网络代理解决方案。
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
            <p>支持 Windows、Linux、macOS 等多平台运行，一次开发，处处部署</p>
          </div>
        </el-col>
        
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><Monitor /></el-icon>
            </div>
            <h3>Web 配置管理</h3>
            <p>提供友好的 Web 界面，可视化配置代理规则、监控流量统计，操作简单直观</p>
          </div>
        </el-col>
        
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><Connection /></el-icon>
            </div>
            <h3>JRP 内网访问</h3>
            <p>与 JRP 结合使用，通过 JRP 内网穿透将内网服务暴露到公网，JPC 按代理规则安全访问内网资源</p>
          </div>
        </el-col>
      </el-row>
      
      <el-row :gutter="20" style="margin-top: 20px;">
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><DataAnalysis /></el-icon>
            </div>
            <h3>实时流量监控</h3>
            <p>按应用维度统计流量使用情况，实时监控上传下载数据，清晰掌握网络状况</p>
          </div>
        </el-col>
        
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><Setting /></el-icon>
            </div>
            <h3>灵活代理规则</h3>
            <p>支持 SOCKS4/SOCKS5/HTTP 等多种代理协议，可按应用、域名等维度配置代理规则</p>
          </div>
        </el-col>
        
        <el-col :span="8">
          <div class="feature-box">
            <div class="feature-icon">
              <el-icon size="40" color="#667eea"><Lock /></el-icon>
            </div>
            <h3>应用级拦截</h3>
            <p>基于 WinDivert/Netfilter/PF 等技术，实现应用级别的网络流量拦截和转发</p>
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
        <!-- 技术栈说明 -->
        <div class="tech-stack-section">
          <h4>技术栈：</h4>
          <div class="tech-items">
            <el-tag size="large" type="primary">Java 17</el-tag>
            <el-tag size="large" type="success">Maven</el-tag>
            <el-tag size="large" type="warning">Vert.x</el-tag>
            <el-tag size="large" type="danger">Netty</el-tag>
            <el-tag size="large" type="info">JNA</el-tag>
            <el-tag size="large">Vue 3</el-tag>
            <el-tag size="large" type="success">Vite</el-tag>
            <el-tag size="large" type="warning">Element Plus</el-tag>
            <el-tag size="large" type="info">Logback</el-tag>
            <el-tag size="large">WinDivert</el-tag>
          </div>
        </div>
        
        <div class="arch-diagram">
          <div class="arch-layer app-layer">
            <h4>应用层</h4>
            <div class="layer-tech">基于 Vue 3 + Element Plus</div>
            <div class="arch-items">
              <el-tag size="large">Web 管理界面</el-tag>
              <el-tag size="large">配置管理</el-tag>
              <el-tag size="large">流量监控</el-tag>
            </div>
          </div>
          
          <div class="arch-arrow">↓</div>
          
          <div class="arch-layer core-layer">
            <h4>核心层</h4>
            <div class="layer-tech">基于 Vert.x + Netty</div>
            <div class="arch-items">
              <el-tag size="large" type="success">代理客户端</el-tag>
              <el-tag size="large" type="success">规则匹配引擎</el-tag>
              <el-tag size="large" type="success">流量记录器</el-tag>
            </div>
          </div>
          
          <div class="arch-arrow">↓</div>
          
          <div class="arch-layer network-layer">
            <h4>网络拦截层</h4>
            <div class="arch-items">
              <el-tag size="large" type="warning">WinDivert (Windows)</el-tag>
              <el-tag size="large" type="warning">Netfilter (Linux)</el-tag>
              <el-tag size="large" type="warning">PF (macOS)</el-tag>
            </div>
          </div>
          
          <div class="arch-arrow">↓</div>
          
          <div class="arch-layer proxy-layer">
            <h4>代理服务器层</h4>
            <div class="arch-items">
              <el-tag size="large" type="danger">SOCKS5</el-tag>
              <el-tag size="large" type="danger">SOCKS4</el-tag>
              <el-tag size="large" type="danger">HTTP Connect</el-tag>
              <el-tag size="large" type="danger">JRP 内网穿透</el-tag>
            </div>
          </div>
        </div>
        
        <div class="arch-description">
          <h4>架构说明：</h4>
          <ul>
            <li><strong>应用层（Vue 3 + Element Plus）：</strong>提供 Web 管理界面，用户可通过浏览器配置代理规则、查看流量统计，采用现代化的前端技术栈实现响应式交互</li>
            <li><strong>核心层（Vert.x + Netty）：</strong>处理代理连接、规则匹配、流量记录等核心业务逻辑，基于高性能异步框架实现高并发处理能力</li>
            <li><strong>网络拦截层：</strong>根据不同操作系统使用相应的网络拦截技术（WinDivert/Netfilter/PF），通过 JNA 调用底层库捕获应用网络流量</li>
            <li><strong>代理服务器层：</strong>支持多种代理协议（SOCKS5/SOCKS4/HTTP Connect），可连接远程代理服务器，或结合 JRP 内网穿透访问内网服务</li>
          </ul>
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
            <h4>企业内网访问控制</h4>
            <p>在企业环境中，可以为不同应用配置不同的代理策略，实现精细化的网络访问控制。例如：开发工具走代理加速，内部系统直连。</p>
          </el-card>
        </el-timeline-item>
        
        <el-timeline-item
          timestamp="场景二"
          placement="top"
          type="success"
        >
          <el-card>
            <h4>远程办公内网访问</h4>
            <p>远程办公时，通过 JPC + JRP 结合实现内网访问，按代理规则安全连接公司内网资源，无需复杂的 VPN 配置，部署简单、访问稳定。</p>
          </el-card>
        </el-timeline-item>
        
        <el-timeline-item
          timestamp="场景三"
          placement="top"
          type="warning"
        >
          <el-card>
            <h4>开发者网络调试</h4>
            <p>开发人员可以使用 JPC 监控各个应用的流量情况，分析网络请求，调试代理配置，快速定位网络问题。</p>
          </el-card>
        </el-timeline-item>
        
        <el-timeline-item
          timestamp="场景四"
          placement="top"
          type="danger"
        >
          <el-card>
            <h4>多代理服务器负载均衡</h4>
            <p>配置多个代理服务器，根据不同规则将流量分发到不同的代理节点，实现负载均衡和故障转移，提高网络稳定性。</p>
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
      
      <div class="workflow-diagram">
        <div class="workflow-step">
          <div class="step-number">1</div>
          <div class="step-content">
            <h4>应用发起网络请求</h4>
            <p>用户应用程序尝试访问网络资源</p>
          </div>
        </div>
        
        <div class="workflow-arrow">→</div>
        
        <div class="workflow-step">
          <div class="step-number">2</div>
          <div class="step-content">
            <h4>网络拦截层捕获</h4>
            <p>WinDivert/Netfilter/PF 拦截网络数据包</p>
          </div>
        </div>
        
        <div class="workflow-arrow">→</div>
        
        <div class="workflow-step">
          <div class="step-number">3</div>
          <div class="step-content">
            <h4>规则匹配</h4>
            <p>根据配置的代理规则判断是否需要代理</p>
          </div>
        </div>
        
        <div class="workflow-arrow">→</div>
        
        <div class="workflow-step">
          <div class="step-number">4</div>
          <div class="step-content">
            <h4>代理转发</h4>
            <p>通过选定的代理协议转发请求到目标服务器</p>
          </div>
        </div>
        
        <div class="workflow-arrow">→</div>
        
        <div class="workflow-step">
          <div class="step-number">5</div>
          <div class="step-content">
            <h4>流量记录</h4>
            <p>记录流量统计数据，实时更新监控面板</p>
          </div>
        </div>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { InfoFilled, Star, Platform, Monitor, Connection, DataAnalysis, Setting, Lock, Cpu, Grid, Share } from '@element-plus/icons-vue'
</script>

<style scoped>
.about {
  padding: 0;
  max-width: 100%;
  height: 100%;
  overflow-y: auto;
  overflow-x: hidden;
}

.page-title {
  margin: 0 0 30px 0;
  font-size: 32px;
  font-weight: bold;
  color: #303133;
  text-align: center;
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
  padding: 30px 0;
}

.tech-stack-section {
  margin-bottom: 30px;
  padding: 20px;
  background-color: #f5f7fa;
  border-radius: 12px;
}

.tech-stack-section h4 {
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

.layer-tech {
  font-size: 14px;
  color: #606266;
  margin-bottom: 15px;
  font-weight: 500;
  padding: 5px 10px;
  background-color: rgba(255, 255, 255, 0.7);
  border-radius: 6px;
  display: inline-block;
}

.arch-diagram {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 20px;
  margin-bottom: 40px;
}

.arch-layer {
  width: 100%;
  padding: 25px;
  border-radius: 12px;
  text-align: center;
  transition: all 0.3s ease;
}

.arch-layer:hover {
  transform: scale(1.02);
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.1);
}

.app-layer {
  background: linear-gradient(135deg, #667eea20 0%, #764ba220 100%);
  border: 2px solid #667eea;
}

.core-layer {
  background: linear-gradient(135deg, #52c41a20 0%, #73d13d20 100%);
  border: 2px solid #52c41a;
}

.network-layer {
  background: linear-gradient(135deg, #faad1420 0%, #ffc53d20 100%);
  border: 2px solid #faad14;
}

.proxy-layer {
  background: linear-gradient(135deg, #ff4d4f20 0%, #ff787520 100%);
  border: 2px solid #ff4d4f;
}

.arch-layer h4 {
  margin: 0 0 20px 0;
  font-size: 20px;
  color: #303133;
  font-weight: 600;
}

.arch-items {
  display: flex;
  justify-content: center;
  gap: 15px;
  flex-wrap: wrap;
}

.arch-arrow {
  font-size: 36px;
  color: #667eea;
  font-weight: bold;
}

.arch-description {
  padding: 25px;
  background-color: #f5f7fa;
  border-radius: 12px;
  border-left: 4px solid #667eea;
}

.arch-description h4 {
  margin: 0 0 15px 0;
  font-size: 18px;
  color: #303133;
  font-weight: 600;
}

.arch-description ul {
  margin: 0;
  padding-left: 20px;
}

.arch-description li {
  margin: 10px 0;
  line-height: 1.8;
  color: #606266;
  font-size: 15px;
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

.workflow-diagram {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 40px 20px;
  overflow-x: auto;
  gap: 15px;
}

.workflow-step {
  display: flex;
  flex-direction: column;
  align-items: center;
  min-width: 160px;
  flex: 1;
  transition: all 0.3s ease;
}

.workflow-step:hover {
  transform: translateY(-5px);
}

.step-number {
  width: 60px;
  height: 60px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  color: white;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 28px;
  font-weight: bold;
  margin-bottom: 20px;
  box-shadow: 0 6px 16px rgba(102, 126, 234, 0.3);
}

.step-content {
  text-align: center;
}

.step-content h4 {
  margin: 0 0 10px 0;
  font-size: 17px;
  color: #303133;
  font-weight: 600;
}

.step-content p {
  margin: 0;
  font-size: 14px;
  color: #909399;
  line-height: 1.6;
}

.workflow-arrow {
  font-size: 32px;
  color: #667eea;
  font-weight: bold;
  flex-shrink: 0;
}

@media (max-width: 1200px) {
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
  .page-title {
    font-size: 24px;
  }
  
  .feature-box {
    margin-bottom: 15px;
  }
}
</style>
