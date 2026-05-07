package com.tony.jpc.core.proxy;

import com.tony.jpc.common.constant.JpcConstants;
import com.tony.jpc.common.model.ProxyServerConfig;
import io.netty.bootstrap.Bootstrap;
import io.netty.buffer.ByteBuf;
import io.netty.channel.*;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetSocketAddress;

/**
 * 代理转发器 - 支持 SOCKS5、SOCKS4、HTTP、HTTPS 代理
 */
public class ProxyForwarder {

    private static final Logger logger = LoggerFactory.getLogger(ProxyForwarder.class);
    
    private final EventLoopGroup group = new NioEventLoopGroup();
    
    /**
     * 启动代理转发
     * @param localPort 本地监听端口
     * @param proxyConfig 代理服务器配置
     */
    public void startForwarding(int localPort, ProxyServerConfig proxyConfig) {
        try {
            Bootstrap bootstrap = new Bootstrap()
                .group(group)
                .channel(NioSocketChannel.class)
                .option(ChannelOption.SO_KEEPALIVE, true)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, proxyConfig.getConnectTimeout());
            
            final String proxyHost = proxyConfig.getHost();
            final int proxyPort = proxyConfig.getPort();
            final String protocol = proxyConfig.getProtocol();
            
            bootstrap.handler(new ChannelInitializer<SocketChannel>() {
                @Override
                protected void initChannel(SocketChannel ch) throws Exception {
                    ChannelPipeline pipeline = ch.pipeline();
                    
                    // 根据协议类型添加不同的代理处理器
                    if (JpcConstants.PROXY_SOCKS5.equals(protocol)) {
                        io.netty.handler.proxy.Socks5ProxyHandler socks5Handler;
                        if (proxyConfig.getAuthEnabled() != null && proxyConfig.getAuthEnabled() &&
                            proxyConfig.getUsername() != null && proxyConfig.getPassword() != null) {
                            socks5Handler = new io.netty.handler.proxy.Socks5ProxyHandler(
                                InetSocketAddress.createUnresolved(proxyHost, proxyPort),
                                proxyConfig.getUsername(),
                                proxyConfig.getPassword()
                            );
                            logger.debug("SOCKS5代理：启用认证");
                        } else {
                            socks5Handler = new io.netty.handler.proxy.Socks5ProxyHandler(
                                InetSocketAddress.createUnresolved(proxyHost, proxyPort)
                            );
                            logger.debug("SOCKS5代理：未启用认证");
                        }
                        pipeline.addLast("socks5", socks5Handler);
                    } else if (JpcConstants.PROXY_SOCKS4.equals(protocol)) {
                        io.netty.handler.proxy.Socks4ProxyHandler socks4Handler;
                        // SOCKS4使用userId字段，如果启用了认证且有userId则传入
                        if (proxyConfig.getAuthEnabled() != null && proxyConfig.getAuthEnabled() &&
                            proxyConfig.getUserId() != null && !proxyConfig.getUserId().isEmpty()) {
                            socks4Handler = new io.netty.handler.proxy.Socks4ProxyHandler(
                                InetSocketAddress.createUnresolved(proxyHost, proxyPort),
                                proxyConfig.getUserId()
                            );
                            logger.debug("SOCKS4代理：启用认证，userId:{}", proxyConfig.getUserId());
                        } else {
                            socks4Handler = new io.netty.handler.proxy.Socks4ProxyHandler(
                                InetSocketAddress.createUnresolved(proxyHost, proxyPort)
                            );
                            logger.debug("SOCKS4代理：未启用认证");
                        }
                        pipeline.addLast("socks4", socks4Handler);
                    } else if (JpcConstants.PROXY_HTTP.equals(protocol) || JpcConstants.PROXY_HTTPS.equals(protocol)) {
                        io.netty.handler.proxy.HttpProxyHandler httpProxyHandler;
                        if (proxyConfig.getAuthEnabled() != null && proxyConfig.getAuthEnabled() &&
                            proxyConfig.getUsername() != null && proxyConfig.getPassword() != null) {
                            httpProxyHandler = new io.netty.handler.proxy.HttpProxyHandler(
                                InetSocketAddress.createUnresolved(proxyHost, proxyPort),
                                proxyConfig.getUsername(),
                                proxyConfig.getPassword()
                            );
                            logger.debug("HTTP/HTTPS代理：启用认证，用户名:{}", proxyConfig.getUsername());
                        } else {
                            httpProxyHandler = new io.netty.handler.proxy.HttpProxyHandler(
                                InetSocketAddress.createUnresolved(proxyHost, proxyPort)
                            );
                            logger.debug("HTTP/HTTPS代理：未启用认证");
                        }
                        pipeline.addLast("http-proxy", httpProxyHandler);
                        
                        // 如果是 HTTPS 代理，添加 SSL 处理（后续实现）
                        if (JpcConstants.PROXY_HTTPS.equals(protocol)) {
                            // TODO: 添加 SSL/TLS 支持
                        }
                    }
                    
                    // 添加 HTTP 编解码器
                    pipeline.addLast("http-request-encoder", new HttpRequestEncoder());
                    pipeline.addLast("http-response-decoder", new HttpResponseDecoder());
                    
                    // 添加业务处理器
                    pipeline.addLast("handler", new SimpleChannelInboundHandler<HttpObject>() {
                        @Override
                        protected void channelRead0(ChannelHandlerContext ctx, HttpObject msg) throws Exception {
                            if (msg instanceof HttpResponse) {
                                HttpResponse response = (HttpResponse) msg;
                                logger.debug("收到 HTTP 响应：{} {}", response.protocolVersion(), response.status());
                                
                                // 读取响应内容
                                if (ctx.channel().isActive()) {
                                    ByteBuf content = ((HttpContent) msg).content();
                                    if (content != null) {
                                        logger.debug("响应内容大小：{} bytes", content.readableBytes());
                                    }
                                }
                            }
                            
                            // 如果是最后一个包，关闭连接
                            if (msg instanceof LastHttpContent) {
                                ctx.close();
                            }
                        }
                        
                        @Override
                        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
                            logger.error("HTTP 请求异常", cause);
                            ctx.close();
                        }
                    });
                }
            });
            
            // 绑定本地端口
            ChannelFuture future = bootstrap.bind(localPort).sync();
            logger.info("代理转发已启动，监听端口：{}, 代理服务器：{}:{}, 协议：{}", 
                localPort, proxyHost, proxyPort, protocol);
            
            future.channel().closeFuture().sync();
            
        } catch (InterruptedException e) {
            logger.error("代理转发启动失败", e);
            Thread.currentThread().interrupt();
        } finally {
            shutdown();
        }
    }
    
    /**
     * 关闭代理转发
     */
    public void shutdown() {
        if (group != null) {
            group.shutdownGracefully();
            logger.info("代理转发已关闭");
        }
    }
}
