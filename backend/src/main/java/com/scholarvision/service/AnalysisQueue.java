package com.scholarvision.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.UUID;
import org.apache.rocketmq.client.consumer.DefaultMQPushConsumer;
import org.apache.rocketmq.client.consumer.listener.ConsumeConcurrentlyStatus;
import org.apache.rocketmq.client.consumer.listener.MessageListenerConcurrently;
import org.apache.rocketmq.client.exception.MQClientException;
import org.apache.rocketmq.client.producer.DefaultMQProducer;
import org.apache.rocketmq.common.consumer.ConsumeFromWhere;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class AnalysisQueue {
    private static final Logger LOG = LoggerFactory.getLogger(AnalysisQueue.class);
    @Value("${scholarvision.mq.nameserver:127.0.0.1:19876}") private String address;

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    DefaultMQProducer producer() {
        var producer = new DefaultMQProducer("analysis-producer");
        producer.setNamesrvAddr(address);
        producer.setInstanceName(UUID.randomUUID().toString());
        producer.setVipChannelEnabled(false);
        producer.setRetryTimesWhenSendFailed(0);
        return producer;
    }

    @Bean(initMethod = "start", destroyMethod = "shutdown")
    @ConditionalOnProperty(name = "scholarvision.mq.consume", havingValue = "true", matchIfMissing = true)
    DefaultMQPushConsumer consumer(AnalysisTaskService tasks, ObjectMapper json,
            @Value("${scholarvision.mq.topic:analysis-task}") String topic,
            @Value("${scholarvision.mq.group:analysis-worker}") String group) throws MQClientException {
        var consumer = new DefaultMQPushConsumer(group);
        consumer.setNamesrvAddr(address);
        consumer.setInstanceName(UUID.randomUUID().toString());
        consumer.setVipChannelEnabled(false);
        consumer.setConsumeFromWhere(ConsumeFromWhere.CONSUME_FROM_FIRST_OFFSET);
        consumer.setConsumeThreadMin(2);
        consumer.setConsumeThreadMax(2);
        consumer.setConsumeMessageBatchMaxSize(1);
        consumer.subscribe(topic, "*");
        consumer.registerMessageListener((MessageListenerConcurrently) (messages, context) -> {
            var message = messages.getFirst();
            try {
                var task = json.readValue(message.getBody(), AnalysisMessage.class);
                boolean done = tasks.consume(task);
                LOG.info("分析任务 {} 消息 {} 确认成功={}", task.taskId(), message.getMsgId(), done);
                if (done) return ConsumeConcurrentlyStatus.CONSUME_SUCCESS;
            } catch (IOException | RuntimeException ex) {
                LOG.warn("分析消息 {} 处理失败", message.getMsgId(), ex);
            }
            return ConsumeConcurrentlyStatus.RECONSUME_LATER;
        });
        return consumer;
    }
}
