package com.zifang.z.team.agent.proxy;

import com.zifang.util.core.meta.Result;
import com.zifang.util.json.JsonUtil;
import com.zifang.util.json.model.JsonArray;
import com.zifang.util.json.model.JsonObject;
import com.zifang.z.config.client.config.ZConfigService;
import com.zifang.z.config.client.config.listener.ZConfigListener;
import com.zifang.z.config.client.naming.ZNamingService;
import com.zifang.z.config.client.naming.listener.ZNamingListener;
import com.zifang.z.config.common.model.PollResponse;
import com.zifang.z.config.common.model.ZNamingInstance;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZConfigRegistryServiceTest {

    @Test
    void registerRegistersBaseAndPerCliInstancesAndPublishesSnapshot() {
        ZConfigRegistryConfig config = configured("z-test-proxy", "DEFAULT", 3600L);
        FakeNaming naming = new FakeNaming();
        FakeConfig configClient = new FakeConfig();
        ZConfigRegistryService service = new ZConfigRegistryService(naming, configClient, config);

        List<CliDiscoveryService.DiscoveredCli> clis = Arrays.asList(
                cli("claude-code", "2.1.0", true),
                cli("hermes", "0.9.0", false));

        assertTrue(service.register(19098, clis, "10.0.0.1"));
        assertTrue(service.isRegistered());
        assertEquals(19098, service.getPort());
        assertEquals(2, service.getRegisteredTargetCount());
        assertEquals(Collections.singletonList("10.0.0.1"), service.getRegisteredIps());

        assertTrue(naming.has("z-test-proxy", "10.0.0.1", 19098, "DEFAULT"));
        assertTrue(naming.has("z-test-proxy-claude-code", "10.0.0.1", 19098, "DEFAULT"));
        assertFalse(naming.has("z-test-proxy-hermes", "10.0.0.1", 19098, "DEFAULT"));

        assertNotNull(configClient.lastSaved());
        JsonObject snapshot = JsonUtil.parseObject(configClient.lastSaved());
        JsonArray records = snapshot.getJsonArray("records");
        assertEquals(1, records.size());
        JsonObject record = records.getJsonObject(0);
        assertEquals("claude-code", record.getString("cliType"));
        assertEquals("2.1.0", record.getString("cliVersion"));
        assertEquals("10.0.0.1", record.getString("ip"));
        assertEquals(Long.valueOf(19098L), record.getLong("port"));
        assertEquals(Boolean.TRUE, record.getBoolean("available"));
        assertNotNull(record.getLong("lastPingTime"));
        assertNotNull(snapshot.getLong("refreshTime"));

        // 注销：naming 实例清空，配置快照移除本机记录
        service.deregister();
        assertFalse(service.isRegistered());
        assertEquals(0, naming.instanceCount());
        assertEquals(0, service.getRegisteredTargetCount());
        JsonObject afterDeregister = JsonUtil.parseObject(configClient.lastSaved());
        assertEquals(0, afterDeregister.getJsonArray("records").size());
    }

    @Test
    void heartbeatReRegistersInstancesAndRefreshesSnapshot() {
        ZConfigRegistryConfig config = configured("z-hb-proxy", "DEFAULT", 3600L);
        FakeNaming naming = new FakeNaming();
        FakeConfig configClient = new FakeConfig();
        ZConfigRegistryService service = new ZConfigRegistryService(naming, configClient, config);
        List<CliDiscoveryService.DiscoveredCli> clis =
                Collections.singletonList(cli("claude-code", "1.0", true));

        assertTrue(service.register(18080, clis, "10.0.0.2"));
        int registerCallsAfterRegister = naming.registerCalls.size();
        long firstHeartbeat = service.getLastHeartbeatTime();
        long firstPingTime = JsonUtil.parseObject(configClient.lastSaved())
                .getJsonArray("records").getJsonObject(0).getLong("lastPingTime");

        assertTrue(service.heartbeatOnce());
        assertEquals(registerCallsAfterRegister + service.getRegisteredTargetCount(),
                naming.registerCalls.size());
        assertTrue(service.getLastHeartbeatTime() >= firstHeartbeat);
        long secondPingTime = JsonUtil.parseObject(configClient.lastSaved())
                .getJsonArray("records").getJsonObject(0).getLong("lastPingTime");
        assertTrue(secondPingTime >= firstPingTime);
        assertEquals(2, service.getRegisteredTargetCount());
        service.deregister();
    }

    @Test
    void heartbeatBeforeRegisterReturnsFalse() {
        FakeNaming naming = new FakeNaming();
        ZConfigRegistryService service = new ZConfigRegistryService(naming, null,
                configured("z-proxy", "DEFAULT", 3600L));
        assertFalse(service.heartbeatOnce());
        assertEquals(0, naming.registerCalls.size());
    }

    @Test
    void discoveryDelegatesToNamingAndFiltersByCluster() {
        FakeNaming naming = new FakeNaming();
        ZConfigRegistryService service = new ZConfigRegistryService(naming, null,
                configured("z-disc-proxy", "blue", 3600L));
        List<CliDiscoveryService.DiscoveredCli> clis =
                Collections.singletonList(cli("claude-code", "1.0", true));

        assertTrue(service.register(18081, clis, "10.0.0.3"));
        List<ZNamingInstance> all = service.discoverCli("claude-code");
        assertEquals(1, all.size());
        assertEquals("10.0.0.3", all.get(0).getIp());
        assertEquals(Integer.valueOf(18081), all.get(0).getPort());

        List<ZNamingInstance> healthy = service.discoverHealthy("z-disc-proxy-claude-code", "blue");
        assertEquals(1, healthy.size());
        assertEquals(1, service.discoverHealthy("z-disc-proxy-claude-code").size());
        assertEquals(1, service.discover("z-disc-proxy-claude-code").size());
        assertNotNull(service.selectOneHealthy("z-disc-proxy-claude-code"));
        assertTrue(service.discoverHealthy("z-disc-proxy-claude-code", "green").isEmpty());
        assertTrue(service.discover("missing-service").isEmpty());
        assertNull(service.selectOneHealthy("missing-service"));
        service.deregister();
    }

    @Test
    void missingNamingServiceSkipsGracefully() {
        ZConfigRegistryService service = new ZConfigRegistryService(null, null, new ZConfigRegistryConfig());
        assertFalse(service.register(18082,
                Collections.singletonList(cli("claude-code", "1.0", true)), "10.0.0.4"));
        assertFalse(service.heartbeatOnce());
        assertTrue(service.discover("any").isEmpty());
        assertTrue(service.discoverHealthy("any").isEmpty());
        assertNull(service.selectOneHealthy("any"));
        service.deregister();
    }

    @Test
    void unconfiguredConfigDoesNotCreateNamingClient() {
        ZConfigRegistryConfig config = new ZConfigRegistryConfig();
        assertFalse(config.isConfigured());
        assertNull(ZConfigRegistryService.createNamingService(config));
        assertNull(ZConfigRegistryService.createNamingService(null));
    }

    @Test
    void configuredConfigCreatesNamingClient() {
        ZConfigRegistryConfig config = new ZConfigRegistryConfig();
        config.setServerAddr("127.0.0.1:12888");
        config.setNamespace("dev");
        assertTrue(config.isConfigured());
        ZNamingService namingService = ZConfigRegistryService.createNamingService(config);
        assertNotNull(namingService);
        assertTrue(namingService instanceof com.zifang.z.config.client.naming.ZNamingServiceImpl);
    }

    @Test
    void namingFailureDoesNotThrowAndReturnsFalse() {
        FakeNaming naming = new FakeNaming();
        naming.failRegistrations = true;
        ZConfigRegistryService service = new ZConfigRegistryService(naming, null,
                configured("z-fail-proxy", "DEFAULT", 3600L));
        boolean result = service.register(18083,
                Collections.singletonList(cli("claude-code", "1.0", true)), "10.0.0.5");
        assertFalse(result);
        assertFalse(service.isRegistered());
        service.deregister();
    }

    @Test
    void configSnapshotFailureDoesNotBlockNamingRegistration() {
        FakeNaming naming = new FakeNaming();
        FakeConfig configClient = new FakeConfig();
        configClient.failSave = true;
        ZConfigRegistryService service = new ZConfigRegistryService(naming, configClient,
                configured("z-cfg-fail-proxy", "DEFAULT", 3600L));

        assertTrue(service.register(18084,
                Collections.singletonList(cli("claude-code", "1.0", true)), "10.0.0.6"));
        assertTrue(service.isRegistered());
        assertTrue(naming.has("z-cfg-fail-proxy", "10.0.0.6", 18084, "DEFAULT"));
        assertEquals(1, configClient.saveCalls);
        service.deregister();
    }

    @Test
    void customMultipleIpsRegisterEachTarget() {
        FakeNaming naming = new FakeNaming();
        ZConfigRegistryService service = new ZConfigRegistryService(naming, null,
                configured("z-multi-proxy", "DEFAULT", 3600L));

        assertTrue(service.register(18085,
                Collections.singletonList(cli("qoder", "1.0", true)), "10.0.0.7, 10.0.0.8"));
        assertEquals(2, service.getRegisteredIps().size());
        assertEquals(4, service.getRegisteredTargetCount());
        assertTrue(naming.has("z-multi-proxy", "10.0.0.7", 18085, "DEFAULT"));
        assertTrue(naming.has("z-multi-proxy-qoder", "10.0.0.8", 18085, "DEFAULT"));
        service.deregister();
        assertEquals(0, naming.instanceCount());
    }

    @Test
    void resolveIpsUsesCustomListOrFallsBackToLocal() {
        assertEquals(Arrays.asList("10.0.0.1", "10.0.0.2"),
                ZConfigRegistryService.resolveIps("10.0.0.1, 10.0.0.2"));
        List<String> local = ZConfigRegistryService.resolveIps(null);
        assertFalse(local.isEmpty());
        assertFalse(ZConfigRegistryService.resolveIps(" ").isEmpty());
    }

    private static ZConfigRegistryConfig configured(String serviceName, String cluster, long interval) {
        ZConfigRegistryConfig config = new ZConfigRegistryConfig();
        config.setServerAddr("127.0.0.1:12888");
        config.setNamespace("test");
        config.setServiceName(serviceName);
        config.setClusterName(cluster);
        config.setHeartbeatIntervalSeconds(interval);
        return config;
    }

    private static CliDiscoveryService.DiscoveredCli cli(String type, String version, boolean available) {
        CliDiscoveryService.DiscoveredCli cli = new CliDiscoveryService.DiscoveredCli();
        cli.type = type;
        cli.command = type;
        cli.resolvedPath = available ? "/usr/local/bin/" + type : null;
        cli.available = available;
        cli.version = version;
        return cli;
    }

    /** 内存命名服务替身：记录注册/注销并支持查询。 */
    private static final class FakeNaming implements ZNamingService {
        final Map<String, Map<String, String>> registry = new LinkedHashMap<String, Map<String, String>>();
        final List<String> registerCalls = new CopyOnWriteArrayList<String>();
        final List<String> deregisterCalls = new CopyOnWriteArrayList<String>();
        boolean failRegistrations;

        private void add(String serviceName, String ip, int port, String clusterName) {
            if (failRegistrations) {
                throw new RuntimeException("mock register failure");
            }
            Map<String, String> keyed = registry.get(serviceName);
            if (keyed == null) {
                keyed = new LinkedHashMap<String, String>();
                registry.put(serviceName, keyed);
            }
            keyed.put(ip + ":" + port, clusterName);
            registerCalls.add(serviceName + "@" + ip + ":" + port + "#" + clusterName);
        }

        boolean has(String serviceName, String ip, int port, String clusterName) {
            Map<String, String> keyed = registry.get(serviceName);
            if (keyed == null) {
                return false;
            }
            return clusterName == null
                    ? keyed.containsKey(ip + ":" + port)
                    : clusterName.equals(keyed.get(ip + ":" + port));
        }

        int instanceCount() {
            int count = 0;
            for (Map<String, String> keyed : registry.values()) {
                count += keyed.size();
            }
            return count;
        }

        private List<ZNamingInstance> instances(String serviceName, String clusterFilter) {
            List<ZNamingInstance> out = new ArrayList<ZNamingInstance>();
            Map<String, String> keyed = registry.get(serviceName);
            if (keyed == null) {
                return out;
            }
            for (Map.Entry<String, String> entry : keyed.entrySet()) {
                String cluster = entry.getValue();
                if (clusterFilter != null && !clusterFilter.equals(cluster)) {
                    continue;
                }
                String[] parts = entry.getKey().split(":");
                ZNamingInstance instance = new ZNamingInstance();
                instance.setServiceName(serviceName);
                instance.setIp(parts[0]);
                instance.setPort(Integer.valueOf(parts[1]));
                instance.setClusterName(cluster);
                instance.setHealthy(true);
                out.add(instance);
            }
            return out;
        }

        @Override
        public void registerInstance(String serviceName, String ip, int port) {
            add(serviceName, ip, port, "DEFAULT");
        }

        @Override
        public void registerInstance(String serviceName, String ip, int port, String clusterName) {
            add(serviceName, ip, port, clusterName);
        }

        @Override
        public void deregisterInstance(String serviceName, String ip, int port) {
            deregisterInstance(serviceName, ip, port, "DEFAULT");
        }

        @Override
        public void deregisterInstance(String serviceName, String ip, int port, String clusterName) {
            deregisterCalls.add(serviceName + "@" + ip + ":" + port + "#" + clusterName);
            Map<String, String> keyed = registry.get(serviceName);
            if (keyed != null) {
                keyed.remove(ip + ":" + port);
            }
        }

        @Override
        public List<ZNamingInstance> getAllInstances(String serviceName) {
            return instances(serviceName, null);
        }

        @Override
        public List<ZNamingInstance> selectInstances(String serviceName, boolean healthy) {
            return instances(serviceName, null);
        }

        @Override
        public List<ZNamingInstance> selectInstances(String serviceName, String clusterName,
                                                     boolean healthy) {
            return instances(serviceName, clusterName);
        }

        @Override
        public ZNamingInstance selectOneHealthyInstance(String serviceName) {
            List<ZNamingInstance> list = instances(serviceName, null);
            return list.isEmpty() ? null : list.get(0);
        }

        @Override
        public void addListener(String serviceName, ZNamingListener listener) {
        }

        @Override
        public void removeListener(String serviceName, ZNamingListener listener) {
        }
    }

    /** 内存配置服务替身：保存快照并可选模拟失败。 */
    private static final class FakeConfig implements ZConfigService {
        final Map<String, String> store = new LinkedHashMap<String, String>();
        final List<String> savedContents = new CopyOnWriteArrayList<String>();
        int saveCalls;
        boolean failSave;

        String lastSaved() {
            return savedContents.isEmpty() ? null : savedContents.get(savedContents.size() - 1);
        }

        @Override
        public void handleServerResponse(PollResponse response) {
        }

        @Override
        public void rebuildListenerManager() {
        }

        @Override
        public void addListener(String dataId, String group, ZConfigListener listener) {
        }

        @Override
        public Result<String> getConfig(String group, String dataId, long timeout) {
            String key = group + "/" + dataId;
            String value = store.get(key);
            return value == null ? Result.<String>fail("not found") : Result.success(value);
        }

        @Override
        public Result<String> saveConfig(String group, String dataId, String content) {
            saveCalls++;
            if (failSave) {
                return Result.fail("mock save failure");
            }
            store.put(group + "/" + dataId, content);
            savedContents.add(content);
            return Result.success("ok");
        }
    }
}
