package com.zifang.z.team.agent.proxy;

import com.zifang.util.core.meta.Result;
import com.zifang.util.json.JsonUtil;
import com.zifang.util.json.model.JsonArray;
import com.zifang.util.json.model.JsonObject;
import com.zifang.z.config.client.config.ZConfigFactory;
import com.zifang.z.config.client.config.ZConfigService;
import com.zifang.z.config.client.naming.ZNamingService;
import com.zifang.z.config.common.model.ZNamingInstance;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * z-config 服务注册 / 心跳 / 发现（基于 naming 能力，替代原 Nacos 配置注册）。
 *
 * <p>注册模型（命名服务 {@link ZNamingService}）：
 * <ul>
 *   <li>代理本身：{@code serviceName}（默认 {@code z-llm-agent-proxy}）→ 每个本机 IP 一条实例；</li>
 *   <li>各 CLI 类型：{@code serviceName + "-" + cliType}（如 {@code z-llm-agent-proxy-claude-code}）
 *       → 仅 available 的 CLI 按 IP 注册。</li>
 * </ul>
 *
 * <p>心跳：z-config naming 无独立心跳接口，采用「周期幂等重注册」保活；若 Spring 侧同时提供
 * {@link ZConfigService}，还会尽力把旧版 {@code z-team-register} 记录快照写入配置中心（失败只记日志）。
 *
 * <p>未提供 {@link ZNamingService}（未启用 z-config）时 {@link #register} 返回 false，不抛异常、不阻断启动。
 */
public class ZConfigRegistryService {

    private static final Logger LOG = Logger.getLogger(ZConfigRegistryService.class.getName());
    private static final long CONFIG_TIMEOUT_MS = 5000L;

    private final ZNamingService namingService;
    private final ZConfigService configService;
    private final ZConfigRegistryConfig config;
    private final Object lock = new Object();

    private volatile boolean registered;
    private volatile int port;
    private volatile long lastHeartbeatTime;
    private volatile List<String> registeredIps = new ArrayList<String>();
    private volatile List<Registration> registeredTargets = new ArrayList<Registration>();
    private volatile List<CliRecord> registeredRecords = new ArrayList<CliRecord>();
    private volatile ScheduledExecutorService heartbeatScheduler;

    public ZConfigRegistryService(ZNamingService namingService, ZConfigService configService,
                                  ZConfigRegistryConfig config) {
        this.namingService = namingService;
        this.configService = configService;
        this.config = config == null ? new ZConfigRegistryConfig() : config;
    }

    /**
     * 按配置创建 z-config naming 客户端；未配置 {@code serverAddr} 时返回 null（调用方跳过注册）。
     */
    public static ZNamingService createNamingService(ZConfigRegistryConfig config) {
        if (config == null || !config.isConfigured()) {
            return null;
        }
        return ZConfigFactory.createNamingService(config.toClientProperties());
    }

    // ======================== 注册 / 注销 ========================

    /**
     * 注册到 z-config naming。
     *
     * @param port     代理 HTTP 端口
     * @param cliInfos 本地发现的 CLI 列表（仅 available 的会注册）
     * @param customIp IP 覆写（逗号分隔），为空时取 config.ip，再为空自动探测本机 IPv4
     * @return 全部目标注册成功返回 true；未配置/无 naming/全部失败返回 false
     */
    public boolean register(int port, List<CliDiscoveryService.DiscoveredCli> cliInfos, String customIp) {
        if (namingService == null) {
            LOG.info("z-config naming service not available, skipping registration");
            return false;
        }
        if (!config.isEnabled()) {
            LOG.info("z-config registry disabled, skipping registration");
            return false;
        }
        if (port <= 0) {
            LOG.warning("Invalid port " + port + ", skipping z-config registration");
            return false;
        }

        List<String> ips = resolveIps(customIp != null && !customIp.trim().isEmpty()
                ? customIp : config.getIp());
        List<CliDiscoveryService.DiscoveredCli> clis = cliInfos == null
                ? Collections.<CliDiscoveryService.DiscoveredCli>emptyList() : cliInfos;
        long now = System.currentTimeMillis();

        List<Registration> targets = new ArrayList<Registration>();
        for (String ip : ips) {
            targets.add(new Registration(config.getServiceName(), ip, port, config.getClusterName()));
        }
        for (CliDiscoveryService.DiscoveredCli cli : clis) {
            if (cli == null || !cli.available || cli.type == null || cli.type.trim().isEmpty()) {
                continue;
            }
            for (String ip : ips) {
                targets.add(new Registration(config.serviceNameForCli(cli.type), ip, port,
                        config.getClusterName()));
            }
        }

        List<CliRecord> records = new ArrayList<CliRecord>();
        for (CliDiscoveryService.DiscoveredCli cli : clis) {
            if (cli == null || !cli.available || cli.type == null || cli.type.trim().isEmpty()) {
                continue;
            }
            for (String ip : ips) {
                records.add(new CliRecord(cli.type, cli.version != null ? cli.version : "unknown",
                        ip, port, now));
            }
        }

        synchronized (lock) {
            stopHeartbeatLocked();
            this.port = port;
            this.registeredIps = new ArrayList<String>(ips);
            this.registeredTargets = new ArrayList<Registration>(targets);
            this.registeredRecords = new ArrayList<CliRecord>(records);
            this.lastHeartbeatTime = now;

            int success = 0;
            int failed = 0;
            for (Registration target : targets) {
                if (doRegister(target)) {
                    success++;
                } else {
                    failed++;
                }
            }

            this.registered = success > 0;
            if (registered) {
                startHeartbeatLocked();
                publishConfigSnapshotLocked(true, now);
            }

            LOG.info("z-config naming registration: serviceName=" + config.getServiceName()
                    + " port=" + port + " ips=" + ips
                    + " targets=" + targets.size() + " records=" + records.size()
                    + " success=" + success + " failed=" + failed);
            return success > 0 && failed == 0;
        }
    }

    /**
     * 从 z-config naming 注销本机全部实例并停止心跳。
     */
    public void deregister() {
        synchronized (lock) {
            stopHeartbeatLocked();
            if (namingService == null || registeredTargets.isEmpty()) {
                registered = false;
                return;
            }
            List<Registration> targets = new ArrayList<Registration>(registeredTargets);
            int removed = 0;
            for (Registration target : targets) {
                if (doDeregister(target)) {
                    removed++;
                }
            }
            publishConfigSnapshotLocked(false, System.currentTimeMillis());
            LOG.info("Deregistered from z-config naming: serviceName=" + config.getServiceName()
                    + " removedIps=" + registeredIps + " removedTargets=" + removed);
            registeredTargets = new ArrayList<Registration>();
            registeredRecords = new ArrayList<CliRecord>();
            registeredIps = new ArrayList<String>();
            registered = false;
        }
    }

    // ======================== 心跳 ========================

    /**
     * 执行一次心跳：对全部已注册实例做幂等重注册，并刷新配置快照时间戳。
     *
     * @return 全部重注册成功返回 true；未注册/无 naming/失败返回 false
     */
    public boolean heartbeatOnce() {
        synchronized (lock) {
            if (!registered || namingService == null || registeredTargets.isEmpty()) {
                return false;
            }
            long now = System.currentTimeMillis();
            int failed = 0;
            for (Registration target : new ArrayList<Registration>(registeredTargets)) {
                if (!doRegister(target)) {
                    failed++;
                }
            }
            for (CliRecord record : registeredRecords) {
                record.lastPingTime = now;
            }
            this.lastHeartbeatTime = now;
            publishConfigSnapshotLocked(true, now);
            if (failed > 0) {
                LOG.warning("z-config heartbeat partial failure: failed=" + failed
                        + " total=" + registeredTargets.size());
                return false;
            }
            LOG.fine("z-config heartbeat refreshed: targets=" + registeredTargets.size()
                    + " time=" + now);
            return true;
        }
    }

    private void startHeartbeatLocked() {
        long interval = config.getHeartbeatIntervalSeconds();
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "z-config-naming-heartbeat");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(this::safeHeartbeat,
                interval, interval, TimeUnit.SECONDS);
        this.heartbeatScheduler = scheduler;
        LOG.info("z-config heartbeat started: interval=" + interval + "s");
    }

    private void safeHeartbeat() {
        try {
            heartbeatOnce();
        } catch (Exception e) {
            LOG.log(Level.WARNING, "z-config heartbeat failed: " + e.getMessage(), e);
        }
    }

    private void stopHeartbeatLocked() {
        ScheduledExecutorService scheduler = this.heartbeatScheduler;
        if (scheduler != null) {
            scheduler.shutdownNow();
            this.heartbeatScheduler = null;
            LOG.info("z-config heartbeat stopped");
        }
    }

    // ======================== 发现 ========================

    /** 查询某服务全部实例。 */
    public List<ZNamingInstance> discover(String serviceName) {
        if (namingService == null || serviceName == null || serviceName.trim().isEmpty()) {
            return new ArrayList<ZNamingInstance>();
        }
        try {
            List<ZNamingInstance> instances = namingService.getAllInstances(serviceName);
            return instances == null ? new ArrayList<ZNamingInstance>() : instances;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "z-config discover failed for " + serviceName + ": " + e.getMessage(), e);
            return new ArrayList<ZNamingInstance>();
        }
    }

    /** 查询某 CLI 类型对应的服务全部实例。 */
    public List<ZNamingInstance> discoverCli(String cliType) {
        return discover(config.serviceNameForCli(cliType));
    }

    /** 查询某服务健康实例。 */
    public List<ZNamingInstance> discoverHealthy(String serviceName) {
        if (namingService == null || serviceName == null || serviceName.trim().isEmpty()) {
            return new ArrayList<ZNamingInstance>();
        }
        try {
            List<ZNamingInstance> instances = namingService.selectInstances(serviceName, true);
            return instances == null ? new ArrayList<ZNamingInstance>() : instances;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "z-config healthy discovery failed for " + serviceName
                    + ": " + e.getMessage(), e);
            return new ArrayList<ZNamingInstance>();
        }
    }

    /** 按集群查询某服务健康实例。 */
    public List<ZNamingInstance> discoverHealthy(String serviceName, String clusterName) {
        if (namingService == null || serviceName == null || serviceName.trim().isEmpty()) {
            return new ArrayList<ZNamingInstance>();
        }
        try {
            List<ZNamingInstance> instances = clusterName == null || clusterName.trim().isEmpty()
                    ? namingService.selectInstances(serviceName, true)
                    : namingService.selectInstances(serviceName, clusterName, true);
            return instances == null ? new ArrayList<ZNamingInstance>() : instances;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "z-config cluster discovery failed for " + serviceName
                    + ": " + e.getMessage(), e);
            return new ArrayList<ZNamingInstance>();
        }
    }

    /** 获取一个健康实例（负载均衡由 z-config 服务端随机选取）。 */
    public ZNamingInstance selectOneHealthy(String serviceName) {
        if (namingService == null || serviceName == null || serviceName.trim().isEmpty()) {
            return null;
        }
        try {
            return namingService.selectOneHealthyInstance(serviceName);
        } catch (Exception e) {
            LOG.log(Level.WARNING, "z-config selectOneHealthy failed for " + serviceName
                    + ": " + e.getMessage(), e);
            return null;
        }
    }

    // ======================== 内部实现 ========================

    private boolean doRegister(Registration target) {
        try {
            if (target.clusterName != null && !target.clusterName.trim().isEmpty()) {
                namingService.registerInstance(target.serviceName, target.ip, target.port, target.clusterName);
            } else {
                namingService.registerInstance(target.serviceName, target.ip, target.port);
            }
            return true;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "z-config register failed: " + target
                    + " reason=" + e.getMessage(), e);
            return false;
        }
    }

    private boolean doDeregister(Registration target) {
        try {
            if (target.clusterName != null && !target.clusterName.trim().isEmpty()) {
                namingService.deregisterInstance(target.serviceName, target.ip, target.port, target.clusterName);
            } else {
                namingService.deregisterInstance(target.serviceName, target.ip, target.port);
            }
            return true;
        } catch (Exception e) {
            LOG.log(Level.WARNING, "z-config deregister failed: " + target
                    + " reason=" + e.getMessage(), e);
            return false;
        }
    }

    /**
     * 尽力把旧版 z-team-register 记录快照发布到 ZConfigService（仅在容器提供该 bean 时）。
     * 失败只记日志，不影响 naming 注册结果。
     */
    private void publishConfigSnapshotLocked(boolean includeOwnRecords, long now) {
        if (configService == null) {
            return;
        }
        try {
            String dataId = config.getDataId();
            String group = config.getGroup();
            JsonObject root = null;
            try {
                Result<String> existingResult = configService.getConfig(group, dataId, CONFIG_TIMEOUT_MS);
                if (existingResult != null && existingResult.isSuccess()
                        && existingResult.getData() != null && !existingResult.getData().trim().isEmpty()) {
                    root = JsonUtil.parseObject(existingResult.getData());
                }
            } catch (Exception parseOrRemote) {
                LOG.fine("z-config existing config unreadable, reinitializing: " + parseOrRemote.getMessage());
            }
            if (root == null) {
                root = new JsonObject();
            }

            JsonArray existingRecords = root.containsKey("records") && root.getJsonArray("records") != null
                    ? root.getJsonArray("records") : null;
            JsonArray filtered = new JsonArray();
            if (existingRecords != null) {
                for (int i = 0; i < existingRecords.size(); i++) {
                    JsonObject r = existingRecords.getJsonObject(i);
                    if (r == null) {
                        continue;
                    }
                    String recordIp = r.containsKey("ip") ? r.getString("ip") : null;
                    if (!registeredIps.contains(recordIp)) {
                        filtered.add(r);
                    }
                }
            }
            if (includeOwnRecords) {
                for (CliRecord record : registeredRecords) {
                    JsonObject item = new JsonObject();
                    item.put("cliType", record.cliType);
                    item.put("cliVersion", record.cliVersion);
                    item.put("ip", record.ip);
                    item.put("port", record.port);
                    item.put("available", true);
                    item.put("lastPingTime", record.lastPingTime);
                    filtered.add(item);
                }
            }
            root.put("records", filtered);
            root.put("refreshTime", now);
            String content = JsonUtil.toJsonPretty(root);
            Result<String> saved = configService.saveConfig(group, dataId, content);
            if (saved == null || !saved.isSuccess()) {
                LOG.warning("z-config config snapshot publish failed: dataId=" + dataId
                        + " message=" + (saved == null ? "null" : saved.getMessage()));
            }
        } catch (Exception e) {
            LOG.log(Level.WARNING, "z-config config snapshot publish failed: " + e.getMessage(), e);
        }
    }

    /**
     * 解析注册 IP：优先 customIp（逗号分隔），否则探测本机非回环 IPv4，兜底 127.0.0.1。
     */
    static List<String> resolveIps(String customIp) {
        Set<String> ips = new LinkedHashSet<String>();
        if (customIp != null && !customIp.trim().isEmpty()) {
            for (String s : customIp.split(",")) {
                String trimmed = s.trim();
                if (!trimmed.isEmpty()) {
                    ips.add(trimmed);
                }
            }
        } else {
            ips.addAll(getLocalIps());
        }
        if (ips.isEmpty()) {
            ips.add("127.0.0.1");
        }
        return new ArrayList<String>(ips);
    }

    private static List<String> getLocalIps() {
        List<String> result = new ArrayList<String>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface nic = interfaces.nextElement();
                if (!nic.isUp() || nic.isLoopback() || nic.isVirtual()) {
                    continue;
                }
                Enumeration<InetAddress> addresses = nic.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress addr = addresses.nextElement();
                    if (!(addr instanceof Inet4Address) || addr.isLoopbackAddress()) {
                        continue;
                    }
                    if (addr.isLinkLocalAddress()) {
                        continue;
                    }
                    result.add(addr.getHostAddress());
                }
            }
            if (result.isEmpty()) {
                result.add(InetAddress.getLocalHost().getHostAddress());
            }
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Failed to detect local IPs, falling back to localhost", e);
            result.add("127.0.0.1");
        }
        return result;
    }

    // ======================== 状态查询（供测试/诊断） ========================

    public boolean isRegistered() {
        return registered;
    }

    public int getPort() {
        return port;
    }

    public long getLastHeartbeatTime() {
        return lastHeartbeatTime;
    }

    public List<String> getRegisteredIps() {
        return Collections.unmodifiableList(new ArrayList<String>(registeredIps));
    }

    public int getRegisteredTargetCount() {
        return registeredTargets.size();
    }

    public ZConfigRegistryConfig getConfig() {
        return config;
    }

    private static final class Registration {
        final String serviceName;
        final String ip;
        final int port;
        final String clusterName;

        Registration(String serviceName, String ip, int port, String clusterName) {
            this.serviceName = serviceName;
            this.ip = ip;
            this.port = port;
            this.clusterName = clusterName;
        }

        @Override
        public String toString() {
            return serviceName + "@" + ip + ":" + port + "#" + clusterName;
        }
    }

    private static final class CliRecord {
        final String cliType;
        final String cliVersion;
        final String ip;
        final int port;
        long lastPingTime;

        CliRecord(String cliType, String cliVersion, String ip, int port, long lastPingTime) {
            this.cliType = cliType;
            this.cliVersion = cliVersion;
            this.ip = ip;
            this.port = port;
            this.lastPingTime = lastPingTime;
        }
    }
}
