package com.workbuddy.inbound.gateway;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

public interface MessagePublisher {
    void publish(String eventType, String payload);
}

@Component
@ConditionalOnProperty(name = "app.mq.enabled", havingValue = "false", matchIfMissing = true)
class LoggingMessagePublisher implements MessagePublisher {
    private static final Logger log = LoggerFactory.getLogger(LoggingMessagePublisher.class);
    @Override public void publish(String eventType, String payload) {
        log.info("outbox event published type={} payload={}", eventType, payload);
    }
}

@Component
@ConditionalOnProperty(name = "app.mq.enabled", havingValue = "true")
class KafkaMessagePublisher implements MessagePublisher {
    private final KafkaTemplate<String, String> template;
    private final String topic;
    public KafkaMessagePublisher(KafkaTemplate<String, String> template,
                                 @Value("${app.mq.topic:inbound.trade.outbox}") String topic) {
        this.template = template;
        this.topic = topic;
    }
    @Override public void publish(String eventType, String payload) {
        template.send(topic, eventType, payload);
    }
}
