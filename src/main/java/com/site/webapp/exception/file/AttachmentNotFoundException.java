package com.site.webapp.exception.file;

import com.site.webapp.exception.base.EntityNotFoundException;

public class AttachmentNotFoundException extends EntityNotFoundException {

    public AttachmentNotFoundException() {
        super("Вложение задачи не найдено");
    }
}
