package com.learninghub.learning.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.stereotype.Component;

/**
 * Phase 3 (JMS) producer. LessonPlanController calls this after a teacher's change has been saved.
 * If the broker is down the change still succeeds (it is already in learningdb) and the problem is
 * logged, so the PUT never fails because of messaging.
 */
@Component
public class LessonEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(LessonEventPublisher.class);

    private final JmsTemplate jms;

    public LessonEventPublisher(JmsTemplate jms) {
        this.jms = jms;
    }

    public void publish(LessonProgressEvent event) {
        try {
            jms.convertAndSend(LearningMessaging.LESSON_PROGRESS, event);
            log.info("JMS sent to {}: {} class #{} ({}) marked {} by {}", LearningMessaging.LESSON_PROGRESS,
                    event.courseId(), event.classNumber(), event.classDate(),
                    event.completed() ? "complete" : "not complete", event.teacher());
        } catch (RuntimeException e) {
            log.warn("JMS send to {} failed for item {}: {}", LearningMessaging.LESSON_PROGRESS,
                    event.itemId(), e.getMessage());
        }
    }
}
