#!/usr/bin/env bash
# Publishes the log tail and small artefacts of a CI run to the branch ci-<name>
# (force-pushed, single commit) so a run can be inspected with plain git.
set -uo pipefail
NAME="$1"
D="$RUNNER_TEMP/ci-report-$NAME"
rm -rf "$D"; mkdir -p "$D"
{
  echo "status=${JOB_STATUS:-unknown}"
  echo "sha=$GITHUB_SHA"
  echo "run_id=$GITHUB_RUN_ID"
  echo "run_number=$GITHUB_RUN_NUMBER"
  echo "time=$(date -u +%FT%TZ)"
} > "$D/status.txt"
[ -f "$RUNNER_TEMP/ci.log" ] && tail -c 600000 "$RUNNER_TEMP/ci.log" > "$D/ci.log"
[ -d work/report ] && cp -r work/report/. "$D/"
cd "$D" || exit 0
git init -q
git checkout -q -b "ci-$NAME"
git add -A
git -c user.name="ci" -c user.email="ci@users.noreply.github.com" commit -q -m "ci $NAME #$GITHUB_RUN_NUMBER: ${JOB_STATUS:-unknown}"
REMOTE="https://x-access-token:${GH_TOKEN}@github.com/${GITHUB_REPOSITORY}.git"
git push -q -f "$REMOTE" "ci-$NAME" || echo "report push failed"

# Report branches are disposable: drop any that no current job writes to
# (left behind when a job or a test matrix is renamed).
for b in $(git ls-remote --heads "$REMOTE" 'ci-*' | sed 's#.*refs/heads/##'); do
  case "$b" in
    ci-app|ci-data|ci-data-alberta|ci-smoke|ci-phrases) ;;
    *) git push -q "$REMOTE" --delete "$b" && echo "removed stale report branch $b" || true ;;
  esac
done
