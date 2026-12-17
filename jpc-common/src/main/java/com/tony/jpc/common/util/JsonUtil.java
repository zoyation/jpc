package com.tony.jpc.common.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.JpcConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * JSON 配置工具类
 */
public class JsonUtil {

    private static final Logger logger = LoggerFactory.getLogger(JsonUtil.class);
    
    private static final ObjectMapper objectMapper = new ObjectMapper();
    
    static {
        // 配置 ObjectMapper
        objectMapper.enable(SerializationFeature.INDENT_OUTPUT);
        // 忽略未知字段：配置文件新增/删减字段时不会导致反序列化失败，保证向后兼容
        objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }
    
    /**
     * 将对象转换为 JSON 字符串
     */
    public static String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            logger.error("对象转 JSON 失败", e);
            throw new RuntimeException("对象转 JSON 失败", e);
        }
    }
    
    /**
     * 将 JSON 字符串转换为对象
     */
    public static <T> T fromJson(String json, Class<T> clazz) {
        try {
            return objectMapper.readValue(json, clazz);
        } catch (JsonProcessingException e) {
            logger.error("JSON 转对象失败", e);
            throw new RuntimeException("JSON 转对象失败", e);
        }
    }
    
    /**
     * 从文件读取 JSON 配置
     */
    public static <T> T readFromJsonFile(String filePath, Class<T> clazz) throws IOException {
        Path path = Paths.get(filePath);
        if (!Files.exists(path)) {
            return null;
        }
        String json = Files.readString(path);
        return fromJson(json, clazz);
    }
    
    /**
     * 将配置写入 JSON 文件
     */
    public static void writeToJsonFile(String filePath, Object config) throws IOException {
        Path path = Paths.get(filePath);
        
        // 确保目录存在
        File parentDir = path.getParent().toFile();
        if (!parentDir.exists()) {
            parentDir.mkdirs();
        }
        
        String json = toJson(config);
        Files.writeString(path, json);
        logger.info("配置已保存到：{}", filePath);
    }
    
    /**
     * 保存 JPC 配置到文件
     */
    public static void saveConfig(JpcConfig config, String configDir) throws IOException {
        String configPath = Paths.get(configDir, JpcConstants.CONFIG_FILE).toString();
        writeToJsonFile(configPath, config);
    }
    
    /**
     * 从文件加载 JPC 配置
     */
    public static JpcConfig loadConfig(String configDir) throws IOException {
        String configPath = Paths.get(configDir, JpcConstants.CONFIG_FILE).toString();
        JpcConfig config = readFromJsonFile(configPath, JpcConfig.class);
        if (config == null) {
            // 如果配置文件不存在，创建默认配置
            config = new JpcConfig();
            saveConfig(config, configDir);
        }
        return config;
    }
}
