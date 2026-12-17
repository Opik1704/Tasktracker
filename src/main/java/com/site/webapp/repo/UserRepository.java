package com.site.webapp.repo;

import com.site.webapp.models.User;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User,Long> {

    Optional<User> findByEmail(String email);

    Optional<User> findByGoogleSubject(String googleSubject);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM users WHERE google_subject = :subject)", nativeQuery = true)
    boolean existsGoogleSubjectIncludingDeleted(@Param("subject") String subject);

    boolean existsByIdAndAvatarS3KeyIsNotNull(Long id);

    @EntityGraph(attributePaths = {"favouriteTasks"})

    Optional<User> findWithFavouriteTasksByEmail(String email);

    boolean existsByEmail(String email);

    @Query(value = "SELECT EXISTS (SELECT 1 FROM users WHERE lower(email) = lower(:email))", nativeQuery = true)
    boolean existsByEmailIgnoreCaseIncludingDeleted(@Param("email") String email);

    /**
     * Поиск пользователя по email без учёта soft delete.
     * Обходит Hibernate {@code @SQLRestriction("deleted = false")}, чтобы
     * отличать удалённые/архивированные аккаунты от отсутствующих.
     * Используется нативный запрос, т.к. JPQL наследует {@code @SQLRestriction}.
     */
    @Query(value = "SELECT * FROM users WHERE email = :email", nativeQuery = true)
    Optional<User> findByEmailIncludingDeleted(@Param("email") String email);
}
