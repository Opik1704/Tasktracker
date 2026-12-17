package com.site.webapp.repo;

import com.site.webapp.models.Role;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RoleRepository extends JpaRepository<Role, Long> {
    Optional<Role> findByName(String name);

    @Query(value = "select id from roles where name = :name for update", nativeQuery = true)
    Optional<Long> lockRoleByName(@Param("name") String name);
}
