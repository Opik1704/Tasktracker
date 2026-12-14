package com.site.webapp.exception.task;

import jakarta.validation.ConstraintViolationException;

import java.util.Set;

public class InvalidTaskDeadlineException extends ConstraintViolationException {

    public InvalidTaskDeadlineException() {
        super("Дедлайн не может быть в прошлом", Set.of());
    }
}
