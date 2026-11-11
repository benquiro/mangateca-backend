package com.mangateca.api.identity.web;

import com.mangateca.api.identity.domain.User;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface ProfileMapper {

  @Mapping(target = "phone", expression = "java(user.getPhone().orElse(null))")
  ProfileResponse toResponse(User user);
}
