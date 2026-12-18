package com.zifang.z.team.cliagent.config;

import com.zifang.z.config.client.config.ZConfigService;
import com.zifang.z.config.client.naming.ZNamingService;
import com.zifang.z.config.client.naming.listener.ZNamingListener;
import com.zifang.z.config.common.model.ZNamingInstance;
import com.zifang.z.config.starter.properties.ZConfigProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.ObjectProvider;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ZConfigRegistryBootstrapTest {

    @Test
    void skipsGracefullyWhenNamingBeanAbsent() {
        CliAgentProperties properties = new CliAgentProperties();
        EmbeddedProxyBootstrap embeddedProxy = new EmbeddedProxyBootstrap(properties);
        ZConfigRegistryBootstrap bootstrap = new ZConfigRegistryBootstrap(
                properties,
                provider(embeddedProxy),
                provider(null),
                provider(null),
                provider(null));

        bootstrap.run(null);
        bootstrap.destroy();
    }

    @Test
    void registersProxyServiceUsingAutoConfiguredNamingBean() {
        CliAgentProperties properties = new CliAgentProperties();
        properties.setProxyPort(18180);
        properties.getRegistry().setServiceName("starter-proxy");
        properties.getRegistry().setClusterName("blue");
        properties.getRegistry().setHeartbeatIntervalSeconds(3600L);
        EmbeddedProxyBootstrap embeddedProxy = new EmbeddedProxyBootstrap(properties);
        RecordingNaming naming = new RecordingNaming();

        ZConfigProperties zConfigProperties = new ZConfigProperties();
        zConfigProperties.setEnabled(true);
        zConfigProperties.setServerAddr("127.0.0.1:12888");
        zConfigProperties.setNamespace("dev");
        zConfigProperties.getNaming().setIp("10.2.3.4");

        ZConfigRegistryBootstrap bootstrap = new ZConfigRegistryBootstrap(
                properties,
                provider(embeddedProxy),
                provider(naming),
                provider(null),
                provider(zConfigProperties));

        bootstrap.run(null);
        assertTrue(naming.registered.contains("starter-proxy@10.2.3.4:18180#blue"));

        bootstrap.destroy();
        assertTrue(naming.deregistered.contains("starter-proxy@10.2.3.4:18180#blue"));
    }

    @Test
    void registryIpOverridesZConfigNamingIp() {
        CliAgentProperties properties = new CliAgentProperties();
        properties.setProxyPort(18181);
        properties.getRegistry().setServiceName("starter-proxy");
        properties.getRegistry().setIp("10.9.9.9");
        properties.getRegistry().setHeartbeatIntervalSeconds(3600L);
        EmbeddedProxyBootstrap embeddedProxy = new EmbeddedProxyBootstrap(properties);
        RecordingNaming naming = new RecordingNaming();

        ZConfigProperties zConfigProperties = new ZConfigProperties();
        zConfigProperties.getNaming().setIp("10.2.3.4");

        ZConfigRegistryBootstrap bootstrap = new ZConfigRegistryBootstrap(
                properties,
                provider(embeddedProxy),
                provider(naming),
                provider(null),
                provider(zConfigProperties));

        bootstrap.run(null);
        assertTrue(naming.registered.contains("starter-proxy@10.9.9.9:18181#DEFAULT"));
        bootstrap.destroy();
    }

    private static <T> ObjectProvider<T> provider(final T value) {
        return new ObjectProvider<T>() {
            @Override
            public T getObject() throws BeansException {
                return value;
            }

            @Override
            public T getObject(Object... args) throws BeansException {
                return value;
            }

            @Override
            public T getIfAvailable() throws BeansException {
                return value;
            }

            @Override
            public T getIfUnique() throws BeansException {
                return value;
            }
        };
    }

    private static final class RecordingNaming implements ZNamingService {
        final List<String> registered = new ArrayList<String>();
        final List<String> deregistered = new ArrayList<String>();

        @Override
        public void registerInstance(String serviceName, String ip, int port) {
            registered.add(serviceName + "@" + ip + ":" + port + "#DEFAULT");
        }

        @Override
        public void registerInstance(String serviceName, String ip, int port, String clusterName) {
            registered.add(serviceName + "@" + ip + ":" + port + "#" + clusterName);
        }

        @Override
        public void deregisterInstance(String serviceName, String ip, int port) {
            deregistered.add(serviceName + "@" + ip + ":" + port + "#DEFAULT");
        }

        @Override
        public void deregisterInstance(String serviceName, String ip, int port, String clusterName) {
            deregistered.add(serviceName + "@" + ip + ":" + port + "#" + clusterName);
        }

        @Override
        public List<ZNamingInstance> getAllInstances(String serviceName) {
            return new ArrayList<ZNamingInstance>();
        }

        @Override
        public List<ZNamingInstance> selectInstances(String serviceName, boolean healthy) {
            return new ArrayList<ZNamingInstance>();
        }

        @Override
        public List<ZNamingInstance> selectInstances(String serviceName, String clusterName,
                                                     boolean healthy) {
            return new ArrayList<ZNamingInstance>();
        }

        @Override
        public ZNamingInstance selectOneHealthyInstance(String serviceName) {
            return null;
        }

        @Override
        public void addListener(String serviceName, ZNamingListener listener) {
        }

        @Override
        public void removeListener(String serviceName, ZNamingListener listener) {
        }
    }
}
