package com.zifang.z.team.cliagent.config;

import com.zifang.z.team.agent.proxy.CliDiscoveryService;
import com.zifang.z.team.cliagent.core.EmbeddedProxyServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * 在 cli-agent 进程内启动 agent-proxy HTTP 服务。
 */
@Component
@ConditionalOnProperty(prefix = "cli-agent", name = "embed-proxy", havingValue = "true", matchIfMissing = true)
public class EmbeddedProxyBootstrap {

    private static final Logger log = LoggerFactory.getLogger(EmbeddedProxyBootstrap.class);

    private final CliAgentProperties properties;
    private EmbeddedProxyServer proxyServer;

    public EmbeddedProxyBootstrap(CliAgentProperties properties) {
        this.properties = properties;
    }

    @PostConstruct
    public void start() {
        if (!properties.isEnabled()) {
            log.info("cli-agent disabled, skip embedded proxy");
            return;
        }
        proxyServer = new EmbeddedProxyServer(
                properties.getSessionDir(),
                properties.getProxyPort(),
                properties.getRunTimeoutSeconds()
        );
        proxyServer.start();
    }

    @PreDestroy
    public void stop() {
        if (proxyServer != null) {
            proxyServer.stop();
        }
    }

    /**
     * 内嵌 proxy 实际监听端口（启动前为 0）。
     */
    public int getActualPort() {
        return proxyServer != null ? proxyServer.getActualPort() : 0;
    }

    /**
     * 启动期发现的本机 CLI（供 z-config naming 注册）。
     */
    public java.util.List<CliDiscoveryService.DiscoveredCli> getDiscoveredClis() {
        return proxyServer != null
                ? proxyServer.getDiscoveredClis()
                : java.util.Collections.<CliDiscoveryService.DiscoveredCli>emptyList();
    }
}
