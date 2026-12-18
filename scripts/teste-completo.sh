#!/usr/bin/env bash
# Teste de ponta a ponta do ambiente do Docker Compose.
#
# Uso, na raiz do repositório e com o ambiente no ar:
#   cp .env.example .env && docker compose up -d --build --wait && ./scripts/teste-completo.sh
#
# Para no primeiro item que falhar, com código diferente de zero, e deixa o ambiente no ar.
# Precisa de curl e jq.
set -euo pipefail

cd "$(dirname "$0")/.."

CENTRAL="${CENTRAL_URL:-http://127.0.0.1:8080}"
COOKIES="$(mktemp)"
trap 'rm -f "$COOKIES"' EXIT

passo() { printf '\n==> %s\n' "$*"; }
ok() { printf 'OK  %s\n' "$*"; }
falha() {
    printf '\nFALHOU: %s\n' "$*" >&2
    exit 1
}

for programa in curl jq docker; do
    command -v "$programa" >/dev/null || falha "o programa '$programa' é necessário"
done
[[ -f .env ]] || falha "arquivo .env não encontrado; rode: cp .env.example .env"

# Lê só a senha do administrador, sem executar o .env
SENHA="$(grep -E '^SENTINELA_ADMIN_SENHA=' .env | tail -n 1 | cut -d= -f2-)"
SENHA="${SENHA%\"}"; SENHA="${SENHA#\"}"
[[ -n "$SENHA" ]] || falha "SENTINELA_ADMIN_SENHA está vazia no .env"

status() { curl -fsS --max-time 5 "$CENTRAL/api/status"; }

# Espera até que o filtro jq seja verdadeiro no /api/status; falha após o limite (segundos).
esperar() {
    local limite="$1" filtro="$2" descricao="$3" inicio=$SECONDS
    while (( SECONDS - inicio < limite )); do
        if status 2>/dev/null | jq -e "$filtro" >/dev/null 2>&1; then
            ok "$descricao ($(( SECONDS - inicio )) s)"
            return 0
        fi
        sleep 2
    done
    echo "Último /api/status:" >&2
    status 2>&1 | jq . >&2 || true
    falha "$descricao: não aconteceu em $limite s"
}

demo() {
    local nome="$1" acao="$2" codigo
    codigo="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 10 -b "$COOKIES" \
        -X POST "$CENTRAL/api/admin/demo/$nome/$acao")" || falha "pedido $acao $nome não completou"
    [[ "$codigo" == 204 ]] || falha "$acao $nome respondeu HTTP $codigo (esperado 204)"
    ok "$acao $nome"
}

incidente_aberto() { echo "any(.incidentes[]; .sistemaNome == \"$1\" and .encerradoEm == null)"; }

passo "Central acessível em $CENTRAL"
status >/dev/null || falha "a central não responde em $CENTRAL/api/status; o ambiente está no ar? (docker compose up -d --wait)"
ok "a central responde"

passo "Login do administrador pelo formulário"
curl -sS -o /dev/null --max-time 10 -c "$COOKIES" \
    --data-urlencode "j_username=admin" --data-urlencode "j_password=$SENHA" \
    "$CENTRAL/j_security_check" || falha "o envio do formulário de login não completou"
grep -q quarkus-credential "$COOKIES" || falha "login recusado; confira SENTINELA_ADMIN_SENHA no .env"
ok "login aceito"

passo "Estado inicial: sistemas de demonstração religados"
for nome in loja pagamentos estoque; do demo "$nome" religar; done

passo "Os três sistemas ficam no ar em até 90 s"
esperar 90 '([.sistemas[] | select(.estado == "NO_AR") | .nome] | sort) == ["Estoque","Loja","Pagamentos"]' \
    "Loja, Pagamentos e Estoque no ar"
esperar 30 "($(incidente_aberto Loja) or $(incidente_aberto Pagamentos)) | not" \
    "nenhum incidente aberto para Loja e Pagamentos"

passo "Derrubar Pagamentos abre incidente em até 75 s"
demo pagamentos derrubar
esperar 75 "$(incidente_aberto Pagamentos)" "incidente aberto para Pagamentos"

passo "Com alertas parado, derrubar Loja abre incidente e o aviso chega quando alertas volta"
docker compose stop alertas >/dev/null 2>&1 || falha "não consegui parar o contêiner alertas"
[[ -z "$(docker compose ps -q --status running alertas)" ]] || falha "alertas continua rodando"
ok "alertas parado"
demo loja derrubar
esperar 75 "$(incidente_aberto Loja)" "incidente aberto para Loja com alertas parado"
desde="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
docker compose start alertas >/dev/null 2>&1 || falha "não consegui iniciar o contêiner alertas"
ok "alertas iniciado"
inicio=$SECONDS
until docker compose logs --no-color --since "$desde" alertas 2>/dev/null | grep -q 'ALERTA:.*Loja está fora do ar'; do
    if (( SECONDS - inicio >= 60 )); then
        docker compose logs --no-color --since "$desde" alertas 2>&1 | tail -n 30 >&2
        falha "o aviso do incidente de Loja não apareceu no log de alertas em 60 s"
    fi
    sleep 2
done
ok "aviso no log de alertas ($(( SECONDS - inicio )) s): $(docker compose logs --no-color --since "$desde" alertas \
    | grep -o 'ALERTA:.*Loja está fora do ar.*' | head -n 1)"

passo "Religar os dois encerra os incidentes em até 30 s"
demo pagamentos religar
demo loja religar
esperar 30 "($(incidente_aberto Loja) or $(incidente_aberto Pagamentos)) | not" \
    "incidentes de Loja e Pagamentos encerrados"

passo "Prometheus devolve três séries de sentinela_sistema_estado"
inicio=$SECONDS
while true; do
    series="$(docker compose exec -T prometheus \
        wget -qO- 'http://localhost:9090/api/v1/query?query=sentinela_sistema_estado' 2>/dev/null \
        | jq -r '.data.result | length' 2>/dev/null || echo 0)"
    [[ "$series" == 3 ]] && break
    (( SECONDS - inicio >= 45 )) && falha "a consulta sentinela_sistema_estado devolveu $series séries (esperado 3)"
    sleep 3
done
ok "três séries no Prometheus"

printf '\nTodos os itens OK. O ambiente continua no ar: central em %s, Grafana em http://127.0.0.1:3000\n' "$CENTRAL"
