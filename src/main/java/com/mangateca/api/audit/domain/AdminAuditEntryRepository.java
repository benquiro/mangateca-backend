package com.mangateca.api.audit.domain;

import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.repository.Repository;

/**
 * Repositorio de solo inserción y lectura: deliberadamente no extiende {@code JpaRepository} para
 * que no exista ningún método de borrado ni de actualización masiva (FR-009).
 */
public interface AdminAuditEntryRepository extends Repository<AdminAuditEntry, UUID> {

  AdminAuditEntry save(AdminAuditEntry entry);

  Page<AdminAuditEntry> findAll(Specification<AdminAuditEntry> spec, Pageable pageable);
}
