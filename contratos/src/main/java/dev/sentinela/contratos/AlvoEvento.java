package dev.sentinela.contratos;

/** Sistema monitorado. A remoção é publicada como mensagem de valor nulo com a chave do sistema. */
public record AlvoEvento(String id, String nome, String url) {
}
