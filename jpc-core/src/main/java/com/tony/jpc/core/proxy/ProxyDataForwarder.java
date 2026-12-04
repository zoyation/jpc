package com.tony.jpc.core.proxy;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 代理数据转发处理器。
 * <p>
 * 负责将目标服务器返回的响应数据交给 {@link TcpProxySession} 做序号翻译并注入回网络栈。
 * 该处理器位于代理连接 pipeline 的入站方向末尾。
 */
public class ProxyDataForwarder extends ChannelInboundHandlerAdapter {

    private static final Logger logger = LoggerFactory.getLogger(ProxyDataForwarder.class);

    private final TcpProxySession session;

    public ProxyDataForwarder(TcpProxySession session) {
        this.session = session;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
        if (msg instanceof ByteBuf) {
            ByteBuf buf = (ByteBuf) msg;
            try {
                int len = buf.readableBytes();
                if (len > 0) {
                    byte[] data = new byte[len];
                    buf.readBytes(data);
                    session.onProxyResponse(data);
                }
            } finally {
                buf.release();
            }
        } else {
            super.channelRead(ctx, msg);
        }
    }

    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        session.onProxyClosed();
        super.channelInactive(ctx);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
        logger.error("代理数据转发异常", cause);
        ctx.close();
    }
}
