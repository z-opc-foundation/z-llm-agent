package com.zifang.z.team.agent.proxy;

import java.util.Map;
import java.util.Properties;

/**
 * z-config 注册中心配置（命名能力，替代原 nacos-client）。
 *
 * <p>配置来源优先级：命令行参数（新 {@code --z.config.*} 优先，兼容旧 {@code --nacos.*}）
 * &gt; 环境变量（{@code Z_CONFIG_*}）&gt; 默认值。
 *
 * <p>默认不启用远端注册：{@link #isConfigured()} 要求 {@code enabled=true} 且
 * {@code serverAddr} 非空。缺少地址时调用方应跳过注册，不阻断进程启动。
 */
public class ZConfigRegistryConfig {

    public static final String DEFAULT_NAMESPACE = "default";
    public static final String DEFAULT_SERVICE_NAME = "z-llm-agent-proxy";
    public static final String DEFAULT_CLUSTER_NAME = "DEFAULT";
    public static final String DEFAULT_DATA_ID = "z-team-register";
    public static final String DEFAULT_GROUP = "DEFAULT_GROUP";
    public static final long DEFAULT_HEARTBEAT_INTERVAL_SECONDS = 30L;

    /** 总开关；默认 true，但 serverAddr 为空时 isConfigured() 仍为 false（按未配置跳过）。 */
    private boolean enabled = true;

    /** z-config server 地址，host:port，支持逗号分隔多地址（与 z-config-client 一致）。 */
    private String serverAddr;

    /** z-config 命名空间。 */
    private String namespace = DEFAULT_NAMESPACE;

    /** 可选鉴权用户名（当前 z-config-client 透传保留）。 */
    private String username;

    /** 可选鉴权密码（当前 z-config-client 透传保留）。 */
    private String password;

    /** 服务名前缀；每个 CLI 注册为 {@code serviceName + "-" + cliType}。 */
    private String serviceName = DEFAULT_SERVICE_NAME;

    /** 注册集群名（默认 DEFAULT）。 */
    private String clusterName = DEFAULT_CLUSTER_NAME;

    /** 兼容旧 Nacos 配置 dataId：存在 ZConfigService 时用于尽力发布记录快照。 */
    private String dataId = DEFAULT_DATA_ID;

    /** 配置分组（默认 DEFAULT_GROUP）。 */
    private String group = DEFAULT_GROUP;

    /** 本机注册 IP 覆写，多个用逗号分隔；为空时自动探测本机非回环 IPv4。 */
    private String ip;

    /** 心跳间隔（秒）；心跳对 z-config naming 表现为幂等重注册 + 配置快照刷新。 */
    private long heartbeatIntervalSeconds = DEFAULT_HEARTBEAT_INTERVAL_SECONDS;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getServerAddr() {
        return serverAddr;
    }

    public void setServerAddr(String serverAddr) {
        this.serverAddr = serverAddr == null ? null : serverAddr.trim();
    }

    public String getNamespace() {
        return namespace;
    }

    public void setNamespace(String namespace) {
        String trimmed = namespace == null ? "" : namespace.trim();
        this.namespace = trimmed.isEmpty() ? DEFAULT_NAMESPACE : trimmed;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getServiceName() {
        return serviceName;
    }

    public void setServiceName(String serviceName) {
        String trimmed = serviceName == null ? "" : serviceName.trim();
        this.serviceName = trimmed.isEmpty() ? DEFAULT_SERVICE_NAME : trimmed;
    }

    public String getClusterName() {
        return clusterName;
    }

    public void setClusterName(String clusterName) {
        String trimmed = clusterName == null ? "" : clusterName.trim();
        this.clusterName = trimmed.isEmpty() ? DEFAULT_CLUSTER_NAME : trimmed;
    }

    public String getDataId() {
        return dataId;
    }

    public void setDataId(String dataId) {
        String trimmed = dataId == null ? "" : dataId.trim();
        this.dataId = trimmed.isEmpty() ? DEFAULT_DATA_ID : trimmed;
    }

    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        String trimmed = group == null ? "" : group.trim();
        this.group = trimmed.isEmpty() ? DEFAULT_GROUP : trimmed;
    }

    public String getIp() {
        return ip;
    }

    public void setIp(String ip) {
        this.ip = ip == null ? null : ip.trim();
    }

    public long getHeartbeatIntervalSeconds() {
        return heartbeatIntervalSeconds;
    }

    public void setHeartbeatIntervalSeconds(long heartbeatIntervalSeconds) {
        this.heartbeatIntervalSeconds = heartbeatIntervalSeconds > 0
                ? heartbeatIntervalSeconds : DEFAULT_HEARTBEAT_INTERVAL_SECONDS;
    }

    /**
     * 是否已配置到足以创建 z-config 客户端：enabled=true 且 serverAddr 非空。
     */
    public boolean isConfigured() {
        return enabled && serverAddr != null && !serverAddr.trim().isEmpty();
    }

    /**
     * 转为 z-config-client 需要的 Properties（serverAddr / namespace 必填）。
     */
    public Properties toClientProperties() {
        Properties properties = new Properties();
        if (serverAddr != null && !serverAddr.trim().isEmpty()) {
            properties.setProperty("serverAddr", serverAddr.trim());
        }
        properties.setProperty("namespace", getNamespace());
        if (username != null && !username.trim().isEmpty()) {
            properties.setProperty("username", username);
        }
        if (password != null && !password.isEmpty()) {
            properties.setProperty("password", password);
        }
        return properties;
    }

    /**
     * 计算某个 CLI 类型对应的 z-config 服务名。
     */
    public String serviceNameForCli(String cliType) {
        if (cliType == null || cliType.trim().isEmpty()) {
            return getServiceName();
        }
        return getServiceName() + "-" + cliType.trim();
    }

    /**
     * 从命令行参数 + 环境变量构建配置。
     *
     * <p>新参数（优先）：
     * <ul>
     *   <li>{@code --z.config.enabled=true|false}</li>
     *   <li>{@code --z.config.server-addr=host:port}</li>
     *   <li>{@code --z.config.namespace=default}</li>
     *   <li>{@code --z.config.username=...} / {@code --z.config.password=...}</li>
     *   <li>{@code --z.config.service-name=z-llm-agent-proxy}</li>
     *   <li>{@code --z.config.cluster-name=DEFAULT}</li>
     *   <li>{@code --z.config.data-id=z-team-register}</li>
     *   <li>{@code --z.config.ip=10.0.0.1}（多个逗号分隔）</li>
     *   <li>{@code --z.config.heartbeat-interval-seconds=30}</li>
     * </ul>
     *
     * <p>兼容旧参数：{@code --nacos.addr} / {@code --nacos.namespace} /
     * {@code --nacos.data.id} / {@code --nacos.ip}（仅在对应新参数未提供时生效）。
     * 环境变量支持 {@code Z_CONFIG_ENABLED} / {@code Z_CONFIG_SERVER_ADDR} /
     * {@code Z_CONFIG_NAMESPACE} / {@code Z_CONFIG_USERNAME} / {@code Z_CONFIG_PASSWORD} /
     * {@code Z_CONFIG_SERVICE_NAME} / {@code Z_CONFIG_CLUSTER_NAME} / {@code Z_CONFIG_DATA_ID} /
     * {@code Z_CONFIG_IP} / {@code Z_CONFIG_HEARTBEAT_INTERVAL_SECONDS}。
     */
    public static ZConfigRegistryConfig fromArgs(String[] args, Map<String, String> env) {
        String[] safeArgs = args == null ? new String[0] : args;
        Map<String, String> safeEnv = env == null ? java.util.Collections.<String, String>emptyMap() : env;
        ZConfigRegistryConfig config = new ZConfigRegistryConfig();

        String enabled = firstNonBlank(
                arg(safeArgs, "--z.config.enabled"),
                safeEnv.get("Z_CONFIG_ENABLED"));
        if (enabled != null) {
            config.setEnabled(Boolean.parseBoolean(enabled.trim()));
        }

        String serverAddr = firstNonBlank(
                arg(safeArgs, "--z.config.server-addr"),
                arg(safeArgs, "--nacos.addr"),
                safeEnv.get("Z_CONFIG_SERVER_ADDR"));
        if (serverAddr != null) {
            config.setServerAddr(serverAddr);
        }

        String namespace = firstNonBlank(
                arg(safeArgs, "--z.config.namespace"),
                arg(safeArgs, "--nacos.namespace"),
                safeEnv.get("Z_CONFIG_NAMESPACE"));
        if (namespace != null) {
            config.setNamespace(namespace);
        }

        String username = firstNonBlank(
                arg(safeArgs, "--z.config.username"),
                safeEnv.get("Z_CONFIG_USERNAME"));
        if (username != null) {
            config.setUsername(username);
        }

        String password = firstNonBlank(
                arg(safeArgs, "--z.config.password"),
                safeEnv.get("Z_CONFIG_PASSWORD"));
        if (password != null) {
            config.setPassword(password);
        }

        String serviceName = firstNonBlank(
                arg(safeArgs, "--z.config.service-name"),
                safeEnv.get("Z_CONFIG_SERVICE_NAME"));
        if (serviceName != null) {
            config.setServiceName(serviceName);
        }

        String clusterName = firstNonBlank(
                arg(safeArgs, "--z.config.cluster-name"),
                safeEnv.get("Z_CONFIG_CLUSTER_NAME"));
        if (clusterName != null) {
            config.setClusterName(clusterName);
        }

        String dataId = firstNonBlank(
                arg(safeArgs, "--z.config.data-id"),
                arg(safeArgs, "--nacos.data.id"),
                safeEnv.get("Z_CONFIG_DATA_ID"));
        if (dataId != null) {
            config.setDataId(dataId);
        }

        String ip = firstNonBlank(
                arg(safeArgs, "--z.config.ip"),
                arg(safeArgs, "--nacos.ip"),
                safeEnv.get("Z_CONFIG_IP"));
        if (ip != null) {
            config.setIp(ip);
        }

        String heartbeat = firstNonBlank(
                arg(safeArgs, "--z.config.heartbeat-interval-seconds"),
                safeEnv.get("Z_CONFIG_HEARTBEAT_INTERVAL_SECONDS"));
        if (heartbeat != null) {
            try {
                config.setHeartbeatIntervalSeconds(Long.parseLong(heartbeat.trim()));
            } catch (NumberFormatException ignored) {
                // 非法值使用默认间隔
            }
        }
        return config;
    }

    private static String arg(String[] args, String key) {
        for (int i = 0; i < args.length; i++) {
            String current = args[i];
            if (current == null) {
                continue;
            }
            if (current.startsWith(key + "=")) {
                return current.substring(key.length() + 1);
            }
            if (current.equals(key) && i + 1 < args.length) {
                return args[i + 1];
            }
        }
        return null;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value;
            }
        }
        return null;
    }
}
