package com.mangateca.api.identity.domain;

import com.mangateca.api.identity.Role;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.domain.Specification;

/**
 * Predicados del listado administrativo de cuentas (research R7): solo se combinan con {@code and}
 * los filtros presentes. El texto de busqueda se compara sin distinguir mayusculas contra correo o
 * nombre, con {@code %}, {@code _} y {@code \} escapados para buscar literalmente.
 */
public final class UserSpecifications {

  private static final char ESCAPE = '\\';

  private UserSpecifications() {}

  /** {@code q} llega ya recortado y no vacio, o {@code null} si no se filtra por texto. */
  public static Specification<User> of(
      @Nullable Role role, @Nullable Boolean enabled, @Nullable String q) {
    List<Specification<User>> filters = new ArrayList<>();
    if (role != null) {
      filters.add((root, query, cb) -> cb.equal(root.get("role"), role));
    }
    if (enabled != null) {
      filters.add((root, query, cb) -> cb.equal(root.get("enabled"), enabled));
    }
    if (q != null) {
      filters.add(containsInEmailOrName(q));
    }
    return Specification.allOf(filters);
  }

  private static Specification<User> containsInEmailOrName(String text) {
    String pattern = "%" + escape(text.toLowerCase(Locale.ROOT)) + "%";
    return (root, query, cb) ->
        cb.or(
            cb.like(cb.lower(root.get("email")), pattern, ESCAPE),
            cb.like(cb.lower(root.get("displayName")), pattern, ESCAPE));
  }

  private static String escape(String text) {
    return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
  }
}
