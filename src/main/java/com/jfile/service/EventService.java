package com.jfile.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * SSE 实时事件推送：新文件、文件删除、剪贴板消息、设备配对等。
 * 选 SSE 而非 WebSocket 的原因：单向推送足够、走普通 HTTP、
 * 浏览器 EventSource 自带断线重连，局域网场景最稳妥。
 */
@Service
public class EventService {

    private static final Logger log = LoggerFactory.getLogger(EventService.class);
    private static final long EMITTER_TIMEOUT_MS = 30 * 60 * 1000L;

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    /** 连接归属的设备（主机/访客为 null），踢下线时据此断开对应 SSE。 */
    private final Map<SseEmitter, String> emitterDevices = new ConcurrentHashMap<>();

    /** 注册一个 SSE 连接并立即发一条 connected 事件确认链路。 */
    public SseEmitter register() {
        return register(null);
    }

    public SseEmitter register(String deviceId) {
        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        emitters.add(emitter);
        if (deviceId != null) {
            emitterDevices.put(emitter, deviceId);
        }
        emitter.onCompletion(() -> remove(emitter));
        emitter.onTimeout(() -> remove(emitter));
        emitter.onError(e -> remove(emitter));
        try {
            emitter.send(SseEmitter.event().name("connected").data("ok"));
        } catch (IOException e) {
            remove(emitter);
            emitter.completeWithError(e);
        }
        return emitter;
    }

    private void remove(SseEmitter emitter) {
        emitters.remove(emitter);
        emitterDevices.remove(emitter);
    }

    /** 踢下线 / 忘记设备时断开该设备的 SSE，免得它继续收到实时事件。 */
    public void closeDevice(String deviceId) {
        if (deviceId == null) {
            return;
        }
        for (Map.Entry<SseEmitter, String> entry : emitterDevices.entrySet()) {
            if (deviceId.equals(entry.getValue())) {
                remove(entry.getKey());
                try {
                    entry.getKey().complete();
                } catch (RuntimeException ignored) {
                    // 连接已断开，忽略
                }
            }
        }
    }

    /** 向全部在线设备广播事件；发送失败的连接直接摘除。 */
    public void publish(String eventName, Object data) {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name(eventName).data(data));
            } catch (IOException | IllegalStateException e) {
                remove(emitter);
                try {
                    emitter.complete();
                } catch (RuntimeException ignored) {
                    // 连接已断开，忽略
                }
            }
        }
    }

    /** 周期性心跳注释，防止中间设备把空闲连接掐掉。由 SchedulingConfig 定时调用。 */
    public void heartbeat() {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().comment("ping"));
            } catch (IOException | IllegalStateException e) {
                remove(emitter);
            }
        }
    }

    public int onlineCount() {
        return emitters.size();
    }
}
