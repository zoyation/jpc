package com.tony.jpc.core.proxy;

import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.handler.codec.http.HttpClientCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;

/**
 * 代理协议握手处理器
 * <p>
 * 在连接到代理服务器后，根据协议类型执行相应的握手流程
 * 握手完成后，移除此处理器，Channel 即可用于数据传输
 */
public class ProxyHandshakeHandler extends ChannelInboundHandlerAdapter {
    
    private static final Logger logger = LoggerFactory.getLogger(ProxyHandshakeHandler.class);
    
    private final ProxyServerConfig proxyServer;
    private final String targetHost;
    private final int targetPort;
    private final CompletableFuture<Channel> future;
    
    public ProxyHandshakeHandler(ProxyServerConfig proxyServer, String targetHost, int targetPort,
                                  CompletableFuture<Channel> future) {
        this.proxyServer = proxyServer;
        this.targetHost = targetHost;
        this.targetPort = targetPort;
        this.future = future;
    }
    
    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        startHandshake(ctx.channel());
    }

    /**
     * 启动协议握手（用于连接已激活的情况，例如复用连接池中的预连接）。
     */
    public void startHandshake(Channel channel) {
        // 根据协议类型执行握手
        String protocol = proxyServer.getProtocol().toUpperCase();

        switch (protocol) {
            case JpcConstants.PROXY_SOCKS5:
                performSocks5Handshake(channel);
                break;
            case JpcConstants.PROXY_SOCKS4:
                performSocks4Handshake(channel);
                break;
            case JpcConstants.PROXY_HTTP:
            case JpcConstants.PROXY_HTTPS:
                performHttpConnect(channel);
                break;
            default:
                future.completeExceptionally(new IllegalArgumentException("不支持的代理协议: " + protocol));
                channel.close();
        }
    }
    
    /**
     * 执行 SOCKS5 握手
     */
    private void performSocks5Handshake(Channel channel) {
        Socks5HandshakeHandler handler = new Socks5HandshakeHandler(proxyServer, targetHost, targetPort, future);
        channel.pipeline().addLast(handler);
        handler.startHandshake(channel);
    }
    
    /**
     * 执行 SOCKS4 握手
     */
    private void performSocks4Handshake(Channel channel) {
        Socks4HandshakeHandler handler = new Socks4HandshakeHandler(proxyServer, targetHost, targetPort, future);
        channel.pipeline().addLast(handler);
        handler.startHandshake(channel);
    }
    
    /**
     * 执行 HTTP CONNECT
     */
    private void performHttpConnect(Channel channel) {
        // HTTP CONNECT 需要 codec 来编码请求、解码响应（握手成功后由 HttpConnectHandler 移除）
        channel.pipeline().addLast("codec", new HttpClientCodec());
        HttpConnectHandler handler = new HttpConnectHandler(proxyServer, targetHost, targetPort, future);
        channel.pipeline().addLast(handler);
        handler.startHandshake(channel);
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("代理握手异常", cause);
        future.completeExceptionally(cause);
        ctx.close();
    }
}
