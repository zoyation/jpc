package com.tony.jpc.core.proxy;

import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;

/**
 * 代理连接初始化器
 * <p>
 * 用于建立到代理服务器的基础连接，不执行任何协议握手
 * 握手操作在后续步骤中单独执行
 */
public class ProxyConnectionInitializer extends ChannelInboundHandlerAdapter {
    
    private static final Logger logger = LoggerFactory.getLogger(ProxyConnectionInitializer.class);
    
    private final ProxyServerConfig proxyServer;
    private final CompletableFuture<Channel> future;
    
    public ProxyConnectionInitializer(ProxyServerConfig proxyServer, CompletableFuture<Channel> future) {
        this.proxyServer = proxyServer;
        this.future = future;
    }
    
    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        logger.debug("代理服务器连接已建立: {}:{}", proxyServer.getHost(), proxyServer.getPort());
        // 连接建立成功，完成 future
        future.complete(ctx.channel());
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("代理服务器连接异常", cause);
        future.completeExceptionally(cause);
        ctx.close();
    }
}
