#!/bin/bash
#
# Delete old comic-api and comic-ui versions from the registry and from the Docker host(s).
#
# Runs on a workstation. Shows the plan, asks, and only then deletes. Kept, in both places:
#   - the newest releases of each image (x.y.z; 3 unless --keep says otherwise)
#   - whatever a container uses, running or stopped, on the prod or dev host
#   - release candidates of a version newer than the newest release (2.8.0-rc1 while 2.7.4 is
#     the newest release): they are still being tested
#   - tags that aren't semver, and tags that share an image with a kept tag
# Everything else of these two images goes, older release candidates included. No other image,
# no container and no volume is touched. Anything it can't read stops it before it deletes.
#
# Deleting a tag doesn't free the registry's disk space: that takes a garbage collection, which
# needs the registry stopped, so it is left to you (the commands are printed at the end).
#
# Usage:
#   ./utils/cleanup.sh --dry-run         # show the plan, delete nothing
#   ./utils/cleanup.sh                   # show the plan, then ask
#   ./utils/cleanup.sh --keep 2          # keep the 2 newest releases
#   ./utils/cleanup.sh --yes             # don't ask, e.g. after a deploy
#

set -euo pipefail

# shellcheck source-path=SCRIPTDIR source=lib/common.sh
. "$(cd "$(dirname "$0")" && pwd)/lib/common.sh"

usage() {
    cat <<USAGE
Usage: $0 [--keep <n>] [--dry-run | --yes]

Deletes old comic-api and comic-ui versions from the registry and the Docker host(s).

  --keep <n>   Releases to keep of each image, 1 to 99 (default: 3)
  --dry-run    Show the plan without deleting anything
  --yes        Delete without asking
  -h, --help   Show this help

Environment overrides:
  PROD_HOST, DEV_HOST    ssh target of the Docker host (default: ${DEFAULT_DOCKER_HOST})
USAGE
}

KEEP=3
DRY_RUN=0
ASSUME_YES=0

while [[ $# -gt 0 ]]; do
    case "$1" in
        --keep)
            [[ $# -ge 2 ]] || die "--keep requires a number"
            KEEP="$2"
            shift 2
            ;;
        --dry-run) DRY_RUN=1; shift ;;
        --yes) ASSUME_YES=1; shift ;;
        -h|--help) usage; exit 0 ;;
        *) usage; die "Unknown argument: $1" ;;
    esac
done
[[ "$KEEP" =~ ^[1-9][0-9]?$ ]] || die "--keep must be a number from 1 to 99 (got '$KEEP')."
[[ $DRY_RUN -eq 0 || $ASSUME_YES -eq 0 ]] || die "--dry-run and --yes can't be combined."

IMAGES="$API_IMAGE $UI_IMAGE"
RELEASE_REGEX='^[0-9]+\.[0-9]+\.[0-9]+$'
DIGEST_REGEX='^sha256:[0-9a-f]{64}$'
MANIFEST_TYPES="application/vnd.oci.image.manifest.v1+json,application/vnd.docker.distribution.manifest.v2+json,application/vnd.oci.image.index.v1+json,application/vnd.docker.distribution.manifest.list.v2+json"
NL='
'

# Lists are newline separated strings (bash 3.2 has no associative arrays)
in_list() {
    case "${NL}$2${NL}" in
        *"${NL}$1${NL}"*) return 0 ;;
    esac
    return 1
}

# True if version $1 is higher than $2 (both x.y.z)
version_gt() {
    local a1 a2 a3 b1 b2 b3
    IFS=. read -r a1 a2 a3 <<< "$1"
    IFS=. read -r b1 b2 b3 <<< "$2"
    if (( 10#$a1 != 10#$b1 )); then (( 10#$a1 > 10#$b1 )); return; fi
    if (( 10#$a2 != 10#$b2 )); then (( 10#$a2 > 10#$b2 )); return; fi
    (( 10#$a3 > 10#$b3 ))
}

# --- Step 1: What is on the Docker host(s) ---
HOSTS="${PROD_HOST:-$DEFAULT_DOCKER_HOST}"
if [[ "${DEV_HOST:-$DEFAULT_DOCKER_HOST}" != "$HOSTS" ]]; then
    HOSTS="${HOSTS}${NL}${DEV_HOST:-$DEFAULT_DOCKER_HOST}"
fi

# C <image id> <configured image>             for every container, stopped ones included
# I <image id> <repository> <tag> <digest>    for every image
# END                                         so cut-off output isn't taken for the whole list
# shellcheck disable=SC2016  # expanded on the Docker host
SNAPSHOT_COMMAND='set -eo pipefail; docker ps -aq --no-trunc | xargs -r docker container inspect --format "C {{.Image}} {{.Config.Image}}"; docker image ls --no-trunc --digests --format "I {{.ID}} {{.Repository}} {{.Tag}} {{.Digest}}"; echo END'

USED_REFS=""      # <image>:<tag> of containers
USED_DIGESTS=""   # digests of containers' images
HOST_IMAGES=""    # <host> <image id> <repository> <tag> <digest>, for comic-api and comic-ui
USED_IDS=""       # <host> <image id> of containers

read_host() {
    local snapshot kind id rest repo tag digest ref ids=""
    DEPLOY_HOST="$1"
    snapshot=$(remote "$SNAPSHOT_COMMAND") || die "Could not list the containers and images on $DEPLOY_HOST."
    [[ "${snapshot##*"$NL"}" == "END" ]] || die "Incomplete answer from $DEPLOY_HOST; not guessing what is in use."
    while read -r kind id rest; do
        [[ "$kind" == "C" ]] || continue
        ids="${ids}${id}${NL}"
        USED_IDS="${USED_IDS}${DEPLOY_HOST} ${id}${NL}"
        if [[ "$rest" == *@* ]]; then
            USED_DIGESTS="${USED_DIGESTS}${rest##*@}${NL}"
        fi
        ref="${rest%%@*}"
        USED_REFS="${USED_REFS}${ref#"${ref%%/*}"/}${NL}"
    done <<< "$snapshot"
    while read -r kind id repo tag digest; do
        [[ "$kind" == "I" ]] || continue
        case "$repo" in
            "${DOCKER_REGISTRY}/${API_IMAGE}"|"${DOCKER_REGISTRY}/${UI_IMAGE}") ;;
            "${PUSH_REGISTRY}/${API_IMAGE}"|"${PUSH_REGISTRY}/${UI_IMAGE}") ;;
            *) continue ;;
        esac
        HOST_IMAGES="${HOST_IMAGES}${DEPLOY_HOST} ${id} ${repo} ${tag} ${digest}${NL}"
        if in_list "$id" "$ids" && [[ "$digest" != "<none>" ]]; then
            USED_DIGESTS="${USED_DIGESTS}${digest}${NL}"
        fi
    done <<< "$snapshot"
}

echo "--- Reading the containers and images in use ---"
while read -r host; do
    echo "  $host"
    read_host "$host"
done <<< "$HOSTS"
# With no comic container at all, nothing would count as in use: more likely the wrong host
case "$USED_REFS" in
    *"${API_IMAGE}:"*) ;;
    *) die "No ${API_IMAGE} container found; refusing to clean up without knowing what is in use." ;;
esac

# --- Step 2: What is in the registry, and what to keep ---
registry_tags() {
    local image="$1"
    local json
    json=$(curl -fsS "https://${DOCKER_REGISTRY}/v2/${image}/tags/list") || return 1
    [[ "$json" == *'"tags":['*']'* ]] || return 1
    json="${json#*\"tags\":[}"
    printf '%s\n' "${json%%]*}" | tr -d '" ' | tr ',' '\n'
}

registry_digest() {
    local image="$1"
    local tag="$2"
    curl -fsSI -H "Accept: ${MANIFEST_TYPES}" "https://${DOCKER_REGISTRY}/v2/${image}/manifests/${tag}" \
        | tr -d '\r' | sed -n 's/^[Dd]ocker-[Cc]ontent-[Dd]igest: *//p'
}

# Sets RELEASES to the newest $KEEP releases in the list of tags $1
newest_releases() {
    local sorted tag n=0
    RELEASES=""
    sorted=$(printf '%s\n' "$1" | grep -E "$RELEASE_REGEX" | sort -t. -k1,1nr -k2,2nr -k3,3nr || true)
    for tag in $sorted; do
        n=$((n + 1))
        [[ $n -le $KEEP ]] || break
        RELEASES="${RELEASES}${tag}${NL}"
    done
}

# Sets REASON to why image:tag is kept, or to nothing. Uses RELEASES
keep_reason() {
    local image="$1"
    local tag="$2"
    REASON=""
    if [[ ! "$tag" =~ $SEMVER_REGEX ]]; then
        REASON="not a version"
    elif in_list "${image}:${tag}" "$USED_REFS"; then
        REASON="in use"
    elif in_list "$tag" "$RELEASES"; then
        REASON="newest releases"
    elif [[ "$tag" == *-* ]]; then
        if [[ -z "$RELEASES" ]] || version_gt "${tag%%-*}" "${RELEASES%%"$NL"*}"; then
            REASON="candidate for a newer version"
        fi
    fi
}

KEEP_DIGESTS=""
DELETE_MANIFESTS=""   # <image> <digest>
DELETE_IMAGES=""      # <host> <image id>
DELETE_REFS=""        # <host> <image id> <reference for docker rmi>

plan_image() {
    local image="$1"
    local tags tag digest all="" old="" line host id repo keep_ids="" label
    tags=$(registry_tags "$image") || die "Could not list the tags of ${image} in the registry."
    [[ -n "$tags" ]] || die "The registry has no tags for ${image}; that can't be right."
    newest_releases "$tags"

    echo ""
    echo "${image}, registry:"
    for tag in $tags; do
        digest=$(registry_digest "$image" "$tag") || die "Could not read ${image}:${tag} from the registry."
        [[ "$digest" =~ $DIGEST_REGEX ]] || die "Unexpected digest for ${image}:${tag}: '${digest}'"
        all="${all}${tag} ${digest}${NL}"
        keep_reason "$image" "$tag"
        if [[ -z "$REASON" ]] && in_list "$digest" "$USED_DIGESTS"; then
            REASON="in use"
        fi
        if [[ -n "$REASON" ]]; then
            KEEP_DIGESTS="${KEEP_DIGESTS}${digest}${NL}"
            echo "  keep    ${tag}  (${REASON})"
        else
            old="${old}${tag} ${digest}${NL}"
        fi
    done
    # The registry deletes by digest, so a tag that shares a kept tag's image has to stay
    while read -r tag digest; do
        [[ -n "$tag" ]] || continue
        if in_list "$digest" "$KEEP_DIGESTS"; then
            echo "  keep    ${tag}  (same image as a kept tag)"
        else
            echo "  DELETE  ${tag}"
            TAG_COUNT=$((TAG_COUNT + 1))
            if ! in_list "${image} ${digest}" "$DELETE_MANIFESTS"; then
                DELETE_MANIFESTS="${DELETE_MANIFESTS}${image} ${digest}${NL}"
            fi
        fi
    done <<< "$old"

    # Images deployed pinned to a digest have no tag on the host: the registry's digests tell
    # which version they are. One image has several references; any kept one keeps it
    while read -r host id repo tag digest; do
        [[ "$repo" == */"$image" ]] || continue
        REASON=""
        if [[ "$tag" != "<none>" ]]; then
            keep_reason "$image" "$tag"
        fi
        if [[ -n "$REASON" ]] || in_list "$digest" "$KEEP_DIGESTS" || in_list "${host} ${id}" "$USED_IDS"; then
            keep_ids="${keep_ids}${host} ${id}${NL}"
        fi
    done <<< "$HOST_IMAGES"

    echo "${image}, Docker host:"
    local shown=""
    while read -r host id repo tag digest; do
        [[ "$repo" == */"$image" ]] || continue
        line="${host} ${id}"
        if in_list "$line" "$keep_ids"; then
            in_list "$line" "$shown" && continue
            shown="${shown}${line}${NL}"
            KEPT_IMAGES=$((KEPT_IMAGES + 1))
            continue
        fi
        label="$tag"
        if [[ "$tag" == "<none>" ]]; then
            [[ "$digest" =~ $DIGEST_REGEX ]] || continue
            # A removed tag takes its repository's digest along
            DELETE_REFS="${DELETE_REFS}${line} ${repo}@${digest}${NL}"
            label=$(printf '%s' "$all" | sed -n "s/ ${digest}\$//p" | head -n 1)
            label="${label:-untagged}"
        else
            DELETE_REFS="${DELETE_REFS}${line} ${repo}:${tag}${NL}"
        fi
        if ! in_list "$line" "$DELETE_IMAGES"; then
            DELETE_IMAGES="${DELETE_IMAGES}${line}${NL}"
            IMAGE_COUNT=$((IMAGE_COUNT + 1))
            echo "  DELETE  ${label}  (${id:7:12} on ${host})"
        fi
    done <<< "$HOST_IMAGES"
    echo "  keep    everything else"
}

TAG_COUNT=0
IMAGE_COUNT=0
KEPT_IMAGES=0
echo ""
echo "--- Plan: keep the newest $KEEP releases, and anything in use ---"
for image in $IMAGES; do
    plan_image "$image"
done

echo ""
echo "To delete: $TAG_COUNT registry tags and $IMAGE_COUNT images on the Docker host ($KEPT_IMAGES kept there)."
if [[ $TAG_COUNT -eq 0 && $IMAGE_COUNT -eq 0 ]]; then
    echo "Nothing to clean up."
    exit 0
fi
if [[ $DRY_RUN -eq 1 ]]; then
    echo "Dry run: nothing was deleted."
    exit 0
fi

# --- Step 3: Confirm ---
if [[ $ASSUME_YES -eq 0 ]]; then
    answer=""
    read -r -p "Delete these for good? [y/N] " answer || true
    echo ""
    if [[ "$answer" != "y" && "$answer" != "Y" ]]; then
        echo "Cancelled: nothing was deleted."
        exit 1
    fi
fi

# --- Step 4: Delete ---
FAILED=0
echo "--- Deleting images on the Docker host ---"
while read -r host id; do
    [[ -n "$id" ]] || continue
    refs=""
    while read -r ref_host ref_id ref; do
        if [[ "$ref_host $ref_id" == "$host $id" ]]; then
            refs="$refs '$ref'"
        fi
    done <<< "$DELETE_REFS"
    DEPLOY_HOST="$host"
    # Never forced: Docker itself refuses to remove an image that a container uses
    if remote "docker rmi$refs" > /dev/null; then
        echo "  ok: ${id:7:12}"
    else
        echo "  FAILED: ${id:7:12} on ${host}" >&2
        FAILED=$((FAILED + 1))
    fi
done <<< "$DELETE_IMAGES"

echo "--- Deleting tags from the registry ---"
while read -r image digest; do
    [[ -n "$digest" ]] || continue
    status=$(curl -s -o /dev/null -w '%{http_code}' -X DELETE \
        "https://${DOCKER_REGISTRY}/v2/${image}/manifests/${digest}" || true)
    if [[ "$status" == "202" ]]; then
        echo "  ok: ${image}@${digest:0:19}"
    else
        echo "  FAILED: ${image}@${digest:0:19} (HTTP ${status:-<none>})" >&2
        FAILED=$((FAILED + 1))
    fi
done <<< "$DELETE_MANIFESTS"

if [[ -n "$DELETE_MANIFESTS" ]]; then
    cat <<'GC'

The registry's disk space is freed by its garbage collection. Nothing can be pushed or pulled
while it runs. On the Docker host:
  docker stop registry
  docker run --rm --volumes-from registry --entrypoint registry registry:latest \
      garbage-collect --delete-untagged /etc/distribution/config.yml
  docker start registry
GC
fi

[[ $FAILED -eq 0 ]] || die "$FAILED deletions failed; run it again to retry."
echo ""
echo "Done."
