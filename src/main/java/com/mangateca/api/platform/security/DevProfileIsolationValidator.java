package com.mangateca.api.platform.security;

import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.core.env.Environment;

/**
 * Impide combinar el perfil {@code dev} con cualquier otro perfil activo en el arranque (FR-006, R2).
 */
public final class DevProfileIsolationValidator {

    DevProfileIsolationValidator() {
    }

    public static void validate(Environment environment) {
        Set<String> profiles = new LinkedHashSet<>();
        for (String profile : environment.getActiveProfiles()) {
            if (profile != null) {
                String trimmed = profile.trim();
                if (!trimmed.isEmpty()) {
                    profiles.add(trimmed);
                }
            }
        }
        if (profiles.contains("dev") && profiles.size() > 1) {
            throw new IllegalStateException(
                    "El perfil 'dev' es exclusivo de desarrollo local y no puede combinarse con otros perfiles activos: "
                            + String.join(", ", profiles));
        }
    }
}
