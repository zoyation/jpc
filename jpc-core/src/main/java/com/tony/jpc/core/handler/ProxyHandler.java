package com.tony.jpc.core.handler;

import com.tony.jpc.common.model.ConnectionInfo;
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
    private final ConnectionInfo connection;

    public ProxyHandler(String remoteHost, int remotePort, String appName, ConnectionInfo connection) {
        this.remoteHost = remoteHost;
        this.remotePort = remotePort;
        this.appName = appName;
        this.connection = connection;
    }
    
    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof ByteBuf) {
            ByteBuf buf = (ByteBuf) msg;
            // 记录下载流量（代理服务器返回的响应数据）
            int bytes = buf.readableBytes();
            TrafficRecorder.recordTraffic(appName, 0, bytes);
            if (connection != null) {
                connection.addReceived(bytes);
            }
            
            logger.debug("收到来自 {}:{} 的数据，大小：{} bytes", 
                remoteHost, remotePort, buf.readableBytes());
            
            // 继续传递给下一个 inbound 处理器（如 ProxyDataForwarder 注入回网络栈）
            ctx.fireChannelRead(msg);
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
