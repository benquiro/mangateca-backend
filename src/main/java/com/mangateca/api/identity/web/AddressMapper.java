package com.mangateca.api.identity.web;

import com.mangateca.api.identity.domain.ShippingAddress;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface AddressMapper {

  @Mapping(target = "isDefault", expression = "java(address.isDefault())")
  AddressResponse toResponse(ShippingAddress address);
}
