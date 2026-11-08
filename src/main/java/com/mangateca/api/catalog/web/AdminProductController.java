package com.mangateca.api.catalog.web;

import com.mangateca.api.catalog.application.ProductAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Operaciones administrativas sobre productos. */
@RestController
@RequestMapping("/api/v1/admin/products")
@Tag(name = "Admin Products")
public class AdminProductController {

	private final ProductAdminService service;

	private final CatalogMapper mapper;

	public AdminProductController(ProductAdminService service, CatalogMapper mapper) {
		this.service = service;
		this.mapper = mapper;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(operationId = "adminCreateProduct", summary = "Crear un producto en DRAFT")
	public AdminProductDetailResponse create(@Valid @RequestBody AdminProductRequest request) {
		return this.mapper.toAdminDetail(this.service.create(request.toCommand()));
	}

}
