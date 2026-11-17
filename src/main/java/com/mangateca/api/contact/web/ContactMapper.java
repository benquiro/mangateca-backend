package com.mangateca.api.contact.web;

import com.mangateca.api.contact.application.ContactMessageService;
import com.mangateca.api.contact.domain.ContactMessage;
import org.mapstruct.Mapper;

/** Mapeo del mensaje de contacto a sus DTO. */
@Mapper(componentModel = "spring")
public interface ContactMapper {

	ContactMessageReceiptResponse toReceipt(ContactMessageService.Receipt receipt);

	ContactMessageSummaryResponse toSummary(ContactMessage message);

	ContactMessageResponse toResponse(ContactMessage message);

}
