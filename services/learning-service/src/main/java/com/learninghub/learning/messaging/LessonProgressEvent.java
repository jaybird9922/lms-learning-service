package com.learninghub.learning.messaging;

/**
 * Phase 3 (JMS): message put on the {@value LearningMessaging#LESSON_PROGRESS} queue each time a teacher
 * marks a class of their course complete (or not complete). Plain strings and numbers only, so any
 * service can read the JSON.
 */
public record LessonProgressEvent(
        Long itemId,
        String courseId,        // e.g. "ap-calc-winter"
        String courseName,      // e.g. "Winter Calculus Lab"
        int classNumber,
        String classDate,       // ISO date, e.g. "2026-12-07"
        String topic,
        boolean completed,      // true = marked complete, false = un-marked
        String teacher,         // username of the teacher who changed it
        int coursePercent,      // course progress after the change
        long classesCompleted,
        long classesTotal,
        String at               // ISO date-time of the change
) {}
