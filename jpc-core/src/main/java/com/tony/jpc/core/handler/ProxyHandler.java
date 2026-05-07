package com.tony.jpc.core.handler;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 代理请求处理 Handler
 */
public class ProxyHandler extends ChannelInboundHandlerAdapter {

    private static final Logger logger = LoggerFactory.getLogger(ProxyHandler.class);
    
    private final String remoteHost;
    private final int remotePort;
    private final String appName;
    
    public ProxyHandler(String remoteHost, int remotePort, String appName) {
        this.remoteHost = remoteHost;
        this.remotePort = remotePort;
        this.appName = appName;
    }
    
    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof ByteBuf) {
            ByteBuf buf = (ByteBuf) msg;
            // 记录流量统计
            TrafficRecorder.recordTraffic(appName, buf.readableBytes(), 0);
            
            // 转发到远程服务器
            ctx.writeAndFlush(msg);
            
            logger.debug("收到来自 {}:{} 的数据，大小：{} bytes", 
                remoteHost, remotePort, buf.readableBytes());
        } else {
            super.channelRead(ctx, msg);
        }
    }
    
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("代理处理异常 [{}:{}]", remoteHost, remotePort, cause);
        ctx.close();
    }
}
