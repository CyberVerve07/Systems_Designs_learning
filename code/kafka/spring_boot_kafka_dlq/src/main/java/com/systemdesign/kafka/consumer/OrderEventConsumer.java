package com.systemdesign.kafka.consumer;

import com.systemdesign.kafka.config.KafkaTopicConfig;
import com.systemdesign.kafka.model.OrderEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.retrytopic.TopicSuffixingStrategy;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Service;

@Service
public class OrderEventConsumer {

    private static final Logger log = LoggerFactory.getLogger(OrderEventConsumer.class);

    /**
     * Non-blocking exponential retry via Spring Kafka @RetryableTopic.
     * Failed messages move to orders.events-retry-0, retry-1, and finally orders.events-dlt.
     */
    @RetryableTopic(
            attempts = "3",
            backoff = @Backoff(delay = 1000, multiplier = 2.0),
            topicSuffixingStrategy = TopicSuffixingStrategy.SUFFIX_WITH_INDEX_VALUE
    )
    @KafkaListener(topics = KafkaTopicConfig.ORDERS_TOPIC, groupId = "order-processing-group")
    public void consume(OrderEvent event,
                        @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
                        @Header(KafkaHeaders.OFFSET) long offset,
                        Acknowledgment ack) {
        log.info("Consuming orderId={} from partition={}, offset={}", event.orderId(), partition, offset);

        if (event.simulatePoisonPill()) {
            throw new IllegalStateException("Simulated poison pill failure for orderId=" + event.orderId());
        }

        // Manual offset commit ONLY after business processing succeeds
        ack.acknowledge();
        log.info("Committed offset={} for orderId={}", offset, event.orderId());
    }

    @DltHandler
    public void handleDeadLetter(OrderEvent event,
                                 @Header(KafkaHeaders.RECEIVED_TOPIC) String dltTopic,
                                 @Header(KafkaHeaders.EXCEPTION_MESSAGE) String errorMessage,
                                 Acknowledgment ack) {
        log.error("DLT Alert! topic={}, orderId={}, reason={}", dltTopic, event.orderId(), errorMessage);
        // Persist to failed_events DB table / alert SRE, then acknowledge DLT offset
        ack.acknowledge();
    }
}
