-- Eventos de incidente que já geraram alerta; o instante fica em UTC, com precisão de microssegundos.

CREATE TABLE alerta_enviado (
    evento_id CHAR(36) NOT NULL,
    enviado_em DATETIME(6) NOT NULL,
    PRIMARY KEY (evento_id)
);
