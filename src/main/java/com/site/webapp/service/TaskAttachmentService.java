package com.site.webapp.service;

import com.site.webapp.config.AttachmentProperties;
import com.site.webapp.dto.ResourceDownloadDto;
import com.site.webapp.events.FileAttachedEvent;
import com.site.webapp.events.FileDeletedEvent;
import com.site.webapp.exception.file.AttachmentNotFoundException;
import com.site.webapp.exception.task.TaskNotFoundException;
import com.site.webapp.models.Task;
import com.site.webapp.models.TaskAttachment;
import com.site.webapp.repo.TaskAttachmentRepository;
import com.site.webapp.repo.TaskRepository;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.validator.FileValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@Transactional(readOnly = true)
public class TaskAttachmentService {
    private static final Logger log = LoggerFactory.getLogger(TaskAttachmentService.class);

    private final FileStorageService fileStorageService;
    private final TaskAttachmentRepository taskAttachmentRepository;
    private final TaskRepository taskRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final FileValidator fileValidator;
    private final AttachmentProperties attachmentProperties;
    private final TaskAccessService taskAccessService;

    public TaskAttachmentService(FileStorageService fileStorageService,
                                 TaskAttachmentRepository taskAttachmentRepository,
                                 TaskRepository taskRepository,
                                 ApplicationEventPublisher eventPublisher,
                                 AttachmentProperties attachmentProperties,
                                 FileValidator fileValidator,
                                 TaskAccessService taskAccessService) {
        this.fileStorageService = fileStorageService;
        this.taskAttachmentRepository = taskAttachmentRepository;
        this.taskRepository = taskRepository;
        this.eventPublisher = eventPublisher;
        this.attachmentProperties = attachmentProperties;
        this.fileValidator = fileValidator;
        this.taskAccessService = taskAccessService;

    }

    @Transactional
    public void uploadAttachments(List<MultipartFile> files, Long taskId, CustomUserDetails actor) {
        List<MultipartFile> selected = files == null ? List.of()
                : files.stream().filter(file -> !file.isEmpty()).toList();
        if (selected.isEmpty()) {
            return;
        }
        Task task = taskRepository.findById(taskId).orElseThrow(() -> new TaskNotFoundException(taskId));
        taskAccessService.requireEdit(task, actor);

        List<ValidatedAttachment> validated = selected.stream().map(this::validate).toList();
        for (ValidatedAttachment attachment : validated) {
            storeAttachment(task, attachment);
        }
    }

    private ValidatedAttachment validate(MultipartFile file) {
        fileValidator.validateSize(file, attachmentProperties.getMaxSizeBytes());
        String extension = fileValidator.sanitizeExtension(file, attachmentProperties.getAllowedTypes().keySet());
        String expectedMimeType = attachmentProperties.getAllowedTypes().get(extension);
        String declared = file.getContentType();
        if (StringUtils.hasText(declared) && !MediaType.APPLICATION_OCTET_STREAM_VALUE.equalsIgnoreCase(declared)) {
            fileValidator.validateMimeType(file, Set.of(expectedMimeType));
        }
        fileValidator.validateMagicBytes(file, expectedMimeType);
        return new ValidatedAttachment(file, extension, expectedMimeType);
    }

    private void storeAttachment(Task task, ValidatedAttachment validated) {
        MultipartFile file = validated.file();
        String s3Key = fileStorageService.uploadFile(file, "task-attachments", validated.extension());
        eventPublisher.publishEvent(new FileAttachedEvent(task.getId(), task.getArtistId(), s3Key));

        TaskAttachment taskAttachment = new TaskAttachment();
        taskAttachment.setTask(task);
        taskAttachment.setS3Key(s3Key);
        taskAttachment.setFileName(file.getOriginalFilename());
        taskAttachment.setContentType(validated.contentType());
        taskAttachment.setFileSize(file.getSize());

        taskAttachmentRepository.save(taskAttachment);

        log.info("Вложение сохранено для задачи ID {}", task.getId());
    }

    public ResourceDownloadDto downloadAttachment(Long attachmentId, CustomUserDetails actor) {
        log.debug("Запрос на скачивание вложения ID: {}", attachmentId);
        TaskAttachment attachment = taskAttachmentRepository.findWithTaskById(attachmentId)
                .orElseThrow(AttachmentNotFoundException::new);
        taskAccessService.requireRead(attachment.getTask(), actor);

        log.info("Скачивание файла вложения '{}' (S3 key: {})", attachment.getFileName(), attachment.getS3Key());
        InputStream inputStream = fileStorageService.downloadFile(attachment.getS3Key());
        String extension = StringUtils.getFilenameExtension(attachment.getFileName());
        String contentType = extension == null ? MediaType.APPLICATION_OCTET_STREAM_VALUE
                : attachmentProperties.getAllowedTypes().getOrDefault(extension.toLowerCase(Locale.ROOT),
                        MediaType.APPLICATION_OCTET_STREAM_VALUE);
        return new ResourceDownloadDto(
                inputStream,
                attachment.getFileName(),
                contentType,
                attachment.getFileSize()
        );
    }

    @Transactional
    public void deleteAttachment(Long attachmentId, Long taskId, CustomUserDetails actor) {
        TaskAttachment attachment = taskAttachmentRepository.findWithTaskById(attachmentId)
                .orElseThrow(AttachmentNotFoundException::new);
        Task task = attachment.getTask();
        taskAccessService.requireEdit(task, actor);
        if (!task.getId().equals(taskId)) {
            throw new AttachmentNotFoundException();
        }
        deleteAttachment(attachment, task);
    }

    @Transactional
    void deleteAllByTask(Task task) {
        List<TaskAttachment> attachments = taskAttachmentRepository.findByTaskId(task.getId());
        for (TaskAttachment attachment : attachments) {
            deleteAttachment(attachment, task);
        }
    }

    private void deleteAttachment(TaskAttachment attachment, Task task) {
        task.removeAttachment(attachment);
        taskAttachmentRepository.delete(attachment);
        eventPublisher.publishEvent(new FileDeletedEvent(task.getId(), task.getArtistId(), attachment.getS3Key()));
        log.info("Запись вложения ID {} удалена из БД", attachment.getId());
    }

    private record ValidatedAttachment(MultipartFile file, String extension, String contentType) {
    }
}
