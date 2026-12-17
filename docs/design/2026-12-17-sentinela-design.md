# Sentinela: central de saúde de sistemas

Status: aprovado em 2026-12-17
"Sentinela" é um nome provisório.

## Intenção

Projeto de estudo sobre monitoramento e arquitetura orientada a eventos, em
Java, Quarkus e MySQL, com Kafka e Grafana.

Quem visita o repositório precisa entender o
valor pelo README em cerca de um minuto e conseguir rodar tudo sozinho.

## Objetivos

- Verificar sistemas HTTP periodicamente e mostrar quem está no ar.
- Abrir e fechar incidentes automaticamente e alertar sobre eles.
- Dar ao Kafka uma função real e demonstrável.
- Subir o ambiente inteiro com `docker compose up`.

## Fora do escopo

- Kubernetes, rastreamento distribuído e hospedagem na nuvem.
- Vários usuários, papéis e recuperação de senha.
- Verificações que não sejam HTTP.

## O que não pode acontecer

- Dados ou endereços de sistemas reais no repositório.
- Senhas ou tokens no histórico do Git.
- README prometer algo que o projeto não faz.

## Restrições

- Máquina de desenvolvimento com 5 GB de RAM: meta de até 2 GB para o conjunto,
  com limite de memória por contêiner. O valor será medido, não presumido.
- Rodar só com Docker: Java e Maven não precisam estar instalados (Maven Wrapper
  e construção das imagens dentro do Docker).

## Abordagens

1. **Uma aplicação com Kafka interno.** Simples e leve, mas o Kafka fica
   decorativo.
2. **Três serviços ligados pelo Kafka (seguida).** O Kafka isola falhas: com o
   serviço de alertas parado, os eventos esperam. Custa mais código e configuração.
3. **A opção 2 com Kubernetes e rastreamento.** Pesada demais para a máquina.

A opção 2 foi a escolhida.

## Arquitetura

    sistemas <--HTTP-- verificador --resultados--> Kafka --> central --> MySQL
                            ^                       |  ^        |
                            +----- alvos -----------+  +--------+
                                                    |   alvos e incidentes
                                                    +--> alertas --> Discord

    Prometheus coleta métricas dos serviços --> Grafana

| Parte | Responsabilidade |
|---|---|
| `verificador` | Consulta os sistemas e publica os resultados. Sem banco. |
| `central` | Cadastro, login, incidentes, API e página de status. |
| `alertas` | Consome incidentes e envia os alertas. |
| `sistemas-demo` | Simula três sistemas que podem ser derrubados e religados. |

### Tópicos

| Tópico | Conteúdo | Chave |
|---|---|---|
| `alvos` | Cadastro atual dos sistemas (compactado) | id do sistema |
| `resultados` | Cada verificação: horário, sucesso, status e tempo | id do sistema |
| `incidentes` | Abertura e encerramento | id do sistema |

O `verificador` remonta a lista de sistemas lendo `alvos` ao iniciar.

## Regras

- Verificação a cada 15 segundos, com tempo limite de 5 segundos.
- Sucesso é resposta HTTP 2xx ou 3xx dentro do limite.
- Três falhas seguidas abrem um incidente; um sucesso o encerra.
- Há no máximo um incidente aberto por sistema.
- Sem resultados por 60 segundos, o sistema aparece como "sem dados", nunca
  como "no ar".
- Disponibilidade é a porcentagem de verificações com sucesso nas últimas 24 horas.
- Resultados individuais são apagados após 7 dias; incidentes são mantidos.

## Confiabilidade

- O incidente e seu evento são gravados na mesma transação do MySQL; um processo
  publica os eventos pendentes no Kafka (padrão outbox).
- A entrega é "pelo menos uma vez". Cada evento tem um identificador, e `alertas`
  registra os já enviados. Uma queda entre o envio e o registro ainda pode
  repetir um alerta; o README deve dizer isso.
- Falha no Discord gera novas tentativas com intervalo crescente.
- Sem Discord configurado, o alerta aparece no log e a demonstração funciona.

## Telas

**Página de status (pública, somente leitura)**, atualizada sem recarregar:

    SENTINELA                               2 de 3 no ar
    ----------------------------------------------------
    [no ar]  Loja          84 ms     99,9% em 24 h
    [FORA]   Pagamentos    --        há 2 min
    [no ar]  Estoque       120 ms    100% em 24 h

    Incidentes
    Pagamentos   aberto às 14:32   em andamento
    Loja         ontem 09:10       durou 4 min

**Administração (com login):** cadastrar, editar e remover sistemas; derrubar e
religar os sistemas de demonstração.

**Grafana:** painel criado automaticamente, com estado atual, tempo de resposta,
disponibilidade e incidentes.

## Segurança

- Um administrador, com senha definida em variável de ambiente e guardada com hash.
- Só o administrador cadastra endereços, pois o servidor os acessa.
- O repositório traz `.env.example`; o `.env` fica fora do Git.
- As portas do ambiente ficam restritas à própria máquina.

## Testes

- Unitários: regras de abertura e encerramento de incidentes.
- Integração, com MySQL e Kafka reais: fluxo do resultado ao alerta, evento
  repetido e retomada do serviço de alertas.
- GitHub Actions executa tudo a cada alteração.

## README

- O que é, em uma frase, seguido do GIF da demonstração.
- Como rodar, diagrama e capturas de tela.
- Decisões técnicas e limitações conhecidas.
- Roteiro "derrube o serviço de alertas e veja que nada se perde".
- Em português, com um resumo em inglês.

## Pronto quando

- Um clone limpo sobe com `docker compose up` após copiar o `.env.example`.
- Derrubar um sistema de demonstração abre um incidente em até 75 segundos.
- Com `alertas` parado, um incidente aberto gera alerta quando o serviço volta.
- Os testes passam no GitHub Actions.

## A cargo de quem constrói

Versões de Java e Quarkus (compatíveis entre si e conferidas no planejamento),
estrutura de pacotes, esquema das tabelas e visual das páginas.
