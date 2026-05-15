package com.tony.jpc.server.service;

import com.tony.jpc.common.model.JpcConfig;
import com.tony.jpc.common.model.ProxyRule;
import com.tony.jpc.common.model.ProxyServerConfig;
import com.tony.jpc.common.util.JsonUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;

/**
 * 配置管理服务
 */
public class ConfigService {

    private static final Logger logger = LoggerFactory.getLogger(ConfigService.class);
    
    /** 配置目录 */
    private final String configDir;
    
    /** 当前配置 */
    private JpcConfig config;
    
    public ConfigService(String configDir, JpcConfig config) {
        this.configDir = configDir;
        this.config = config;
    }
    
    /**
     * 获取当前配置
     */
    public JpcConfig getConfig() {
        return config;
    }
    
    /**
     * 保存配置
     */
    public void saveConfig() throws IOException {
        JsonUtil.saveConfig(config, configDir);
    }
    
    // ==================== 代理服务器管理 ====================
    
    /**
     * 获取所有代理服务器
     */
    public List<ProxyServerConfig> getAllProxyServers() {
        return config.getProxyServers();
    }
    
    /**
     * 添加代理服务器
     */
    public ProxyServerConfig addProxyServer(ProxyServerConfig server) {
        // 生成 ID（使用时间戳）
        String id = "server_" + System.currentTimeMillis();
        
        if (config.getProxyServers() == null) {
            config.setProxyServers(new java.util.ArrayList<>());
        }
        
        // TODO: 需要通过反射或其他方式设置 ID，或者修改 ProxyServerConfig 添加 id 字段
        config.addProxyServer(server);
        
        try {
            saveConfig();
            logger.info("添加代理服务器：{}", server.getProxyAddress());
        } catch (IOException e) {
            logger.error("保存配置失败", e);
        }
        
        return server;
    }
    
    /**
     * 更新代理服务器
     * @param id 代理服务器索引（字符串格式）
     * @param server 新的代理服务器配置
     */
    public boolean updateProxyServer(String id, ProxyServerConfig server) {
        if (config.getProxyServers() == null || config.getProxyServers().isEmpty()) {
            return false;
        }
        
        try {
            // 将字符串 ID 转换为整数索引
            int index = Integer.parseInt(id);
            
            // 检查索引是否有效
            if (index < 0 || index >= config.getProxyServers().size()) {
                logger.warn("无效的代理服务器索引：{}", index);
                return false;
            }
            
            // 获取现有的代理服务器对象
            ProxyServerConfig existingServer = config.getProxyServers().get(index);
            
            // 更新现有对象的属性值，而不是替换对象引用
            existingServer.setHost(server.getHost());
            existingServer.setPort(server.getPort());
            existingServer.setProtocol(server.getProtocol());
            existingServer.setUsername(server.getUsername());
            existingServer.setPassword(server.getPassword());
            existingServer.setAuthEnabled(server.getAuthEnabled());
            existingServer.setUserId(server.getUserId());
            existingServer.setSocks4a(server.getSocks4a());
            existingServer.setEnabled(server.getEnabled());
            existingServer.setConnectTimeout(server.getConnectTimeout());
            existingServer.setReadTimeout(server.getReadTimeout());
            existingServer.setRemark(server.getRemark());
            existingServer.setTestAddress(server.getTestAddress());
            
            saveConfig();
            logger.info("更新代理服务器 [{}]：{}:{}", index, server.getHost(), server.getPort());
            return true;
            
        } catch (NumberFormatException e) {
            logger.error("无效的 ID 格式：{}", id, e);
            return false;
        } catch (IOException e) {
            logger.error("保存配置失败", e);
            return false;
        }
    }
    
    /**
     * 删除代理服务器
     * @param id 代理服务器索引（字符串格式）
     */
    public boolean deleteProxyServer(String id) {
        try {
            // 将字符串 ID 转换为整数索引
            int index = Integer.parseInt(id);
            
            boolean removed = config.removeProxyServer(index);
            if (removed) {
                saveConfig();
                logger.info("删除代理服务器 [{}]", index);
                return true;
            }
            return false;
        } catch (NumberFormatException e) {
            logger.error("无效的 ID 格式：{}", id, e);
            return false;
        } catch (IOException e) {
            logger.error("保存配置失败", e);
            return false;
        }
    }
    
    // ==================== 代理规则管理 ====================
    
    /**
     * 获取所有代理规则
     */
    public List<ProxyRule> getAllRules() {
        return config.getRules();
    }
    
    /**
     * 添加代理规则
     */
    public ProxyRule addRule(ProxyRule rule) {
        if (rule.getId() == null) {
            rule.setId("rule_" + System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8));
        }
        
        if (rule.getCreateTime() == null) {
            rule.setCreateTime(System.currentTimeMillis());
        }
        
        rule.setUpdateTime(System.currentTimeMillis());
        
        if (config.getRules() == null) {
            config.setRules(new java.util.ArrayList<>());
        }
        
        config.getRules().add(rule);
        
        try {
            saveConfig();
            logger.info("添加代理规则：应用={}, 协议={}", rule.getAppName(), rule.getProtocol());
        } catch (IOException e) {
            logger.error("保存配置失败", e);
        }
        
        return rule;
    }
    
    /**
     * 更新代理规则
     */
    public boolean updateRule(String id, ProxyRule rule) {
        if (config.getRules() == null) {
            return false;
        }
        
        for (int i = 0; i < config.getRules().size(); i++) {
            ProxyRule existingRule = config.getRules().get(i);
            if (id.equals(existingRule.getId())) {
                // 更新现有对象的属性值，而不是替换对象引用
                existingRule.setAppName(rule.getAppName());
                existingRule.setAppPath(rule.getAppPath());
                existingRule.setAction(rule.getAction());
                existingRule.setProxyServerIndex(rule.getProxyServerIndex());
                existingRule.setProxyServerId(rule.getProxyServerId());
                existingRule.setProtocol(rule.getProtocol());
                existingRule.setEnabled(rule.getEnabled());
                existingRule.setDescription(rule.getDescription());
                existingRule.setTargetHosts(rule.getTargetHosts());
                existingRule.setTargetPorts(rule.getTargetPorts());
                existingRule.setPriority(rule.getPriority());
                existingRule.setUpdateTime(System.currentTimeMillis());
                
                try {
                    saveConfig();
                    logger.info("更新代理规则：{}", id);
                    return true;
                } catch (IOException e) {
                    logger.error("保存配置失败", e);
                    return false;
                }
            }
        }
        
        return false;
    }
    
    /**
     * 删除代理规则
     */
    public boolean deleteRule(String id) {
        if (config.getRules() == null) {
            return false;
        }
        
        boolean removed = config.getRules().removeIf(rule -> id.equals(rule.getId()));
        if (removed) {
            try {
                saveConfig();
                logger.info("删除代理规则：{}", id);
                return true;
            } catch (IOException e) {
                logger.error("保存配置失败", e);
            }
        }
        return false;
    }
    
    /**
     * 根据应用名称查找规则
     */
    public ProxyRule findRuleByAppName(String appName) {
        if (config.getRules() == null || appName == null) {
            return null;
        }
        
        return config.getRules().stream()
            .filter(rule -> appName.equals(rule.getAppName()))
            .filter(rule -> rule.getEnabled())
            .findFirst()
            .orElse(null);
    }
}
