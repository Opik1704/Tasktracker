package com.site.webapp.repo;

import com.site.webapp.models.TaskAttachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface TaskAttachmentRepository extends JpaRepository<TaskAttachment,Long> {
    List<TaskAttachment> findByTaskId(Long taskId);

    @Query("select attachment from TaskAttachment attachment join fetch attachment.task where attachment.id = :id")
    Optional<TaskAttachment> findWithTaskById(@Param("id") Long id);
}
