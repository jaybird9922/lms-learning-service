package com.learninghub.learning.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

/**
 * Phase 3 (JMS) consumer. Takes each lesson-progress message off the queue on the listener thread,
 * separately from the teacher's HTTP request, and acknowledges it: the enrolled students' Learning
 * page already shows the change (it reads learningdb), and this is where a notification to them
 * (email, push) would be sent. As agreed for the team, no real notification is sent: the consumer
 * logs the acknowledgement.
 */
@Component
public class LessonProgressListener {

    private static final Logger log = LoggerFactory.getLogger(LessonProgressListener.class);

    @JmsListener(destination = LearningMessaging.LESSON_PROGRESS)
    public void onLessonProgress(LessonProgressEvent event) {
        log.info("JMS received from {}: {} \"{}\" class #{} ({}) is now {}, course at {}% ({} / {} classes), "
                        + "changed by {}. Acknowledged.",
                LearningMessaging.LESSON_PROGRESS, event.courseId(), event.courseName(), event.classNumber(),
                event.classDate(), event.completed() ? "complete" : "not complete", event.coursePercent(),
                event.classesCompleted(), event.classesTotal(), event.teacher());
    }
}
