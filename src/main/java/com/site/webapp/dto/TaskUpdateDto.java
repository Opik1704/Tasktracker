package com.site.webapp.dto;

import com.site.webapp.models.Task;
import jakarta.validation.constraints.NotNull;

public class TaskUpdateDto extends TaskCreateDto {

    @NotNull(message = "Укажите идентификатор задачи")
    private Long id;

    @NotNull(message = "Версия задачи обязательна. Обновите страницу.")
    private Long version;

    @NotNull(message = "Укажите статус")
    private Task.TaskStatus status = Task.TaskStatus.NEW;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public Task.TaskStatus getStatus() {
        return status;
    }

    public void setStatus(Task.TaskStatus status) {
        this.status = status;
    }
}
