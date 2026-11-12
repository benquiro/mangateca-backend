package com.mangateca.api.audit.application;

import static com.mangateca.api.audit.domain.AuditEntrySpecifications.actor;
import static com.mangateca.api.audit.domain.AuditEntrySpecifications.changeType;
import static com.mangateca.api.audit.domain.AuditEntrySpecifications.from;
import static com.mangateca.api.audit.domain.AuditEntrySpecifications.resource;
import static com.mangateca.api.audit.domain.AuditEntrySpecifications.to;

import com.mangateca.api.audit.domain.AdminAuditEntry;
import com.mangateca.api.audit.domain.AdminAuditEntryRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Consulta de la auditoría: solo administradores, de lectura y en orden cronológico inverso. */
@Service
@PreAuthorize("hasRole('ADMIN')")
@Transactional(readOnly = true)
public class AdminAuditQueryService {

  private static final Sort NEWEST_FIRST =
      Sort.by(Sort.Direction.DESC, "occurredAt").and(Sort.by(Sort.Direction.DESC, "id"));

  private final AdminAuditEntryRepository entries;

  AdminAuditQueryService(AdminAuditEntryRepository entries) {
    this.entries = entries;
  }

  public Page<AdminAuditEntry> list(AuditEntryFilter filter, int page, int size) {
    Specification<AdminAuditEntry> spec =
        Specification.allOf(
            changeType(filter.changeType()),
            actor(filter.actorId()),
            resource(filter.resourceType(), filter.resourceId()),
            from(filter.from()),
            to(filter.to()));
    return entries.findAll(spec, PageRequest.of(page, size, NEWEST_FIRST));
  }
}
