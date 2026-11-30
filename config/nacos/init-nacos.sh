#!/bin/sh
# Phase 2 Nacos 初始化：管理员、Namespace、公共配置。
# 可重复执行；默认不覆盖已存在配置，不重置已有管理员密码。
set -eu

BASE="http://${NACOS_ADDR:-nacos:8848}/nacos"
ADMIN_USER="${NACOS_USERNAME:-nacos}"
ADMIN_PASSWORD="${NACOS_ADMIN_PASSWORD:?NACOS_ADMIN_PASSWORD is required}"
NAMESPACE="${NACOS_NAMESPACE:-public}"
GROUP="${NACOS_GROUP:-MALLAGENT}"
DATA_ID="${NACOS_CONFIG_DATA_ID:-mallagent-common.yaml}"
CONFIG_FILE="${NACOS_CONFIG_FILE:-/config/mallagent-common.yaml}"
FORCE_PUBLISH="${NACOS_FORCE_CONFIG_PUBLISH:-false}"
TMP_FILE="$(mktemp)"
trap 'rm -f "$TMP_FILE"' EXIT

echo "waiting for Nacos at ${BASE} ..."
attempt=0
until curl -fsS "${BASE}/v3/admin/core/state" >/dev/null 2>&1; do
    attempt=$((attempt + 1))
    if [ "$attempt" -ge 90 ]; then
        echo "Nacos did not become ready" >&2
        exit 1
    fi
    sleep 2
done

login() {
    curl -sS -X POST "${BASE}/v3/auth/user/login" \
        --data-urlencode "username=${ADMIN_USER}" \
        --data-urlencode "password=${ADMIN_PASSWORD}" || true
}

TOKEN="$(login | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')"
if [ -z "$TOKEN" ]; then
    echo "admin login failed; attempting one-time admin initialization"
    INIT_RESPONSE="$(curl -sS -X POST "${BASE}/v3/auth/user/admin" \
        --data-urlencode "password=${ADMIN_PASSWORD}" || true)"
    printf '%s' "$INIT_RESPONSE" | grep -q '"code":0' || {
        echo "admin initialization failed (existing password is not reset): ${INIT_RESPONSE}" >&2
        exit 1
    }
    TOKEN="$(login | sed -n 's/.*"accessToken":"\([^"]*\)".*/\1/p')"
    if [ -z "$TOKEN" ]; then
        echo "login after admin initialization failed" >&2
        exit 1
    fi
    echo "admin initialized"
else
    echo "admin login ok"
fi

if [ "$NAMESPACE" != "public" ]; then
    NS_CODE="$(curl -sS -o "$TMP_FILE" -w '%{http_code}' \
        "${BASE}/v3/admin/core/namespace/list?accessToken=${TOKEN}" || true)"
    if [ "$NS_CODE" != "200" ] || ! grep -q "\"namespace\":\"${NAMESPACE}\"" "$TMP_FILE"; then
        CREATE_RESPONSE="$(curl -sS -X POST "${BASE}/v3/admin/core/namespace?accessToken=${TOKEN}" \
            --data-urlencode "namespaceId=${NAMESPACE}" \
            --data-urlencode "namespaceName=${NAMESPACE}" \
            --data-urlencode "namespaceDesc=MallAgent ${NAMESPACE}" || true)"
        echo "namespace create response: ${CREATE_RESPONSE}"
        if ! printf '%s' "$CREATE_RESPONSE" | grep -q '"code":0'; then
            echo "namespace ${NAMESPACE} is not available" >&2
            exit 1
        fi
    else
        echo "namespace ${NAMESPACE} already exists"
    fi
fi

CONFIG_CODE="$(curl -sS -o "$TMP_FILE" -w '%{http_code}' \
    "${BASE}/v1/cs/configs?dataId=${DATA_ID}&group=${GROUP}&tenant=${NAMESPACE}&accessToken=${TOKEN}" || true)"
if [ "$CONFIG_CODE" = "200" ] && [ -s "$TMP_FILE" ] && [ "$FORCE_PUBLISH" != "true" ]; then
    echo "config ${DATA_ID} already exists; skip (set NACOS_FORCE_CONFIG_PUBLISH=true to overwrite)"
else
    PUBLISH_RESPONSE="$(curl -sS -X POST "${BASE}/v1/cs/configs" \
        --data-urlencode "dataId=${DATA_ID}" \
        --data-urlencode "group=${GROUP}" \
        --data-urlencode "tenant=${NAMESPACE}" \
        --data-urlencode "content@${CONFIG_FILE}" \
        --data-urlencode "accessToken=${TOKEN}" || true)"
    if [ "$PUBLISH_RESPONSE" != "true" ]; then
        echo "config publish failed: ${PUBLISH_RESPONSE}" >&2
        exit 1
    fi
    echo "config ${DATA_ID} published"
fi

echo "Nacos init complete (namespace=${NAMESPACE}, group=${GROUP}, dataId=${DATA_ID})"
