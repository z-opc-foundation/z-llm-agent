package com.zifang.z.team.agent.proxy;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZConfigRegistryConfigTest {

    @Test
    void defaultConfigIsNotConfiguredWithoutServerAddr() {
        ZConfigRegistryConfig config = new ZConfigRegistryConfig();
        assertTrue(config.isEnabled());
        assertFalse(config.isConfigured());
        assertEquals("default", config.getNamespace());
        assertEquals("z-llm-agent-proxy", config.getServiceName());
        assertEquals("DEFAULT", config.getClusterName());
        assertEquals("z-team-register", config.getDataId());
        assertEquals("DEFAULT_GROUP", config.getGroup());
        assertEquals(30L, config.getHeartbeatIntervalSeconds());
    }

    @Test
    void fromArgsBindsNewZConfigFlagsInBothFormats() {
        String[] args = {
                "--z.config.enabled=true",
                "--z.config.server-addr", "127.0.0.1:12888",
                "--z.config.namespace=dev",
                "--z.config.username=alice",
                "--z.config.password", "s3cret",
                "--z.config.service-name", "demo-proxy",
                "--z.config.cluster-name=blue",
                "--z.config.data-id=custom-register",
                "--z.config.ip", "10.1.2.3, 10.1.2.4",
                "--z.config.heartbeat-interval-seconds=15"
        };
        ZConfigRegistryConfig config = ZConfigRegistryConfig.fromArgs(args, null);

        assertTrue(config.isConfigured());
        assertEquals("127.0.0.1:12888", config.getServerAddr());
        assertEquals("dev", config.getNamespace());
        assertEquals("alice", config.getUsername());
        assertEquals("s3cret", config.getPassword());
        assertEquals("demo-proxy", config.getServiceName());
        assertEquals("blue", config.getClusterName());
        assertEquals("custom-register", config.getDataId());
        assertEquals("10.1.2.3, 10.1.2.4", config.getIp());
        assertEquals(15L, config.getHeartbeatIntervalSeconds());
        assertEquals("demo-proxy-claude-code", config.serviceNameForCli("claude-code"));
    }

    @Test
    void legacyNacosFlagsMapToZConfig() {
        String[] args = {
                "--port=9098",
                "--nacos.addr=127.0.0.1:8848",
                "--nacos.namespace=application",
                "--nacos.data.id=legacy-register",
                "--nacos.ip=10.9.9.9"
        };
        ZConfigRegistryConfig config = ZConfigRegistryConfig.fromArgs(args, null);

        assertTrue(config.isConfigured());
        assertEquals("127.0.0.1:8848", config.getServerAddr());
        assertEquals("application", config.getNamespace());
        assertEquals("legacy-register", config.getDataId());
        assertEquals("10.9.9.9", config.getIp());
    }

    @Test
    void newZConfigFlagsTakePrecedenceOverLegacyNacosFlags() {
        String[] args = {
                "--nacos.addr=127.0.0.1:8848",
                "--z.config.server-addr=127.0.0.1:12888",
                "--nacos.namespace=legacy",
                "--z.config.namespace=zns",
                "--nacos.ip=10.0.0.1",
                "--z.config.ip=10.0.0.2"
        };
        ZConfigRegistryConfig config = ZConfigRegistryConfig.fromArgs(args, null);

        assertEquals("127.0.0.1:12888", config.getServerAddr());
        assertEquals("zns", config.getNamespace());
        assertEquals("10.0.0.2", config.getIp());
    }

    @Test
    void environmentVariablesBindWhenArgsAbsent() {
        Map<String, String> env = new HashMap<String, String>();
        env.put("Z_CONFIG_ENABLED", "true");
        env.put("Z_CONFIG_SERVER_ADDR", "env-host:12888");
        env.put("Z_CONFIG_NAMESPACE", "env-ns");
        env.put("Z_CONFIG_SERVICE_NAME", "env-proxy");
        env.put("Z_CONFIG_CLUSTER_NAME", "env-cluster");
        env.put("Z_CONFIG_DATA_ID", "env-data");
        env.put("Z_CONFIG_IP", "192.168.1.10");
        env.put("Z_CONFIG_HEARTBEAT_INTERVAL_SECONDS", "45");
        env.put("Z_CONFIG_USERNAME", "u");
        env.put("Z_CONFIG_PASSWORD", "p");

        ZConfigRegistryConfig config = ZConfigRegistryConfig.fromArgs(new String[0], env);

        assertTrue(config.isConfigured());
        assertEquals("env-host:12888", config.getServerAddr());
        assertEquals("env-ns", config.getNamespace());
        assertEquals("env-proxy", config.getServiceName());
        assertEquals("env-cluster", config.getClusterName());
        assertEquals("env-data", config.getDataId());
        assertEquals("192.168.1.10", config.getIp());
        assertEquals(45L, config.getHeartbeatIntervalSeconds());
        assertEquals("u", config.getUsername());
        assertEquals("p", config.getPassword());
    }

    @Test
    void argsOverrideEnvironmentVariables() {
        Map<String, String> env = new HashMap<String, String>();
        env.put("Z_CONFIG_SERVER_ADDR", "env-host:12888");
        env.put("Z_CONFIG_NAMESPACE", "env-ns");

        ZConfigRegistryConfig config = ZConfigRegistryConfig.fromArgs(
                new String[]{"--z.config.server-addr=arg-host:12888", "--z.config.namespace=arg-ns"}, env);

        assertEquals("arg-host:12888", config.getServerAddr());
        assertEquals("arg-ns", config.getNamespace());
    }

    @Test
    void disabledFlagAndBlankServerAddrAreNotConfigured() {
        Map<String, String> env = new HashMap<String, String>();
        env.put("Z_CONFIG_ENABLED", "false");
        env.put("Z_CONFIG_SERVER_ADDR", "127.0.0.1:12888");
        assertFalse(ZConfigRegistryConfig.fromArgs(new String[0], env).isConfigured());

        ZConfigRegistryConfig blankAddr = ZConfigRegistryConfig.fromArgs(
                new String[]{"--z.config.server-addr=  "}, null);
        assertFalse(blankAddr.isConfigured());
    }

    @Test
    void abnormalValuesFallBackToDefaults() {
        ZConfigRegistryConfig config = ZConfigRegistryConfig.fromArgs(new String[]{
                "--z.config.namespace=",
                "--z.config.service-name=",
                "--z.config.cluster-name=",
                "--z.config.data-id=",
                "--z.config.heartbeat-interval-seconds=abc"
        }, null);
        assertEquals("default", config.getNamespace());
        assertEquals("z-llm-agent-proxy", config.getServiceName());
        assertEquals("DEFAULT", config.getClusterName());
        assertEquals("z-team-register", config.getDataId());
        assertEquals(30L, config.getHeartbeatIntervalSeconds());
    }

    @Test
    void toClientPropertiesCarriesServerAddrAndNamespace() {
        ZConfigRegistryConfig config = new ZConfigRegistryConfig();
        config.setServerAddr("127.0.0.1:12888,127.0.0.1:12889");
        config.setNamespace("dev");
        config.setUsername("u");
        config.setPassword("p");
        Properties properties = config.toClientProperties();

        assertEquals("127.0.0.1:12888,127.0.0.1:12889", properties.getProperty("serverAddr"));
        assertEquals("dev", properties.getProperty("namespace"));
        assertEquals("u", properties.getProperty("username"));
        assertEquals("p", properties.getProperty("password"));
    }
}
