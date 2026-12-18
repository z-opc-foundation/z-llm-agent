package com.zifang.z.team.cliagent.config;

import com.zifang.z.config.client.config.ZConfigService;
import com.zifang.z.config.client.naming.ZNamingService;
import com.zifang.z.config.starter.properties.ZConfigProperties;
import com.zifang.z.team.agent.proxy.ZConfigRegistryConfig;
import com.zifang.z.team.agent.proxy.ZConfigRegistryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;

/**
 * Spring 形态下使用 z-config-spring-boot-starter 自动装配的
 * {@link ZNamingService} / {@link ZConfigService} 注册内嵌 proxy 与各 CLI 服务。
 *
 * <p>降级语义：z.config.enabled=false 或缺少 ZNamingService bean 时直接跳过（只记日志），
 * 不阻断应用启动；注册失败只在服务内部记 warning，不影响 HTTP 服务就绪。
 */
public class ZConfigRegistryBootstrap implements ApplicationRunner, DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(ZConfigRegistryBootstrap.class);

    private final CliAgentProperties properties;
    private final ObjectProvider<EmbeddedProxyBootstrap> embeddedProxyProvider;
    private final ObjectProvider<ZNamingService> namingProvider;
    private final ObjectProvider<ZConfigService> configProvider;
    private final ObjectProvider<ZConfigProperties> zConfigPropertiesProvider;

    private volatile ZConfigRegistryService registryService;

    public ZConfigRegistryBootstrap(CliAgentProperties properties,
                                    ObjectProvider<EmbeddedProxyBootstrap> embeddedProxyProvider,
                                    ObjectProvider<ZNamingService> namingProvider,
                                    ObjectProvider<ZConfigService> configProvider,
                                    ObjectProvider<ZConfigProperties> zConfigPropertiesProvider) {
        this.properties = properties;
        this.embeddedProxyProvider = embeddedProxyProvider;
        this.namingProvider = namingProvider;
        this.configProvider = configProvider;
        this.zConfigPropertiesProvider = zConfigPropertiesProvider;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!properties.isEnabled()) {
            log.info("[z-config-registry] cli-agent disabled, skip registration");
            return;
        }
        CliAgentProperties.Registry registryProps = properties.getRegistry();
        if (registryProps == null || !registryProps.isEnabled()) {
            log.info("[z-config-registry] cli-agent.registry.enabled=false, skip registration");
            return;
        }
        ZNamingService namingService = namingProvider.getIfAvailable();
        if (namingService == null) {
            log.info("[z-config-registry] ZNamingService bean not available "
                    + "(set z.config.enabled=true and z.config.server-addr), skip registration");
            return;
        }
        EmbeddedProxyBootstrap embeddedProxy = embeddedProxyProvider.getIfAvailable();
        if (embeddedProxy == null) {
            log.info("[z-config-registry] embedded proxy not started, skip registration");
            return;
        }

        ZConfigProperties zConfigProperties = zConfigPropertiesProvider.getIfAvailable();
        ZConfigRegistryConfig config = new ZConfigRegistryConfig();
        config.setEnabled(true);
        config.setServiceName(registryProps.getServiceName());
        config.setClusterName(registryProps.getClusterName());
        config.setHeartbeatIntervalSeconds(registryProps.getHeartbeatIntervalSeconds());
        String ip = firstNonBlank(registryProps.getIp(),
                zConfigProperties != null ? zConfigProperties.getNaming().getIp() : null);
        config.setIp(ip);
        if (zConfigProperties != null) {
            config.setServerAddr(zConfigProperties.getServerAddr());
            if (zConfigProperties.getNamespace() != null) {
                config.setNamespace(zConfigProperties.getNamespace());
            }
        }

        int port = embeddedProxy.getActualPort() > 0
                ? embeddedProxy.getActualPort() : properties.getProxyPort();
        ZConfigRegistryService service = new ZConfigRegistryService(
                namingService, configProvider.getIfAvailable(), config);
        this.registryService = service;
        try {
            boolean ok = service.register(port, embeddedProxy.getDiscoveredClis(), ip);
            log.info("[z-config-registry] registration finished: success=" + ok
                    + " serviceName=" + config.getServiceName() + " port=" + port);
        } catch (Exception e) {
            log.warn("[z-config-registry] registration failed (non-fatal): " + e.getMessage(), e);
        }
    }

    @Override
    public void destroy() {
        ZConfigRegistryService service = this.registryService;
        if (service == null) {
            return;
        }
        try {
            service.deregister();
        } catch (Exception e) {
            log.warn("[z-config-registry] deregistration failed (ignored): " + e.getMessage(), e);
        }
    }

    private static String firstNonBlank(String first, String second) {
        if (first != null && !first.trim().isEmpty()) {
            return first.trim();
        }
        if (second != null && !second.trim().isEmpty()) {
            return second.trim();
        }
        return null;
    }
}
