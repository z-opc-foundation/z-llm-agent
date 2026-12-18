package com.zifang.z.team.cliagent.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CliAgentPropertiesTest {

    @Test
    void registryDefaultsAreReasonable() {
        CliAgentProperties properties = new CliAgentProperties();
        CliAgentProperties.Registry registry = properties.getRegistry();
        assertNotNull(registry);
        assertTrue(registry.isEnabled());
        assertEquals("z-llm-agent-proxy", registry.getServiceName());
        assertEquals("DEFAULT", registry.getClusterName());
        assertEquals(30L, registry.getHeartbeatIntervalSeconds());
        assertEquals("", registry.getIp());
    }

    @Test
    void registryPropertiesBindFromEnvironment() {
        StandardEnvironment environment = new StandardEnvironment();
        Map<String, Object> source = new HashMap<String, Object>();
        source.put("cli-agent.registry.enabled", "false");
        source.put("cli-agent.registry.service-name", "custom-proxy");
        source.put("cli-agent.registry.cluster-name", "blue");
        source.put("cli-agent.registry.heartbeat-interval-seconds", "15");
        source.put("cli-agent.registry.ip", "10.0.0.9");
        environment.getPropertySources().addFirst(new MapPropertySource("test", source));
        ConfigurationPropertySources.attach(environment);

        CliAgentProperties bound = Binder.get(environment)
                .bind("cli-agent", Bindable.of(CliAgentProperties.class))
                .get();

        CliAgentProperties.Registry registry = bound.getRegistry();
        assertNotNull(registry);
        assertFalse(registry.isEnabled());
        assertEquals("custom-proxy", registry.getServiceName());
        assertEquals("blue", registry.getClusterName());
        assertEquals(15L, registry.getHeartbeatIntervalSeconds());
        assertEquals("10.0.0.9", registry.getIp());
    }

    @Test
    void settersNormalizeBlankValues() {
        CliAgentProperties.Registry registry = new CliAgentProperties.Registry();
        registry.setServiceName(" ");
        registry.setClusterName(" ");
        registry.setHeartbeatIntervalSeconds(0);
        registry.setIp(null);
        assertEquals("z-llm-agent-proxy", registry.getServiceName());
        assertEquals("DEFAULT", registry.getClusterName());
        assertEquals(30L, registry.getHeartbeatIntervalSeconds());
        assertEquals("", registry.getIp());
    }
}
