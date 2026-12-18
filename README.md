# Sentinela

[![CI](https://github.com/JoaoPOechsler/sentinela/actions/workflows/ci.yml/badge.svg)](https://github.com/JoaoPOechsler/sentinela/actions/workflows/ci.yml)

Projeto de estudo sobre monitoramento e arquitetura orientada a eventos: consulta sistemas HTTP a cada 15 segundos, mostra quem está no ar, abre e fecha incidentes sozinho e avisa quando algo cai, com o Kafka no meio para que nenhum aviso se perca.

![Queda e recuperação de um sistema na página de status (GIF acelerado)](docs/imagens/demo.gif)

*A demonstração acima derruba o sistema Pagamentos, espera o incidente abrir e o religa. O GIF foi encurtado: na prática, o incidente abre em cerca de 40 segundos e fecha em até 15 segundos depois que o sistema volta.*

**English summary.** Sentinela is a study project on monitoring and event-driven architecture, built with Java 25, Quarkus, MySQL, Kafka (KRaft), Prometheus and Grafana. A `verificador` service probes HTTP endpoints every 15 s and publishes results to Kafka; `central` stores them, opens an incident after 3 consecutive failures and closes it on the first success, and serves a live status page, an admin area and metrics; `alertas` consumes incident events and notifies a Discord webhook (or just logs). Incidents are published through a transactional outbox, delivery is at-least-once with deduplication by event id, and the whole stack runs with `docker compose up` in about 1 GB of RAM. Run it with `cp .env.example .env`, change the passwords, then `docker compose up -d --build --wait`, and open http://127.0.0.1:8080. The documentation below is in Portuguese. See also "Limitações conhecidas" for what the project does not do.

## Sumário

- [Como rodar](#como-rodar)
- [Roteiro: derrube o serviço de alertas e veja que nada se perde](#roteiro-derrube-o-serviço-de-alertas-e-veja-que-nada-se-perde)
- [Arquitetura](#arquitetura)
- [Capturas de tela](#capturas-de-tela)
- [Decisões técnicas](#decisões-técnicas)
- [Limitações conhecidas](#limitações-conhecidas)
- [Testes](#testes)
- [Estrutura do repositório](#estrutura-do-repositório)

## Como rodar

Pré-requisito: Docker 23 ou superior (BuildKit é o padrão a partir dessa versão) com o plugin Compose v2. Não é preciso ter Java nem Maven: as imagens são construídas dentro do Docker (a primeira construção baixa dependências e leva alguns minutos).

```bash
cp .env.example .env
# edite o .env e TROQUE as senhas (SENTINELA_ADMIN_SENHA, MYSQL_SENHA, MYSQL_SENHA_ROOT, GRAFANA_ADMIN_SENHA)
docker compose up -d --build --wait
```

Quando o comando terminar, todos os contêineres estão saudáveis e os três sistemas de demonstração (Loja, Pagamentos e Estoque) já estão cadastrados, porque o `.env.example` traz `SENTINELA_DEMO=true`.

| O quê | Onde |
|---|---|
| Página de status (pública, atualizada ao vivo) | http://127.0.0.1:8080 |
| Administração (cadastro de sistemas, derrubar e religar os de demonstração) | http://127.0.0.1:8080/admin, usuário `admin` e a senha de `SENTINELA_ADMIN_SENHA` |
| Painel do Grafana (abre sem login, somente leitura) | http://127.0.0.1:3000 |

Para parar:

```bash
docker compose down        # para e remove os contêineres, mantendo os dados
docker compose down -v     # também apaga os dados (MySQL, Kafka, Prometheus e Grafana)
```

### Discord (opcional)

Sem configuração, os alertas aparecem no log do serviço `alertas` (`docker compose logs alertas`). Para receber no Discord, crie um webhook no canal (Editar canal, Integrações, Webhooks), cole a URL `https://discord.com/api/webhooks/...` em `DISCORD_WEBHOOK_URL` no `.env` e reinicie o serviço com `docker compose up -d alertas`. Só são aceitas URLs `https`.

### Uso de memória

O conjunto foi pensado para uma máquina com 5 GB de RAM. Medido com `docker stats`, o ambiente recém-subido usa cerca de 0,9 GB (939 MiB somados nos oito contêineres) e, depois de 60 minutos no ar com três conexões ao vivo (SSE) abertas, cerca de 0,95 GB (967 MiB). Nesse intervalo nenhum contêiner reiniciou nem foi encerrado por falta de memória. Os limites dos contêineres somam cerca de 1,7 GB (1.712 MiB nos serviços permanentes), e todo contêiner tem limite. A medição durou uma hora; não medi o crescimento ao longo de dias.

## Roteiro: derrube o serviço de alertas e veja que nada se perde

Com o ambiente no ar, o `alertas` parado não impede a `central` de detectar e registrar o incidente: o evento espera no Kafka e o aviso sai quando o serviço volta.

1. Pare o serviço de alertas:

   ```bash
   docker compose stop alertas
   ```

2. Derrube um sistema de demonstração. Pela página de administração (http://127.0.0.1:8080/admin, botão "Derrubar" em Loja) ou pela linha de comando, onde a senha é a de `SENTINELA_ADMIN_SENHA` no `.env`:

   ```bash
   SENHA="$(grep '^SENTINELA_ADMIN_SENHA=' .env | cut -d= -f2-)"
   curl -s -c /tmp/sentinela.cookies -o /dev/null \
     --data-urlencode j_username=admin --data-urlencode "j_password=$SENHA" \
     http://127.0.0.1:8080/j_security_check
   curl -s -b /tmp/sentinela.cookies -X POST http://127.0.0.1:8080/api/admin/demo/loja/derrubar
   ```

3. Espere cerca de 40 segundos (três verificações falhas, uma a cada 15 s). A página de status mostra Loja como FORA e um incidente "em andamento". Pela API (precisa do `jq`):

   ```bash
   curl -s http://127.0.0.1:8080/api/status | jq '.incidentes[] | select(.encerradoEm == null)'
   ```

4. Nenhum alerta saiu, porque o serviço está parado. Religue-o e acompanhe o log:

   ```bash
   docker compose start alertas
   docker compose logs -f alertas
   ```

   Em até cerca de um minuto aparece uma linha como `ALERTA: 🔴 Loja está fora do ar desde ...`. O alerta do incidente que ocorreu com o serviço parado foi entregue.

5. Religue a Loja (botão "Religar" ou `curl -s -b /tmp/sentinela.cookies -X POST http://127.0.0.1:8080/api/admin/demo/loja/religar`). O incidente é encerrado em até cerca de 15 segundos e chega o aviso de recuperação.

O script `scripts/teste-completo.sh` automatiza este roteiro (veja [Testes](#testes)).

## Arquitetura

```mermaid
flowchart LR
    sistemas["Sistemas monitorados<br/>(HTTP)"]
    verificador["verificador"]
    kafka{{"Kafka"}}
    central["central<br/>cadastro, incidentes,<br/>API e páginas"]
    mysqlc[("MySQL<br/>banco central")]
    alertas["alertas"]
    mysqla[("MySQL<br/>banco alertas")]
    discord["Discord<br/>ou log"]
    prom["Prometheus"]
    grafana["Grafana"]

    verificador -- "GET a cada 15 s" --> sistemas
    verificador -- "resultados" --> kafka
    kafka -- "alvos (compactado)" --> verificador
    kafka -- "resultados" --> central
    central -- "alvos e incidentes<br/>(via outbox)" --> kafka
    central --- mysqlc
    kafka -- "incidentes" --> alertas
    alertas --- mysqla
    alertas --> discord
    prom -- "métricas da central" --> central
    grafana --> prom
```

| Parte | Responsabilidade |
|---|---|
| `verificador` | Lê o tópico `alvos` ao iniciar, consulta cada sistema (tempo limite de 5 s; sucesso é HTTP 2xx ou 3xx) e publica o resultado em `resultados`. Não tem banco. |
| `central` | Cadastro de sistemas, login, abertura e encerramento de incidentes, API, página de status ao vivo (SSE) e métricas. Guarda tudo no MySQL. |
| `alertas` | Consome `incidentes`, envia o alerta (Discord ou log) e registra o evento enviado. Tem banco próprio. |
| `sistemas-demo` | Três sistemas simulados que podem ser derrubados e religados. |
| Prometheus e Grafana | Coletam as métricas da `central` e mostram o painel provisionado automaticamente. |

| Tópico | Conteúdo | Chave |
|---|---|---|
| `alvos` | Cadastro atual dos sistemas (compactado) | id do sistema |
| `resultados` | Cada verificação: horário, sucesso, status e tempo | id do sistema |
| `incidentes` | Abertura e encerramento | id do sistema |

Regras: três falhas seguidas abrem um incidente, um sucesso o encerra e há no máximo um aberto por sistema. Sem resultados por 60 s, o sistema aparece como "sem dados", nunca como "no ar". A disponibilidade é a porcentagem de verificações com sucesso nas últimas 24 horas. Resultados individuais são apagados após 7 dias; os incidentes são mantidos.

## Capturas de tela

Página de status com os três sistemas no ar (a lista de incidentes mostra os já encerrados):

![Página de status com os três sistemas no ar](docs/imagens/status-no-ar.png)

Pagamentos fora do ar, com o incidente em andamento:

![Página de status com Pagamentos fora do ar e incidente aberto](docs/imagens/status-fora.png)

Administração: cadastro de sistemas e botões para derrubar e religar os sistemas de demonstração:

![Página de administração](docs/imagens/admin.png)

Painel do Grafana (estado atual, estado ao longo do tempo, tempo de resposta e disponibilidade):

![Painel do Grafana](docs/imagens/grafana.png)

## Decisões técnicas

O desenho completo está em [`docs/design/`](docs/design/2026-12-17-sentinela-design.md). Os pontos principais:

- **Outbox transacional e ordem por chave.** Quando a `central` abre ou encerra um incidente, grava o incidente e o evento a publicar na mesma transação do MySQL. Uma tarefa agendada dentro da própria `central` (não é um processo separado) publica no Kafka os eventos pendentes, um de cada vez e em ordem de id, com o id do sistema como chave. Assim o banco e o Kafka não divergem, e os eventos de um mesmo sistema chegam em ordem (as gravações da mesma chave são serializadas, então a ordem dos ids segue a ordem de confirmação).
- **Entrega "pelo menos uma vez" e deduplicação por `eventoId`.** Cada resultado e cada evento de incidente carrega um `eventoId`. A `central` ignora resultados repetidos (uma entrega duplicada não conta como duas falhas) e o `alertas` registra os eventos já enviados e ignora os repetidos.
- **Consumidor que espera o banco em vez de descartar.** Se o MySQL estiver fora, a `central` não descarta o resultado: a mensagem fica sem confirmação e é tentada de novo. O mesmo vale para o `alertas` com o Discord ou o banco. Por isso o limite de 60 s de mensagem sem confirmação do conector está desligado. Mensagens inválidas, ao contrário, são registradas no log e o consumo segue.
- **Alertas um de cada vez e em ordem.** O `alertas` processa uma mensagem por vez, na ordem do tópico, e só confirma depois de enviar e registrar. Falhas de envio geram novas tentativas com espera crescente, de 1 s até 60 s, sem desistir. Por isso o aviso de recuperação não ultrapassa o de queda.
- **Tópico `alvos` compactado.** O cadastro atual dos sistemas é o último valor de cada chave. O `verificador` não tem banco: ao iniciar, ele remonta a lista lendo o tópico do começo.
- **Aviso de dados desatualizados.** Se a `central` não consegue calcular o painel, a página mostra "Dados desatualizados" e nenhum sistema aparece como no ar. Se a conexão ao vivo (SSE) do navegador cai, aparece um aviso de conexão perdida e a lista fica esmaecida.
- **Limites de memória em todos os contêineres.** Os serviços Java rodam com coletor serial, só o compilador C1 e `-Xmx` baixo; o Kafka usa a imagem nativa com heap reduzido; o MySQL tem buffer pool de 64 MB; o Grafana roda com os plugins embutidos desligados, menos o do Prometheus. Os limites vieram de medições (`docker stats` e a ferramenta de memória nativa da JVM), não de estimativas.
- **Senha do administrador com hash e portas locais.** A senha vem do `.env` e é guardada com hash no banco; só o administrador cadastra endereços, porque o servidor os acessa. As portas são publicadas somente em `127.0.0.1`.
- **Imagens com versão fixa.** Nenhuma imagem Docker usa `latest`, e as ações do GitHub Actions estão fixadas pelo hash do commit.

## Limitações conhecidas

- Um alerta pode se repetir: se o `alertas` parar entre enviar o aviso e registrá-lo, o aviso é enviado de novo quando o serviço voltar.
- Há uma única instância da `central`: o processo da outbox e o agendador de limpeza não foram feitos para rodar em várias.
- Só há verificações HTTP.
- O logout só apaga o cookie no navegador. Se o cookie tiver sido copiado, ele continua válido até expirar.
- A unicidade do nome de um sistema não distingue maiúsculas de minúsculas nem acentos (o MySQL compara assim com o agrupamento padrão): "Loja" e "loja" contam como o mesmo nome.
- Corrigir a URL do webhook do Discord exige reiniciar o `alertas`. Com um webhook errado ou apagado (erro 4xx permanente), os alertas esperam na fila, em ordem, atrás do que está falhando, e o envio é tentado de novo no intervalo máximo (60 s) até a URL ser corrigida e o `alertas` reiniciado. Nada se perde, mas nada é enviado nesse meio tempo.
- A senha do administrador do Grafana, vinda do `.env`, só vale na criação do volume do Grafana. Depois disso, mudar o `.env` não muda a senha (use `docker compose down -v` ou o próprio Grafana).
- As credenciais do MySQL (`MYSQL_USUARIO`, `MYSQL_SENHA`, `MYSQL_SENHA_ROOT`) também só valem na criação do volume do MySQL, quando `infra/mysql/criar-esquemas.sh` roda (uma única vez). Mudá-las depois no `.env` faz a `central` e o `alertas` falharem com "Access denied" (e o teste de saúde do MySQL, que usa a senha de root, também). `docker compose down -v` recomeça do zero, mas apaga todos os dados.
- O Prometheus coleta só a `central`: o `verificador` e o `alertas` não exportam métricas.
- A imagem `apache/kafka-native` é marcada como experimental por quem a mantém.
- As portas ficam presas a `127.0.0.1`, e `/q/metrics` e `/q/health` são públicos nesse endereço (sem login).
- O Grafana roda com os plugins embutidos desligados, para caber na memória; só o Prometheus está disponível como fonte de dados.
- Não há alta disponibilidade: um nó de Kafka, um de MySQL e um de cada serviço.

## Testes

Testes unitários e de integração (usam MySQL e Kafka reais, subidos pelo Quarkus Dev Services). Exigem Java 25 e Docker. O teste da `central` que pausa o Kafka afeta só o contêiner do Dev Services (identificado pelo rótulo do Testcontainers), então um ambiente do Compose em uso não é pausado. Mesmo assim, a suíte sobe vários contêineres e consome memória: em uma máquina de 5 GB, pare o ambiente antes (`docker compose down`).

```bash
docker compose down
./mvnw verify
```

Teste de ponta a ponta, com o ambiente no ar (precisa de `curl` e `jq`). Ele faz login, derruba sistemas, confere os incidentes, para e religa o `alertas` e consulta o Prometheus. Deixa o ambiente no ar e religa o que derrubou, mesmo se falhar:

```bash
cp .env.example .env
docker compose up -d --build --wait
./scripts/teste-completo.sh
```

O GitHub Actions ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)) executa os dois a cada `push` e `pull_request`: primeiro `./mvnw -B verify`, depois o ambiente completo com o script de ponta a ponta.

## Estrutura do repositório

```
contratos/      registros dos eventos trocados pelos serviços
verificador/    consulta HTTP e publicação dos resultados
central/        cadastro, outbox, incidentes, API e páginas
alertas/        consumo de incidentes e envio dos alertas
sistemas-demo/  três sistemas simulados
infra/          configuração do MySQL, Prometheus e Grafana
scripts/        teste de ponta a ponta
docs/design/    documento de design
docs/imagens/   capturas de tela e GIF deste README
```

## Licença

[MIT](LICENSE)
