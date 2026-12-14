package com.site.webapp.controllers;

import com.site.webapp.dto.ResourceDownloadDto;
import com.site.webapp.security.CustomUserDetails;
import com.site.webapp.service.TaskAttachmentService;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ContentDisposition;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Controller
public class FileAttachmentController extends LoggingController{

    private final TaskAttachmentService taskAttachmentService;

    public FileAttachmentController(TaskAttachmentService taskAttachmentService) {
        this.taskAttachmentService = taskAttachmentService;
    }

    @GetMapping("/attachments/{id}")
    public ResponseEntity<InputStreamResource> downloadFile(@PathVariable Long id,
                                                           @AuthenticationPrincipal CustomUserDetails actor) {
        ResourceDownloadDto dto = taskAttachmentService.downloadAttachment(id, actor);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(dto.fileName(), StandardCharsets.UTF_8).build().toString())
                .contentType(MediaType.parseMediaType(dto.contentType()))
                .contentLength(dto.fileSize())
                .body(new InputStreamResource(dto.inputStream()));

    }

    @PostMapping("/tasks/{taskId}/attachments")
    public String uploadFiles(@PathVariable Long taskId, @RequestParam List<MultipartFile> files,
                              @RequestParam(required = false) String returnUrl,
                              @AuthenticationPrincipal CustomUserDetails actor) {
        taskAttachmentService.uploadAttachments(files, taskId, actor);
        return "redirect:" + (isSafeRelativePath(returnUrl) ? returnUrl : "/all-tasks");
    }

    @PostMapping("/attachments/{id}/delete")
    public String deleteAttachment(@PathVariable Long id, @RequestParam Long taskId,
                                   @RequestParam(required = false) String returnUrl,
                                   @AuthenticationPrincipal CustomUserDetails actor) {

        taskAttachmentService.deleteAttachment(id, taskId, actor);
        log.info("Вложение ID {} удалено из задачи ID {}", id, taskId);

        return "redirect:" + (isSafeRelativePath(returnUrl) ? returnUrl : "/all-tasks");

    }
}
