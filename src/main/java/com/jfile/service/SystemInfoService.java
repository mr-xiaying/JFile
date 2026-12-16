package com.jfile.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;

/**
 * 局域网发现：枚举本机真实网卡的 IPv4 地址，供前端生成扫码/访问链接。
 * 过滤回环、虚拟网卡（VMware/VirtualBox/Docker/WSL/Tailscale 等）与链路本地地址，
 * 私有网段地址排前面。
 */
@Service
public class SystemInfoService {

    private static final Logger log = LoggerFactory.getLogger(SystemInfoService.class);

    /** 常见虚拟网卡名称关键词（小写匹配）。 */
    private static final List<String> VIRTUAL_NAME_HINTS = List.of(
            "vmware", "virtualbox", "vbox", "docker", "veth", "wsl", "hyper-v",
            "tailscale", "zerotier", "utun", "tun", "tap", "loopback", "pseudo");

    private final ObjectProvider<ServletWebServerApplicationContext> webServerContext;
    private final Environment environment;

    public SystemInfoService(ObjectProvider<ServletWebServerApplicationContext> webServerContext,
                             Environment environment) {
        this.webServerContext = webServerContext;
        this.environment = environment;
    }

    /** 一个可达的局域网地址及其访问 URL。 */
    public record LanAddress(String ip, String interfaceName, String url) {
    }

    public List<LanAddress> lanAddresses() {
        int port = serverPort();
        List<LanAddress> result = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface nic = interfaces.nextElement();
                if (!nic.isUp() || nic.isLoopback() || nic.isVirtual()) {
                    continue;
                }
                String displayName = nic.getDisplayName() == null ? nic.getName() : nic.getDisplayName();
                if (looksVirtual(displayName) || looksVirtual(nic.getName())) {
                    continue;
                }
                Enumeration<InetAddress> addresses = nic.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (!(address instanceof Inet4Address)
                            || address.isLoopbackAddress()
                            || address.isLinkLocalAddress()
                            || address.isMulticastAddress()) {
                        continue;
                    }
                    String ip = address.getHostAddress();
                    result.add(new LanAddress(ip, displayName, "http://" + ip + ":" + port + "/"));
                }
            }
        } catch (SocketException e) {
            log.warn("枚举局域网网卡失败", e);
        }
        // 私有网段（192.168/10/172.16-31）优先，扫码链接最可能走得通
        result.sort(Comparator.comparing((LanAddress a) -> !isPrivateIpv4(a.ip())));
        return result;
    }

    public int serverPort() {
        ServletWebServerApplicationContext context = webServerContext.getIfAvailable();
        if (context != null && context.getWebServer() != null) {
            return context.getWebServer().getPort();
        }
        Integer configured = environment.getProperty("server.port", Integer.class);
        return configured == null ? 8080 : configured;
    }

    public String hostName() {
        try {
            String name = InetAddress.getLocalHost().getHostName();
            return name == null || name.isBlank() ? "JFile 主机" : name;
        } catch (Exception e) {
            return "JFile 主机";
        }
    }

    private boolean looksVirtual(String name) {
        if (name == null) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        for (String hint : VIRTUAL_NAME_HINTS) {
            if (lower.contains(hint)) {
                return true;
            }
        }
        return false;
    }

    private boolean isPrivateIpv4(String ip) {
        String[] parts = ip.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        try {
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            return a == 10
                    || (a == 192 && b == 168)
                    || (a == 172 && b >= 16 && b <= 31);
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
