package com.mangateca.api.audit.application;

import static com.mangateca.api.audit.domain.AuditEntrySpecifications.actor;
import static com.mangateca.api.audit.domain.AuditEntrySpecifications.changeType;
import static com.mangateca.api.audit.domain.AuditEntrySpecifications.from;
import static com.mangateca.api.audit.domain.AuditEntrySpecifications.resource;
import static com.mangateca.api.audit.domain.AuditEntrySpecifications.to;

import com.mangateca.api.audit.domain.AdminAuditEntry;
import com.mangateca.api.audit.domain.AdminAuditEntryRepository;
import com.mangateca.api.audit.domain.AuditResourceType;
import com.mangateca.api.catalog.CatalogProducts;
import com.mangateca.api.catalog.ProductSnapshot;
import com.mangateca.api.identity.UserDisplayNames;
import com.mangateca.api.review.ReviewProducts;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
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
  private final CatalogProducts catalogProducts;
  private final UserDisplayNames userDisplayNames;
  private final ReviewProducts reviewProducts;

  public record EntryView(AdminAuditEntry entry, @Nullable String resourceLabel) {}

  AdminAuditQueryService(
      AdminAuditEntryRepository entries,
      CatalogProducts catalogProducts,
      UserDisplayNames userDisplayNames,
      ReviewProducts reviewProducts) {
    this.entries = entries;
    this.catalogProducts = catalogProducts;
    this.userDisplayNames = userDisplayNames;
    this.reviewProducts = reviewProducts;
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

  public Page<EntryView> listViews(AuditEntryFilter filter, int page, int size) {
    Page<AdminAuditEntry> found = list(filter, page, size);
    if (found.isEmpty()) {
      return found.map(entry -> new EntryView(entry, null));
    }
    Set<UUID> productIds = new HashSet<>();
    Set<UUID> accountIds = new HashSet<>();
    Set<UUID> reviewIds = new HashSet<>();
    for (AdminAuditEntry entry : found.getContent()) {
      if (entry.getResourceType() == AuditResourceType.PRODUCT) {
        productIds.add(entry.getResourceId());
      } else if (entry.getResourceType() == AuditResourceType.ACCOUNT) {
        accountIds.add(entry.getResourceId());
      } else if (entry.getResourceType() == AuditResourceType.REVIEW) {
        reviewIds.add(entry.getResourceId());
      }
    }
    Map<UUID, UUID> reviewProductIds = reviewProducts.findProductIdsByReviewIds(reviewIds);
    productIds.addAll(reviewProductIds.values());
    Map<UUID, String> productTitles = new HashMap<>();
    if (!productIds.isEmpty()) {
      for (ProductSnapshot snapshot : catalogProducts.findAllById(productIds)) {
        productTitles.put(snapshot.id(), snapshot.title());
      }
    }
    Map<UUID, String> accountNames =
        accountIds.isEmpty() ? Map.of() : userDisplayNames.findByIds(accountIds);
    return found.map(
        entry ->
            new EntryView(
                entry, resolveLabel(entry, productTitles, accountNames, reviewProductIds)));
  }

  private static @Nullable String resolveLabel(
      AdminAuditEntry entry,
      Map<UUID, String> productTitles,
      Map<UUID, String> accountNames,
      Map<UUID, UUID> reviewProductIds) {
    return switch (entry.getResourceType()) {
      case PRODUCT -> productTitles.get(entry.getResourceId());
      case ACCOUNT -> {
        String name = accountNames.get(entry.getResourceId());
        yield (name != null && !name.isBlank() && !"__test_token_user__".equals(name))
            ? name
            : null;
      }
      case ORDER -> {
        String raw = entry.getResourceId().toString();
        yield "#" + raw.substring(0, 8).toUpperCase(Locale.ROOT);
      }
      case REVIEW -> {
        UUID productId = reviewProductIds.get(entry.getResourceId());
        String title = productId == null ? null : productTitles.get(productId);
        yield title == null ? null : "Reseña de " + title;
      }
    };
  }
}
