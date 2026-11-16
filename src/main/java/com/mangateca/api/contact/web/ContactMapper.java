package com.mangateca.api.contact.web;

import org.mapstruct.Mapper;

import com.mangateca.api.contact.domain.ContactMessage;

/** Mapeo del mensaje de contacto a sus DTO. */
@Mapper(componentModel = "spring")
public interface ContactMapper {

	ContactMessageReceiptResponse toReceipt(ContactMessage message);

	ContactMessageSummaryResponse toSummary(ContactMessage message);

	ContactMessageResponse toResponse(ContactMessage message);

}
