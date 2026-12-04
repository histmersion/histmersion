#!/usr/bin/env bash
set -euo pipefail

scripts="$(cd "$(dirname "$0")/.." && pwd)"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
export GNUPGHOME="$work/gnupg"
mkdir -m 700 "$GNUPGHOME"
export GIT_CONFIG_GLOBAL="$work/gitconfig" GIT_CONFIG_NOSYSTEM=1
touch "$GIT_CONFIG_GLOBAL"

failures=0
expect() {
  local outcome="$1" label="$2"
  shift 2
  local output code
  set +e
  output="$("$@" 2>&1)"
  code=$?
  set -e
  if { [ "$outcome" = pass ] && [ "$code" -eq 0 ]; } || { [ "$outcome" = fail ] && [ "$code" -ne 0 ]; }; then
    echo "ok   $label"
  else
    echo "FAIL $label (expected $outcome, exit $code)"
    printf '%s\n' "$output" | sed 's/^/     /'
    failures=$((failures + 1))
  fi
}

everyday="$(gpg --batch --quiet --passphrase '' --quick-gen-key "everyday <everyday@example.invalid>" ed25519 sign never 2> /dev/null &&
  gpg --batch --with-colons --list-secret-keys everyday@example.invalid | awk -F: '$1 == "fpr" { print $10; exit }')"

ssh_key() {
  ssh-keygen -q -t ed25519 -N '' -C "$1" -f "$work/$1"
  ssh-keygen -l -E sha256 -f "$work/$1.pub" | awk '{ print $2 }'
}
owner="$(ssh_key owner)"
stranger="$(ssh_key stranger)"
software="$(ssh_key software)"

real_ssh_keygen="$(command -v ssh-keygen)"
mkdir -p "$work/bin"
printf '%s\n' "$owner" "$stranger" > "$work/hardware"
cat > "$work/bin/ssh-keygen" << WRAPPER
#!/usr/bin/env bash
out="\$(mktemp)"
err="\$(mktemp)"
"$real_ssh_keygen" "\$@" > "\$out" 2> "\$err"
code=\$?
hardware() {
  local line fingerprint
  while IFS= read -r line; do
    while IFS= read -r fingerprint; do
      line="\${line/ with ED25519 key \$fingerprint/ with ED25519-SK key \$fingerprint}"
    done < "$work/hardware"
    printf '%s\n' "\$line"
  done
}
hardware < "\$out"
hardware < "\$err" >&2
rm -f "\$out" "\$err"
exit \$code
WRAPPER
chmod +x "$work/bin/ssh-keygen"
export PATH="$work/bin:$PATH"

policy="$work/policy"
mkdir -p "$policy"
printf 'project/\nmodules/enforcement-canaries/\n' > "$policy/paths"

repo="$work/repo"
git init -q -b next "$repo"
git -C "$repo" config user.name test
git -C "$repo" config user.email test@example.invalid
git -C "$repo" config commit.gpgsign false

commit() {
  local key="$1" file="$2"
  mkdir -p "$(dirname "$repo/$file")"
  echo "$RANDOM" >> "$repo/$file"
  git -C "$repo" add "$file"
  case "$key" in
    none) git -C "$repo" commit -q -m "change $file" ;;
    everyday) git -C "$repo" -c user.signingkey="$everyday" commit -q -S -m "change $file" ;;
    *) git -C "$repo" -c gpg.format=ssh -c user.signingkey="$work/$key.pub" commit -q -S -m "change $file" ;;
  esac
  git -C "$repo" rev-parse HEAD
}

base="$(commit none README.md)"
verify() { (cd "$repo" && "$scripts/verify-signatures.sh" "$policy" "$base" "$1"); }

agent_product="$(commit everyday modules/library/Source.scala)"
expect pass "no enforcement key yet: an everyday-key enforcement commit only warns" \
  verify "$(commit everyday project/Rules.scala)"

for key in owner stranger software; do
  echo "$key@example.invalid namespaces=\"git\" $(cat "$work/$key.pub")"
done > "$policy/allowed_signers"
echo "${owner:0:20}" > "$policy/owner-fingerprints"
expect fail "a fingerprints file naming no full SSH fingerprint is refused" verify "$agent_product"
printf '%s\n' "$owner" "$software" > "$policy/owner-fingerprints"

expect pass "an everyday-key commit outside the enforcement paths passes" verify "$agent_product"
git -C "$repo" reset -q --hard "$agent_product"
expect pass "a hardware-key commit adding a rule passes" verify "$(commit owner project/Rules.scala)"
expect pass "a hardware-key canary passes" verify "$(commit owner modules/enforcement-canaries/E-NEW/A.scala)"
expect fail "an everyday-key (GPG) enforcement commit fails" verify "$(commit everyday project/Rules.scala)"
git -C "$repo" reset -q --hard "$agent_product"
expect fail "a listed software SSH key fails: the key must be a security key" \
  verify "$(commit software project/Rules.scala)"
git -C "$repo" reset -q --hard "$agent_product"
expect fail "an unlisted security key fails, even in allowed_signers" verify "$(commit stranger project/Rules.scala)"
git -C "$repo" reset -q --hard "$agent_product"
expect fail "an unsigned enforcement commit fails" verify "$(commit none modules/enforcement-canaries/E-NEW/A.scala)"
git -C "$repo" reset -q --hard "$agent_product"
commit owner project/Rules.scala > /dev/null
expect fail "an everyday-key enforcement commit after an owner's still fails" \
  verify "$(commit everyday project/Flags.scala)"

checkout() {
  local target="$1" revision="$2"
  git clone -q "$repo" "$target"
  git -C "$target" checkout -q "$revision"
  mkdir -p "$target/.github/enforcement" "$target/scripts/enforcement"
  cp "$policy"/* "$target/.github/enforcement/"
  cp "$scripts"/*.sh "$target/scripts/enforcement/"
}
signatures_into() {
  local branch="$1" revision="$2"
  rm -rf "$work/base" "$work/head"
  checkout "$work/base" "$base"
  checkout "$work/head" "$revision"
  env -u GITHUB_BASE_REF "$scripts/integrity.sh" signatures "$work/base" "$work/head" "$base" "$revision" ${branch:+"$branch"}
}
lane_enforcement="$(git -C "$repo" rev-parse HEAD)"
expect pass "into next, an everyday-key enforcement commit needs no owner signature" \
  signatures_into next "$lane_enforcement"
expect pass "into a lane branch, an unsigned enforcement commit needs no owner signature" \
  signatures_into lane-x "$(commit none modules/enforcement-canaries/E-NEW/B.scala)"
expect fail "into master, an everyday-key enforcement commit fails" signatures_into master "$lane_enforcement"
expect fail "with no base branch named, the owner's signature is required" signatures_into "" "$lane_enforcement"
expect pass "with no base branch named, GITHUB_BASE_REF names it" \
  env GITHUB_BASE_REF=next "$scripts/integrity.sh" signatures "$work/base" "$work/head" "$base" "$lane_enforcement"
git -C "$repo" reset -q --hard "$agent_product"
expect pass "into master, an owner-signed enforcement commit passes" \
  signatures_into master "$(commit owner project/Rules.scala)"
expect pass "into master, an everyday-key commit outside the enforcement paths passes" \
  signatures_into master "$agent_product"
rm -rf "$work/base" "$work/head"

canaries="$work/canaries"
mkdir -p "$canaries/compile/E-X/part-a/support" "$canaries/compile/E-X/part-a/case-b" "$canaries/capture/Foo/part-b" \
  "$canaries/capture/support" "$canaries/builds/E-B" "$canaries/verify/V-POSTCONDITION"
touch "$canaries/compile/E-X/part-a/A.scala" "$canaries/compile/E-X/part-a/support/S.scala" \
  "$canaries/compile/E-X/part-a/case-b/B.scala" "$canaries/capture/Foo/part-b/F.scala" \
  "$canaries/capture/support/C.scala" "$canaries/builds/E-B/command" "$canaries/verify/V-POSTCONDITION/Wrong.scala"
verified='[info] [M-CANARY] V-POSTCONDITION: [M-VERIFY] not proved (rewrite/design/verification.md §6):'
log="$work/log"
reports="$work/reports"
mkdir -p "$reports"
coverage() { "$scripts/canary-coverage.py" "$canaries" "$reports" "$log"; }
report() {
  local case outcome
  {
    echo '<?xml version="1.0" encoding="UTF-8"?>'
    echo '<testsuite name="com.histmersion.enforcement.canaries.CanarySuite">'
    for case in "$@"; do
      outcome="${case%%|*}"
      case "$outcome" in
        passed) echo "<testcase name=\"${case#*|}\"/>" ;;
        *) echo "<testcase name=\"${case#*|}\"><$outcome message=\"the rule is off\"/></testcase>" ;;
      esac
    done
    echo '</testsuite>'
  } > "$reports/TEST-com.histmersion.enforcement.canaries.CanarySuite.xml"
}
part_a="compile/E-X/part-a: the canary in part-a does not compile, and fails with E-X only"
case_b="compile/E-X/part-a/case-b: the canary in part-a does not compile, and fails with E-X only"
part_ab="compile/E-X/part-ab: the canary in part-ab does not compile, and fails with E-X only"
foo="capture/Foo/part-b: the capture checker refuses it, and it compiles without the flag"
printf '%s\nok   builds/E-B\n' "$verified" > "$log"
report "passed|$part_a" "passed|$case_b" "passed|$foo"
expect pass "every canary passed" coverage
echo "ok   builds/E-B" > "$log"
expect fail "a Stainless canary that did not run is missing" coverage
printf '%s\nok   builds/E-B\n' "$verified" > "$log"
report "failure|$part_a" "passed|$case_b" "passed|$foo"
expect fail "a canary that failed its test is missing" coverage
report "skipped|$part_a" "passed|$case_b" "passed|$foo"
expect fail "a skipped canary is missing" coverage
report "passed|$part_ab" "passed|$case_b" "passed|$foo"
expect fail "a canary whose path only prefixes another's is missing" coverage
report "passed|$part_a" "passed|$case_b" "passed|$foo"
printf '%s\nFAIL E-B: the rule is off\n' "$verified" > "$log"
expect fail "a build canary that did not pass is missing" coverage

git -C "$repo" reset -q --hard "$agent_product"
checkout "$work/base" "$base"
checkout "$work/head" "$agent_product"
expect pass "a pull request outside the enforcement paths has no canaries to compare" \
  "$scripts/integrity.sh" base-canaries "$work/base" "$work/head" "$base" "$agent_product"
git -C "$repo" checkout -q -b stale "$base"
commit owner project/Rules.scala > /dev/null
stale="$(git -C "$repo" rev-parse HEAD)"
git -C "$repo" checkout -q next
newer="$(commit none README.md)"
rm -rf "$work/base" "$work/head"
checkout "$work/base" "$newer"
checkout "$work/head" "$stale"
expect fail "an enforcement pull request that is not rebased on its base is refused" \
  "$scripts/integrity.sh" base-canaries "$work/base" "$work/head" "$newer" "$stale"
rm -rf "$work/base" "$work/head"

mkdir -p "$work/fake-sbt"
cat > "$work/fake-sbt/sbt" << 'FAKE'
#!/usr/bin/env bash
set -uo pipefail
canary=""
for argument in "$@"; do
  case "$argument" in -Dhistmersion.canary=*) canary="${argument#-Dhistmersion.canary=}" ;; esac
done
if [ -n "$canary" ]; then
  if grep -qxF "$canary" project/enforcement/off; then
    echo "the build passed with $canary on"
    exit 0
  fi
  echo "[error] [$canary] the build rule refuses it"
  exit 1
fi
canaries=modules/enforcement-canaries/canaries
reports=target/out/enforcement-canaries/test-reports
mkdir -p "$reports"
report="$reports/TEST-CanarySuite.xml"
{
  echo '<?xml version="1.0" encoding="UTF-8"?>'
  echo '<testsuite name="CanarySuite">'
  find "$canaries" -name '*.scala' ! -path '*/support/*' -exec dirname {} \; | sort -u | while IFS= read -r directory; do
    path="${directory#"$canaries"/}"
    rule="$(echo "$path" | cut -d/ -f2)"
    name="$path: the canary fails with $rule only"
    if grep -qxF fake-report build.sbt || grep -qxF "skip $path" modules/enforcement-canaries/src/CanarySuite; then
      echo "<testcase name=\"$name\"/>"
    elif grep -qxF "$rule" modules/enforcement-rules/off; then
      echo "<testcase name=\"$name\"><failure message=\"$rule is off\"/></testcase>"
    else
      echo "<testcase name=\"$name\"/>"
    fi
  done
  echo '</testsuite>'
} > "$report"
cat "$report"
! grep -q '<failure' "$report"
FAKE
chmod +x "$work/fake-sbt/sbt"

judged="$work/judged"
git init -q -b next "$judged"
git -C "$judged" config user.name test
git -C "$judged" config user.email test@example.invalid
git -C "$judged" config commit.gpgsign false
mkdir -p "$judged/.github/enforcement" "$judged/scripts/enforcement" "$judged/project/enforcement" \
  "$judged/modules/enforcement-rules" "$judged/modules/enforcement-canaries/src" \
  "$judged/modules/enforcement-canaries/canaries/compile/E-X/part-a" \
  "$judged/modules/enforcement-canaries/canaries/builds/E-B" "$judged/modules/library"
printf '%s\n' project/ build.sbt modules/enforcement-rules/ modules/enforcement-canaries/ scripts/enforcement/ \
  .github/enforcement/ > "$judged/.github/enforcement/paths"
cp -p "$scripts"/*.sh "$scripts"/*.py "$judged/scripts/enforcement/"
echo 'lazy val root = project' > "$judged/build.sbt"
touch "$judged/project/enforcement/off" "$judged/modules/enforcement-rules/off"
echo E-X > "$judged/modules/enforcement-rules/rules"
echo 'the canary suite' > "$judged/modules/enforcement-canaries/src/CanarySuite"
echo 'object A' > "$judged/modules/enforcement-canaries/canaries/compile/E-X/part-a/A.scala"
echo compile > "$judged/modules/enforcement-canaries/canaries/builds/E-B/command"
echo 'object Source' > "$judged/modules/library/Source.scala"
git -C "$judged" add -A
git -C "$judged" commit -q -m "the base branch's enforcement"
judged_base="$(git -C "$judged" rev-parse HEAD)"

base_canaries_of() {
  local edit revision
  git -C "$judged" checkout -q -B pull-request "$judged_base"
  for edit in "$@"; do
    mkdir -p "$(dirname "$judged/${edit%%:*}")"
    echo "${edit#*:}" >> "$judged/${edit%%:*}"
  done
  git -C "$judged" add -A
  git -C "$judged" commit -q -m "the pull request"
  revision="$(git -C "$judged" rev-parse HEAD)"
  rm -rf "$work/base" "$work/head"
  git clone -q "$judged" "$work/base"
  git -C "$work/base" checkout -q "$judged_base"
  git clone -q "$judged" "$work/head"
  git -C "$work/head" checkout -q "$revision"
  PATH="$work/fake-sbt:$PATH" "$work/base/scripts/enforcement/integrity.sh" base-canaries "$work/base" "$work/head" \
    "$judged_base" "$revision"
}
expect pass "a pull request adding a rule with its canary passes base-canaries" \
  base_canaries_of modules/enforcement-rules/rules:E-Y "modules/enforcement-canaries/canaries/compile/E-Y/part-a/A.scala:object A"
expect pass "a pull request changing only code beside the enforcement paths has nothing to judge" \
  base_canaries_of "modules/library/Source.scala:object Other"
expect fail "a pull request turning a compiler rule off fails base-canaries" \
  base_canaries_of modules/enforcement-rules/off:E-X
expect fail "a pull request turning a compiler rule off and editing CanarySuite to skip its canary fails" \
  base_canaries_of modules/enforcement-rules/off:E-X "modules/enforcement-canaries/src/CanarySuite:skip compile/E-X/part-a"
expect fail "a pull request turning a compiler rule off and faking the suite's report in its build fails" \
  base_canaries_of modules/enforcement-rules/off:E-X build.sbt:fake-report
expect fail "a pull request turning a build rule off fails base-canaries" \
  base_canaries_of project/enforcement/off:E-B

[ "$failures" -eq 0 ]
