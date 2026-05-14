package com.tony.jpc.core.p2p;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.DefaultHttpHeaders;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpClientCodec;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.websocketx.*;
import io.netty.handler.codec.http.websocketx.extensions.compression.WebSocketClientCompressionHandler;
import io.netty.util.CharsetUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * JRP P2P 客户端
 * <p>
 * 通过 WebSocket 连接到 JRP 信令服务器，实现 P2P 打洞和直连通信
 */
public class JrpP2PClient {
    
    private static final Logger logger = LoggerFactory.getLogger(JrpP2PClient.class);
    private static final ObjectMapper objectMapper = new ObjectMapper();
    
    private final ProxyServerConfig proxyServer;
    private final String signalingUrl;
    private EventLoopGroup eventLoopGroup;
    private Channel wsChannel;
    private volatile boolean connected = false;
    private volatile boolean authenticated = false;
    
    // P2P 连接缓存 (key: peerId, value: P2PConnection)
    private final ConcurrentHashMap<String, P2PConnection> p2pConnections = new ConcurrentHashMap<>();
    
    // 认证结果 Future
    private CompletableFuture<Boolean> authFuture;
    
    public JrpP2PClient(ProxyServerConfig proxyServer) {
        this.proxyServer = proxyServer;
        // 构建信令服务器 URL
        String protocol = "wss".equalsIgnoreCase(proxyServer.getProtocol()) ? "wss" : "ws";
        this.signalingUrl = String.format("%s://%s:%d/p2p", 
                protocol, 
                proxyServer.getHost(), 
                proxyServer.getPort());
    }
    
    /**
     * 连接到信令服务器并认证
     */
    public CompletableFuture<Boolean> connectAndAuth() {
        authFuture = new CompletableFuture<>();
        
        eventLoopGroup = new NioEventLoopGroup(1);
        
        try {
            URI uri = new URI(signalingUrl);
            
            WebSocketClientHandshaker handshaker = WebSocketClientHandshakerFactory.newHandshaker(
                    uri,
                    WebSocketVersion.V13,
                    null,
                    true,
                    new DefaultHttpHeaders()
            );
            
            Bootstrap bootstrap = new Bootstrap();
            bootstrap.group(eventLoopGroup)
                    .channel(NioSocketChannel.class)
                    .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, proxyServer.getConnectTimeout())
                    .handler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel ch) {
                            ChannelPipeline p = ch.pipeline();
                            p.addLast(new HttpClientCodec());
                            p.addLast(new HttpObjectAggregator(8192));
                            p.addLast(WebSocketClientCompressionHandler.INSTANCE);
                            p.addLast(new WebSocketClientProtocolHandler(handshaker));
                            p.addLast(new JrpP2PWebSocketHandler());
                        }
                    });
            
            bootstrap.connect(uri.getHost(), uri.getPort())
                    .addListener((ChannelFutureListener) future -> {
                        if (!future.isSuccess()) {
                            logger.error("连接到信令服务器失败: {}", signalingUrl, future.cause());
                            authFuture.completeExceptionally(future.cause());
                        } else {
                            wsChannel = future.channel();
                            logger.info("已连接到信令服务器: {}", signalingUrl);
                            
                            // 等待 WebSocket 握手完成
                            wsChannel.closeFuture().addListener(closeFuture -> {
                                connected = false;
                                authenticated = false;
                                logger.warn("与信令服务器的连接已断开");
                            });
                        }
                    });
            
        } catch (URISyntaxException e) {
            logger.error("信令服务器 URL 格式错误: {}", signalingUrl, e);
            authFuture.completeExceptionally(e);
        }
        
        return authFuture;
    }
    
    /**
     * 发起 P2P 打洞请求
     * 
     * @param peerId 对端客户端ID
     * @param protocol 协议类型（TCP/UDP）
     * @return P2P 连接 Future
     */
    public CompletableFuture<P2PConnection> initiateP2PConnection(String peerId, String protocol) {
        if (!authenticated) {
            CompletableFuture<P2PConnection> failedFuture = new CompletableFuture<>();
            failedFuture.completeExceptionally(new IllegalStateException("未认证"));
            return failedFuture;
        }
        
        // 检查是否已有连接
        P2PConnection existingConnection = p2pConnections.get(peerId);
        if (existingConnection != null && existingConnection.isActive()) {
            logger.debug("复用现有 P2P 连接: {}", peerId);
            return CompletableFuture.completedFuture(existingConnection);
        }
        
        // 创建新的 P2P 连接
        P2PConnection connection = new P2PConnection(peerId, protocol);
        p2pConnections.put(peerId, connection);
        
        // 发送打洞请求
        try {
            JrpP2PMessage message = new JrpP2PMessage(JrpP2PMessage.MessageType.HOLE_PUNCH_REQUEST);
            message.setClientId(proxyServer.getUsername());
            message.setPeerId(peerId);
            message.setProtocol(protocol);
            
            String json = objectMapper.writeValueAsString(message);
            wsChannel.writeAndFlush(new TextWebSocketFrame(json));
            
            logger.info("已发送 P2P 打洞请求到: {}, 协议: {}", peerId, protocol);
            
        } catch (Exception e) {
            logger.error("发送打洞请求失败", e);
            connection.fail(e);
            p2pConnections.remove(peerId);
        }
        
        return connection.getConnectionFuture();
    }
    
    /**
     * 发送数据到对端
     * 
     * @param peerId 对端客户端ID
     * @param data 数据
     */
    public void sendDataToPeer(String peerId, byte[] data) {
        P2PConnection connection = p2pConnections.get(peerId);
        if (connection != null && connection.isActive()) {
            connection.sendData(data);
        } else {
            logger.warn("P2P 连接不存在或未激活: {}", peerId);
        }
    }
    
    /**
     * 关闭客户端
     */
    public void shutdown() {
        logger.info("关闭 JRP P2P 客户端");
        
        // 关闭所有 P2P 连接
        p2pConnections.values().forEach(P2PConnection::close);
        p2pConnections.clear();
        
        // 关闭 WebSocket 连接
        if (wsChannel != null && wsChannel.isActive()) {
            try {
                JrpP2PMessage closeMessage = new JrpP2PMessage(JrpP2PMessage.MessageType.CLOSE);
                closeMessage.setClientId(proxyServer.getUsername());
                String json = objectMapper.writeValueAsString(closeMessage);
                wsChannel.writeAndFlush(new TextWebSocketFrame(json))
                        .addListener(ChannelFutureListener.CLOSE);
            } catch (Exception e) {
                logger.error("发送关闭消息失败", e);
                wsChannel.close();
            }
        }
        
        // 关闭 EventLoopGroup
        if (eventLoopGroup != null) {
            eventLoopGroup.shutdownGracefully(0, 5, TimeUnit.SECONDS);
        }
        
        connected = false;
        authenticated = false;
        
        logger.info("JRP P2P 客户端已关闭");
    }
    
    /**
     * WebSocket 处理器
     */
    private class JrpP2PWebSocketHandler extends SimpleChannelInboundHandler<Object> {
        
        @Override
        public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
            if (evt instanceof WebSocketClientProtocolHandler.ClientHandshakeStateEvent) {
                WebSocketClientProtocolHandler.ClientHandshakeStateEvent event = 
                        (WebSocketClientProtocolHandler.ClientHandshakeStateEvent) evt;
                
                if (event == WebSocketClientProtocolHandler.ClientHandshakeStateEvent.HANDSHAKE_COMPLETE) {
                    logger.info("WebSocket 握手完成");
                    connected = true;
                    
                    // 发送认证请求
                    sendAuthRequest(ctx);
                }
            }
        }
        
        @Override
        protected void channelRead0(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (msg instanceof FullHttpResponse) {
                FullHttpResponse response = (FullHttpResponse) msg;
                logger.error("收到 HTTP 响应（不应该发生）: {}", response.status());
                
            } else if (msg instanceof TextWebSocketFrame) {
                TextWebSocketFrame frame = (TextWebSocketFrame) msg;
                handleTextMessage(frame.text());
                
            } else if (msg instanceof BinaryWebSocketFrame) {
                BinaryWebSocketFrame frame = (BinaryWebSocketFrame) msg;
                handleBinaryMessage(frame.content());
            }
        }
        
        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
            logger.error("WebSocket 异常", cause);
            ctx.close();
        }
        
        /**
         * 发送认证请求
         */
        private void sendAuthRequest(ChannelHandlerContext ctx) {
            try {
                JrpP2PMessage authMessage = new JrpP2PMessage(JrpP2PMessage.MessageType.AUTH_REQUEST);
                authMessage.setClientId(proxyServer.getUsername());
                authMessage.setToken(proxyServer.getPassword());
                
                String json = objectMapper.writeValueAsString(authMessage);
                ctx.channel().writeAndFlush(new TextWebSocketFrame(json));
                
                logger.info("已发送认证请求: {}", proxyServer.getUsername());
                
            } catch (Exception e) {
                logger.error("发送认证请求失败", e);
                if (authFuture != null) {
                    authFuture.completeExceptionally(e);
                }
            }
        }
        
        /**
         * 处理文本消息
         */
        private void handleTextMessage(String text) {
            try {
                JrpP2PMessage message = objectMapper.readValue(text, JrpP2PMessage.class);
                logger.debug("收到消息: {}", message);
                
                switch (message.getType()) {
                    case AUTH_RESPONSE:
                        handleAuthResponse(message);
                        break;
                    case HOLE_PUNCH_RESPONSE:
                        handleHolePunchResponse(message);
                        break;
                    case DIRECT_CONNECT_TEST:
                        handleDirectConnectTest(message);
                        break;
                    case HEARTBEAT:
                        handleHeartbeat(message);
                        break;
                    default:
                        logger.warn("未知消息类型: {}", message.getType());
                }
                
            } catch (Exception e) {
                logger.error("处理文本消息失败", e);
            }
        }
        
        /**
         * 处理二进制消息
         */
        private void handleBinaryMessage(ByteBuf buf) {
            // TODO: 处理二进制数据（用于 P2P 直连后的数据传输）
            logger.debug("收到二进制数据: {} bytes", buf.readableBytes());
        }
        
        /**
         * 处理认证响应
         */
        private void handleAuthResponse(JrpP2PMessage message) {
            String data = message.getData();
            boolean success = "SUCCESS".equals(data);
            
            if (success) {
                authenticated = true;
                logger.info("认证成功");
                if (authFuture != null) {
                    authFuture.complete(true);
                }
            } else {
                logger.error("认证失败: {}", data);
                if (authFuture != null) {
                    authFuture.complete(false);
                }
            }
        }
        
        /**
         * 处理打洞响应
         */
        private void handleHolePunchResponse(JrpP2PMessage message) {
            String peerId = message.getPeerId();
            P2PConnection connection = p2pConnections.get(peerId);
            
            if (connection != null) {
                connection.handleHolePunchResponse(message);
            } else {
                logger.warn("收到未知对端的打洞响应: {}", peerId);
            }
        }
        
        /**
         * 处理直连测试
         */
        private void handleDirectConnectTest(JrpP2PMessage message) {
            // TODO: 实现直连测试逻辑
            logger.info("收到直连测试请求: {}", message);
        }
        
        /**
         * 处理心跳
         */
        private void handleHeartbeat(JrpP2PMessage message) {
            // 回复心跳
            try {
                JrpP2PMessage heartbeatResponse = new JrpP2PMessage(JrpP2PMessage.MessageType.HEARTBEAT);
                heartbeatResponse.setClientId(proxyServer.getUsername());
                String json = objectMapper.writeValueAsString(heartbeatResponse);
                wsChannel.writeAndFlush(new TextWebSocketFrame(json));
            } catch (Exception e) {
                logger.error("发送心跳响应失败", e);
            }
        }
    }
}
