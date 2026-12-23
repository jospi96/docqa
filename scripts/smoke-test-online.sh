#!/usr/bin/env bash
# Prova il profilo online, da avviare con DOCQA_OWNER_USERNAME e DOCQA_OWNER_PASSWORD, sul database che
# scripts/smoke-test.sh ha già usato. X-Forwarded-For fa la parte di Tailscale.
set -euo pipefail

BASE="${1:-http://localhost:8080}"
JAR="$(mktemp)"
BODY="$(mktemp)"

expect() {
  local wanted="$1" what="$2" got
  shift 2
  got="$(curl -s -o "$BODY" -w '%{http_code}' -b "$JAR" -c "$JAR" "$@")"
  if [ "$got" != "$wanted" ]; then
    echo "ERRORE: $what: atteso $wanted, ricevuto $got"
    cat "$BODY"
    exit 1
  fi
  echo "ok: $what"
}

token() { awk '$6 == "XSRF-TOKEN" { print $7 }' "$JAR"; }

# login <codice atteso> <descrizione> <indirizzo> <password>
login() {
  expect "$1" "$2" -H "X-Forwarded-For: $3" -H "X-XSRF-TOKEN: $(token)" \
    --data-urlencode "username=$DOCQA_OWNER_USERNAME" --data-urlencode "password=$4" "$BASE/api/auth/login"
}

expect 200 "stato della sessione" "$BASE/api/auth/me"
grep -q '"registrationOpen":false' "$BODY" || { echo "ERRORE: registrazioni aperte"; exit 1; }
expect 403 "registrazione chiusa" -H "X-XSRF-TOKEN: $(token)" -H 'Content-Type: application/json' \
  -d '{"username":"intruso","password":"password-lunga"}' "$BASE/api/auth/register"
grep -q 'chiuse' "$BODY" || { echo "ERRORE: rifiutata per un altro motivo"; exit 1; }

for i in 1 2 3 4 5; do login 401 "tentativo sbagliato $i" 203.0.113.7 sbagliata; done
login 429 "indirizzo bloccato anche con la password giusta" 203.0.113.7 "$DOCQA_OWNER_PASSWORD"
login 204 "il proprietario entra da un altro indirizzo" 203.0.113.8 "$DOCQA_OWNER_PASSWORD"
expect 200 "archivio" "$BASE/api/documents"

if hostname -I 2>/dev/null | grep -q .; then
  OTHER="$(hostname -I | awk '{ print $1 }')"
  if curl -s -m 3 -o /dev/null "http://$OTHER:8080/"; then echo "ERRORE: raggiungibile dalla rete su $OTHER"; exit 1; fi
  echo "ok: non raggiungibile dalla rete locale"
fi
echo "Tutto a posto."
