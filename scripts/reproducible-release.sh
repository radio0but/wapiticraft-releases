#!/usr/bin/env bash
# Build the exact audited public source twice. Never uploads or deploys.
set -euo pipefail
umask 022
export LC_ALL=C.UTF-8 TZ=UTC
: "${JAVA_HOME:?Set JAVA_HOME to Microsoft OpenJDK 21.0.10+7-LTS used for official builds}"
java_version=$("$JAVA_HOME/bin/java" -version 2>&1)
[[ "$java_version" == *'21.0.10'* && "$java_version" == *'Microsoft-13106412'* && "$java_version" == *'21.0.10+7-LTS'* ]] || { echo "Unexpected JDK: $java_version" >&2; exit 2; }
export PATH="$JAVA_HOME/bin:$PATH"
repo=$(git rev-parse --show-toplevel)
ref=${1:-HEAD}
commit=$(git -C "$repo" rev-parse --verify "$ref^{commit}")
[[ $# -eq 2 ]] || { echo "Usage: JAVA_HOME=/path/to/jdk $0 <public-commit-or-tag> <new-output-directory>" >&2; exit 2; }
[[ ! -e "$2" ]] || { echo 'Output directory must not yet exist.' >&2; exit 2; }
mkdir -p -- "$2"
out=$(realpath "$2")
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
printf 'Commit: %s\nJDK: %s\n' "$commit" "$java_version" > "$out/build-info.txt"
export SOURCE_DATE_EPOCH=$(git -C "$repo" show -s --format=%ct "$commit")
git -C "$repo" archive --format=tar "$commit" | gzip -n > "$out/source-${commit}.tar.gz"
for run in 1 2; do
    dir="$work/run-$run"
    mkdir -p "$dir" "$out/run-$run"
    tar -xzf "$out/source-${commit}.tar.gz" -C "$dir"
    [[ -f "$dir/scripts/reproducible-archives.gradle" ]] || { echo 'Commit lacks reproducibility configuration.' >&2; exit 2; }
    # Validate both Gradle wrapper programs before running either.
    for wrapper in gradle/wrapper addons/wapitiwoop-instruments/gradle/wrapper; do
        printf '%s  %s\n' '423cb469ccc0ecc31f0e4e1c309976198ccb734cdcbb7029d4bda0f18f57e8d9' "$dir/$wrapper/gradle-wrapper.jar" | sha256sum --check --status || { echo "Untrusted Gradle wrapper: $wrapper" >&2; exit 2; }
        grep -qx 'distributionSha256Sum=72f44c9f8ebcb1af43838f45ee5c4aa9c5444898b3468ab3f4af7b6076c5bc3f' "$dir/$wrapper/gradle-wrapper.properties" || { echo "Unpinned Gradle distribution: $wrapper" >&2; exit 2; }
    done

    options=(--no-daemon --no-build-cache --rerun-tasks --console=plain -I "$dir/scripts/reproducible-archives.gradle"
      -Porg.gradle.java.installations.auto-detect=false -Porg.gradle.java.installations.auto-download=false "-Porg.gradle.java.installations.paths=$JAVA_HOME")
    if [[ ${WAPITI_OFFLINE:-0} == 1 ]]; then options+=(--offline); fi
    (
       cd "$dir"
       bash ./gradlew "${options[@]}" :jar :musicians:jar :settlers:jar
       toolkit="$dir/build/libs/wapiticraft_tools-0.1.0.jar"
       test -f "$toolkit"
       bash ./addons/wapitiwoop-instruments/gradlew -p ./addons/wapitiwoop-instruments "${options[@]}" "-Pwapiticraft_jar=$toolkit" jar
       cp -- "$toolkit" musicians/build/libs/wapiticraft_musicians-0.1.0.jar settlers/build/libs/wapiticraft_settlers-0.1.0.jar "$out/run-$run/"
       mapfile -t instrument_jars < <(find addons/wapitiwoop-instruments/build/libs -maxdepth 1 -type f -name '*.jar' ! -name '*sources*' ! -name '*javadoc*' | sort)
       [[ ${#instrument_jars[@]} -eq 1 ]] || { echo "Unexpected number of instrument JARs" >&2; exit 2; }
       cp -- "${instrument_jars[0]}" "$out/run-$run/"
    ) > "$out/build-$run.log" 2>&1
    (cd "$out/run-$run"; sha256sum -- *.jar > ../hashes-$run.txt)
done
if ! diff -u "$out/hashes-1.txt" "$out/hashes-2.txt" > "$out/diff.txt"; then
    echo "RELEASE BLOCKED: builds differ. See $out/diff.txt" >&2; exit 1
fi
mkdir "$out/verified"
cp -- "$out/run-1/"*.jar "$out/verified/"
cp -- "$out/source-${commit}.tar.gz" "$out/build-info.txt" "$out/verified/"
(cd "$out/verified"; sha256sum -- *.jar source-*.tar.gz build-info.txt > SHA256SUMS)
# GPG signing is explicit and requires a previously approved private key.
if [[ -n ${WAPITI_SIGNING_KEY:-} ]]; then
    (cd "$out/verified"; gpg --batch --local-user "$WAPITI_SIGNING_KEY" --armor --detach-sign SHA256SUMS; gpg --verify SHA256SUMS.asc SHA256SUMS)
else
    echo "Builds match. Signature/provenance still required before release." >&2
fi
printf 'Reproducible build check passed. %s\n' "$commit"
