package com.learninghub.learning.messaging;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jms.support.converter.MappingJackson2MessageConverter;
import org.springframework.jms.support.converter.MessageConverter;
import org.springframework.jms.support.converter.MessageType;

/**
 * Phase 3 (JMS): learning-service messages are sent as JSON text so they are readable in the Artemis
 * console (http://localhost:8161). Spring Boot uses this converter for both the JmsTemplate (sending)
 * and the @JmsListener (receiving). Same set-up as payment-service's PaymentMessaging.
 */
@Configuration
public class LearningMessaging {

    /** Queue a "class marked complete / not complete" message goes to. */
    public static final String LESSON_PROGRESS = "learninghub.learning.lesson-progress";

    @Bean
    MessageConverter jacksonJmsMessageConverter() {
        MappingJackson2MessageConverter converter = new MappingJackson2MessageConverter();
        converter.setTargetType(MessageType.TEXT);
        converter.setTypeIdPropertyName("_type");
        return converter;
    }
}
