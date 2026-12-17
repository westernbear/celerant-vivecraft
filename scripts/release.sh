#!/usr/bin/env bash
# Publish only a verified GitHub Actions prerelease from a clean default branch.
set -euo pipefail
if [[ "${1:-}" == --help ]]; then
	echo 'Usage: scripts/release.sh (dispatches GitHub-only Release on the current default branch)'
	exit 0
fi
[[ $# -eq 0 ]] || { echo 'Set version in gradle.properties and run CI first'; exit 2; }
repo='westernbear/celerant-vivecraft'
branch=$(git branch --show-current)
[[ -z "$(git status --porcelain)" ]] || { echo 'Working tree must be clean'; exit 2; }
default=$(gh api "repos/$repo" --jq '.default_branch')
[[ "$branch" == "$default" ]] || { echo 'Run from the default branch'; exit 2; }
head=$(gh api "repos/$repo/git/ref/heads/$default" --jq '.object.sha')
[[ "$(git rev-parse HEAD)" == "$head" ]] || { echo 'Local HEAD must match the published default branch'; exit 2; }
gh workflow run release.yml --repo "$repo" --ref "$default"
