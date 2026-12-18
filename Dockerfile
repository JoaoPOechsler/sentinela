# syntax=docker/dockerfile:1.7
# Imagem única para os serviços Java. O módulo vem do argumento MODULO:
#   docker build --build-arg MODULO=central .
#
# A etapa de construção não depende de MODULO: compila todos os módulos uma vez e
# as quatro imagens reaproveitam o mesmo resultado (cache do BuildKit). As dependências
# do Maven ficam num cache do BuildKit entre construções.

FROM maven:3.9.11-eclipse-temurin-25-noble AS construcao
WORKDIR /fonte
ENV MAVEN_OPTS="-Xmx512m -XX:+UseSerialGC"
COPY pom.xml ./
COPY contratos/pom.xml contratos/
COPY verificador/pom.xml verificador/
COPY central/pom.xml central/
COPY alertas/pom.xml alertas/
COPY sistemas-demo/pom.xml sistemas-demo/
COPY contratos/src contratos/src
COPY verificador/src verificador/src
COPY central/src central/src
COPY alertas/src alertas/src
COPY sistemas-demo/src sistemas-demo/src
RUN --mount=type=cache,target=/root/.m2/repository \
    mvn -B -q -DskipTests package

FROM eclipse-temurin:25.0.5.1_2-jre-noble
ARG MODULO
RUN test -n "$MODULO" || (echo "Informe o módulo: --build-arg MODULO=<nome>" >&2; exit 1)
# Verificação de saúde sem curl: pede /q/health/ready pela porta local e exige HTTP 200
COPY --chmod=755 <<'SCRIPT' /usr/local/bin/saude
#!/bin/bash
exec 3<>/dev/tcp/127.0.0.1/8080 || exit 1
printf 'GET /q/health/ready HTTP/1.0\r\nHost: localhost\r\n\r\n' >&3
read -r -t 5 linha <&3 && [[ "$linha" == *" 200 "* ]]
SCRIPT
WORKDIR /app
COPY --from=construcao --chown=1000:1000 /fonte/${MODULO}/target/quarkus-app/ /app/
# Usuário sem privilégios (já existe na imagem base: ubuntu, uid 1000)
USER 1000
EXPOSE 8080
# Memória: coletor serial, só o compilador C1, pilhas e cache de código menores, cabeçalhos
# compactos e heap que devolve memória ao sistema. O -Xmx de cada serviço vem de JAVA_OPTS.
# Memória direta (Netty/Vert.x e buffers de socket): uso medido perto de 1 MB; teto de 32 MB, que
# cabe na folga de todos os limites. Falta de memória direta não aciona ExitOnOutOfMemoryError.
ENV MALLOC_ARENA_MAX=2 \
    JAVA_OPTS_PADRAO="-XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:CICompilerCount=1 -Xss256k -XX:ReservedCodeCacheSize=32m -XX:MaxDirectMemorySize=32m -XX:+UseCompactObjectHeaders -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=20 -XX:-UsePerfData -XX:+ExitOnOutOfMemoryError -Djava.util.logging.manager=org.jboss.logmanager.LogManager"
HEALTHCHECK --interval=10s --timeout=6s --start-period=60s --retries=3 CMD ["/usr/local/bin/saude"]
ENTRYPOINT ["/bin/sh", "-c", "exec java $JAVA_OPTS_PADRAO $JAVA_OPTS -jar /app/quarkus-run.jar"]
