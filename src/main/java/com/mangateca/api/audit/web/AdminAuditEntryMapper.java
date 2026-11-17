package com.mangateca.api.audit.web;

import com.mangateca.api.audit.application.AdminAuditQueryService;
import com.mangateca.api.audit.domain.AdminAuditEntry;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/** Mapeo de entradas de auditoría a su DTO de respuesta. */
@Mapper(componentModel = "spring")
public interface AdminAuditEntryMapper {

  @Mapping(target = "actor.id", source = "actorId")
  @Mapping(target = "actor.email", source = "actorEmail")
  @Mapping(target = "resource.type", source = "resourceType")
  @Mapping(target = "resource.id", source = "resourceId")
  @Mapping(target = "resource.label", ignore = true)
  AdminAuditEntryResponse toResponse(AdminAuditEntry entry);

  default AdminAuditEntryResponse toResponse(AdminAuditQueryService.EntryView view) {
    AdminAuditEntry entry = view.entry();
    return new AdminAuditEntryResponse(
        entry.getId(),
        entry.getChangeType(),
        new AdminAuditEntryResponse.Actor(entry.getActorId(), entry.getActorEmail()),
        new AdminAuditEntryResponse.Resource(
            entry.getResourceType(), entry.getResourceId(), view.resourceLabel()),
        entry.getPreviousValue(),
        entry.getNewValue(),
        entry.getReason(),
        entry.getNote(),
        entry.getRefundReference(),
        entry.getOccurredAt());
  }
}
