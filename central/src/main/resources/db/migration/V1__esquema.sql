-- Todos os instantes ficam em UTC, com precisão de microssegundos.

CREATE TABLE sistema (
    id CHAR(36) NOT NULL,
    nome VARCHAR(100) NOT NULL,
    url VARCHAR(2048) NOT NULL,
    falhas_seguidas INT NOT NULL DEFAULT 0,
    ultimo_resultado_em DATETIME(6) NULL,
    ultimo_sucesso BOOLEAN NULL,
    ultimo_tempo_ms BIGINT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_sistema_nome UNIQUE (nome)
);

CREATE TABLE resultado (
    evento_id CHAR(36) NOT NULL,
    sistema_id CHAR(36) NOT NULL,
    verificado_em DATETIME(6) NOT NULL,
    sucesso BOOLEAN NOT NULL,
    status_http INT NULL,
    tempo_ms BIGINT NOT NULL,
    PRIMARY KEY (evento_id),
    INDEX idx_resultado_sistema_tempo (sistema_id, verificado_em),
    INDEX idx_resultado_tempo (verificado_em)
);

CREATE TABLE incidente (
    id BIGINT NOT NULL AUTO_INCREMENT,
    sistema_id CHAR(36) NOT NULL,
    sistema_nome VARCHAR(100) NOT NULL,
    aberto_em DATETIME(6) NOT NULL,
    encerrado_em DATETIME(6) NULL,
    motivo VARCHAR(500) NULL,
    PRIMARY KEY (id),
    INDEX idx_incidente_sistema_encerrado (sistema_id, encerrado_em)
);

CREATE TABLE evento_pendente (
    id BIGINT NOT NULL AUTO_INCREMENT,
    topico VARCHAR(100) NOT NULL,
    chave VARCHAR(100) NOT NULL,
    conteudo MEDIUMTEXT NULL,
    criado_em DATETIME(6) NOT NULL,
    publicado_em DATETIME(6) NULL,
    PRIMARY KEY (id),
    INDEX idx_evento_publicado_id (publicado_em, id)
);

CREATE TABLE usuario (
    nome VARCHAR(100) NOT NULL,
    senha_hash VARCHAR(255) NOT NULL,
    papel VARCHAR(50) NOT NULL,
    PRIMARY KEY (nome)
);
