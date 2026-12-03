#!/usr/bin/env bash
# Prints the Maven arguments of the CI test tier. Usage: ci-test-tier.sh <github-event> [pr-base-sha]
set -euo pipefail

if [ "$1" != "pull_request" ]; then
  echo "-Dtest.excludedGroups=none"
  exit 0
fi

# Spring Modulith picks tests from production-class dependencies only: a deleted class, a root-package class or a
# shared test helper would silently skip module tests. Select only when every changed file is one it understands.
SAFE=$'^([AM]\tsrc/main/java/com/mangateca/api/[^/]+/.+\\.java|[AM]\tsrc/test/java/.+(Tests|IT)\\.java|[AMD]\t(docs/.+\\.md|[^/]+\\.md))$'
CHANGES=$(git diff --name-status --no-renames "$2" HEAD)
if grep -qvE "$SAFE" <<<"$CHANGES" || grep -q 'package-info\.java$' <<<"$CHANGES"; then
  exit 0
fi
# It also matches a changed test by its outer class name only, so that test's @Nested classes would be skipped.
if [ -n "$(git diff --name-only --diff-filter=AM "$2" HEAD -- src/test/java | tr '\n' '\0' | xargs -0 grep -l '@Nested' /dev/null)" ]; then
  exit 0
fi
echo "-Dtest.skipOptimizations=false -Dspring.modulith.test.reference-commit=$2"
