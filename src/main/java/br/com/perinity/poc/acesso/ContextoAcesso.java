package br.com.perinity.poc.acesso;

import jakarta.enterprise.context.RequestScoped;

/**
 * Contexto confiável da requisição: montado pelo servidor a partir da sessão, nunca do que o cliente envia.
 * O acesso é só por métodos: em bean com escopo de requisição, quem injeta recebe um proxy, e campo
 * público lido direto no proxy seria compartilhado entre requisições.
 */
@RequestScoped
public class ContextoAcesso {
    private Usuario usuario;
    private String token;
    private String ok;
    private String erro;

    public Usuario usuario() {
        return usuario;
    }

    public String token() {
        return token;
    }

    public String ok() {
        return ok;
    }

    public String erro() {
        return erro;
    }

    public void identificar(Usuario usuario, String token) {
        this.usuario = usuario;
        this.token = token;
    }

    public void mensagens(String ok, String erro) {
        this.ok = ok;
        this.erro = erro;
    }
}
