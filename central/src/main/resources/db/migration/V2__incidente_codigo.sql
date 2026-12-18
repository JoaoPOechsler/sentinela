-- O evento de incidente identifica o incidente por UUID; o id numérico continua como chave.
-- A tabela ainda está vazia nesta versão, então a coluna nova não precisa de preenchimento.
ALTER TABLE incidente
    ADD COLUMN codigo CHAR(36) NOT NULL,
    ADD UNIQUE INDEX uk_incidente_codigo (codigo),
    -- no máximo um incidente aberto por sistema, garantido pelo banco
    ADD COLUMN aberto_sistema_id CHAR(36)
        GENERATED ALWAYS AS (IF(encerrado_em IS NULL, sistema_id, NULL)) STORED,
    ADD UNIQUE INDEX uk_incidente_um_aberto (aberto_sistema_id);
