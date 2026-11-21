package com.mangateca.api.contact.web;

import com.mangateca.api.contact.application.ContactMessageService;
import com.mangateca.api.contact.domain.ContactMessage;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

/** Mapeo del mensaje de contacto a sus DTO. */
@Mapper(componentModel = "spring")
public interface ContactMapper {

	int EXCERPT_LENGTH = 140;

	ContactMessageReceiptResponse toReceipt(ContactMessageService.Receipt receipt);

	@Mapping(target = "messageExcerpt", source = "message", qualifiedByName = "excerpt")
	ContactMessageSummaryResponse toSummary(ContactMessage message);

	@Named("excerpt")
	default String excerpt(String message) {
		String text = message.strip();
		return text.length() <= EXCERPT_LENGTH ? text : text.substring(0, EXCERPT_LENGTH).stripTrailing() + "…";
	}

	ContactMessageResponse toResponse(ContactMessage message);

}
