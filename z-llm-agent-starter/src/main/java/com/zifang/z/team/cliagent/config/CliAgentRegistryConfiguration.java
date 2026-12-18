package com.zifang.z.team.cliagent.config;

import com.zifang.z.config.client.config.ZConfigService;
import com.zifang.z.config.client.naming.ZNamingService;
import com.zifang.z.config.starter.properties.ZConfigProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 将 z-config naming 注册接入 CLI Agent starter（复用 z-config starter 自动装配的客户端 bean）。
 */
@Configuration
public class CliAgentRegistryConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public ZConfigRegistryBootstrap zConfigRegistryBootstrap(
            CliAgentProperties properties,
            ObjectProvider<EmbeddedProxyBootstrap> embeddedProxyProvider,
            ObjectProvider<ZNamingService> namingProvider,
            ObjectProvider<ZConfigService> configProvider,
            ObjectProvider<ZConfigProperties> zConfigPropertiesProvider) {
        return new ZConfigRegistryBootstrap(properties, embeddedProxyProvider,
                namingProvider, configProvider, zConfigPropertiesProvider);
    }
}
