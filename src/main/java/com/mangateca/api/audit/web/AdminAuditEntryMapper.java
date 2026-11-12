package com.mangateca.api.audit.web;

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
  AdminAuditEntryResponse toResponse(AdminAuditEntry entry);
}
