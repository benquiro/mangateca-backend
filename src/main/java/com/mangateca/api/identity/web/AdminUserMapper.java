package com.mangateca.api.identity.web;

import com.mangateca.api.identity.application.admin.ManagedUser;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface AdminUserMapper {

  AdminUserResponse toResponse(ManagedUser user);

  AdminUserDetailResponse toDetailResponse(ManagedUser user, long orderCount, long reviewCount);
}
