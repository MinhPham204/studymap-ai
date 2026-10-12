package com.techmap.aiservice.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
public class JobSseEmitterRegistry {

    private final Map<String, SseEmitter> emitters = new ConcurrentHashMap<>();
    private final Map<String, MessageListener> listeners = new ConcurrentHashMap<>();
    private final RedisMessageListenerContainer listenerContainer;

    public JobSseEmitterRegistry(RedisMessageListenerContainer listenerContainer) {
        this.listenerContainer = listenerContainer;
    }

    public void register(String jobId, SseEmitter emitter, MessageListener listener) {
        emitters.put(jobId, emitter);
        listeners.put(jobId, listener);
        listenerContainer.addMessageListener(listener,
                new PatternTopic("job-progress:" + jobId));
        log.debug("Registered SSE emitter for job={}", jobId);
    }

    public void unregister(String jobId) {
        MessageListener listener = listeners.remove(jobId);
        if (listener != null) {
            listenerContainer.removeMessageListener(listener);
        }
        emitters.remove(jobId);
        log.debug("Unregistered SSE emitter for job={}", jobId);
    }

    public SseEmitter get(String jobId) {
        return emitters.get(jobId);
    }
}
