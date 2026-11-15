/**
 * Auditoría de cambios administrativos: guarda en una tabla inmutable cada cambio efectivo de precio,
 * stock, estado de orden, rol y estado de cuenta, y lo expone a los administradores. Consume eventos
 * públicos de los módulos productores; ninguno depende de este módulo.
 */
@NullMarked
@ApplicationModule(
    displayName = "Audit",
    allowedDependencies = {"catalog", "inventory", "order", "identity", "review"})
package com.mangateca.api.audit;

import org.jspecify.annotations.NullMarked;
import org.springframework.modulith.ApplicationModule;
