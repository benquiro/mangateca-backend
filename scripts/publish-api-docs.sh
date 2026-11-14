#!/usr/bin/env bash
# Publica una version de la documentacion publica de la API (feature 026, FR-006).
#
#   scripts/publish-api-docs.sh X.Y.Z
#
# Arbol limpio -> ./mvnw verify -> PublishApiDocsIT -> lista de archivos nuevos para el commit.
# Sale con codigo distinto de 0 y sin dejar archivos nuevos si cualquier paso falla.
set -euo pipefail

usage() {
  echo "Uso: scripts/publish-api-docs.sh X.Y.Z   (versión 1.MENOR.PARCHE, p. ej. 1.0.0)" >&2
  exit 2
}

[[ $# -eq 1 ]] || usage
version="$1"

if [[ ! "$version" =~ ^1\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]]; then
  echo "Versión '$version' inválida: se espera 1.MENOR.PARCHE" >&2
  exit 1
fi

cd "$(dirname "$0")/.."

if [[ -n "$(git status --porcelain)" ]]; then
  echo "El árbol de trabajo debe estar limpio para publicar. Cambios pendientes:" >&2
  git status --short >&2
  exit 1
fi

# La publicacion solo escribe en docs/api/published y docs/api/admin; si algo falla se deshace.
rollback() {
  status=$?
  if [[ $status -ne 0 ]]; then
    git clean -fdq -- docs/api/published docs/api/admin
    git checkout -q -- docs/api/published docs/api/admin 2>/dev/null || true
    echo "Publicación de $version abortada: no queda ningún archivo nuevo." >&2
  fi
  exit $status
}
trap rollback EXIT

./mvnw -B verify
./mvnw -B test -Dtest=PublishApiDocsIT -Dmangateca.apidocs.publish="$version"

echo
echo "Versión $version publicada. Archivos listos para el commit:"
git status --short docs/api
