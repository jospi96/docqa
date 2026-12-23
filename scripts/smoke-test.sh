#!/usr/bin/env bash
# Prova l'applicazione avviata: pagine, protezione degli accessi, registrazione, login e caricamento di un PDF.
# Non serve Ollama. Uso: scripts/smoke-test.sh [indirizzo]
set -euo pipefail

BASE="${1:-http://localhost:8080}"
WORK="$(mktemp -d)"
JAR="$WORK/cookies"
USERNAME="prova$RANDOM$RANDOM"
PASSWORD="password-di-prova"

# expect <codice atteso> <descrizione> <argomenti di curl...>
expect() {
  local wanted="$1" what="$2" got
  shift 2
  got="$(curl -s -o "$WORK/body" -w '%{http_code}' -b "$JAR" -c "$JAR" "$@")"
  if [ "$got" != "$wanted" ]; then
    echo "ERRORE: $what: atteso $wanted, ricevuto $got"
    cat "$WORK/body"
    exit 1
  fi
  echo "ok: $what"
}

token() { awk '$6 == "XSRF-TOKEN" { print $7 }' "$JAR"; }

# Un PDF minimo di una pagina con del testo
cat > "$WORK/prova.pdf" <<'PDF'
%PDF-1.4
1 0 obj <</Type/Catalog/Pages 2 0 R>> endobj
2 0 obj <</Type/Pages/Kids[3 0 R]/Count 1>> endobj
3 0 obj <</Type/Page/Parent 2 0 R/MediaBox[0 0 300 200]/Contents 4 0 R/Resources<</Font<</F1 5 0 R>>>>>> endobj
4 0 obj <</Length 60>> stream
BT /F1 14 Tf 20 100 Td (La fotosintesi produce glucosio) Tj ET
endstream endobj
5 0 obj <</Type/Font/Subtype/Type1/BaseFont/Helvetica>> endobj
trailer <</Root 1 0 R>>
%%EOF
PDF

expect 200 "pagina iniziale" "$BASE/"
expect 200 "script" "$BASE/app.js"
expect 200 "carattere" "$BASE/fonts/literata-latin-wght-normal.woff2"
expect 401 "documenti negati senza accesso" "$BASE/api/documents"
expect 200 "stato della sessione" "$BASE/api/auth/me"
[ -n "$(token)" ] || { echo "ERRORE: manca il cookie CSRF"; exit 1; }

ACCOUNT="{\"username\":\"$USERNAME\",\"password\":\"$PASSWORD\"}"
expect 403 "registrazione senza token CSRF rifiutata" -H 'Content-Type: application/json' -d "$ACCOUNT" "$BASE/api/auth/register"
expect 204 "registrazione" -H "X-XSRF-TOKEN: $(token)" -H 'Content-Type: application/json' -d "$ACCOUNT" "$BASE/api/auth/register"
expect 409 "nome utente già usato" -H "X-XSRF-TOKEN: $(token)" -H 'Content-Type: application/json' -d "$ACCOUNT" "$BASE/api/auth/register"
expect 401 "password sbagliata" -H "X-XSRF-TOKEN: $(token)" -d "username=$USERNAME&password=sbagliata" "$BASE/api/auth/login"
expect 204 "login" -H "X-XSRF-TOKEN: $(token)" -d "username=$USERNAME&password=$PASSWORD" "$BASE/api/auth/login"
expect 200 "sessione attiva" "$BASE/api/auth/me"
grep -q "\"username\":\"$USERNAME\"" "$WORK/body" || { echo "ERRORE: utente non riconosciuto"; exit 1; }

expect 201 "caricamento di un PDF" -H "X-XSRF-TOKEN: $(token)" -F "file=@$WORK/prova.pdf;type=application/pdf" "$BASE/api/documents"
ID="$(sed -E 's/.*"id":"([^"]+)".*/\1/' "$WORK/body")"
expect 200 "archivio" "$BASE/api/documents"
grep -q '"chunks":1' "$WORK/body" || { echo "ERRORE: testo del PDF non estratto"; cat "$WORK/body"; exit 1; }
expect 200 "apertura del PDF" "$BASE/api/documents/$ID/file"
cmp "$WORK/prova.pdf" "$WORK/body"
expect 200 "schema dei concetti" "$BASE/api/concepts"
expect 200 "mappe salvate" "$BASE/api/maps"
expect 503 "domanda senza Ollama: errore spiegato" -H "X-XSRF-TOKEN: $(token)" -H 'Content-Type: application/json' -d '{"question":"Che cosa produce la fotosintesi?"}' "$BASE/api/questions"
expect 204 "eliminazione" -X DELETE -H "X-XSRF-TOKEN: $(token)" "$BASE/api/documents/$ID"
expect 204 "logout" -X POST -H "X-XSRF-TOKEN: $(token)" "$BASE/api/auth/logout"
expect 401 "documenti negati dopo il logout" "$BASE/api/documents"
echo "Tutto a posto."
