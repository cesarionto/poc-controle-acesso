package br.com.perinity.poc.acesso;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import java.time.LocalDateTime;

@ApplicationScoped
public class TrilhaService {

    /** Transação própria: a negativa fica registrada mesmo que a operação em volta seja desfeita. */
    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void registrar(String login, String origem, String permissao, String recurso, boolean permitido, String motivo) {
        Trilha t = new Trilha();
        t.quando = LocalDateTime.now();
        t.login = login;
        t.origem = origem;
        t.permissao = permissao;
        t.recurso = recurso;
        t.permitido = permitido;
        t.motivo = motivo;
        t.persist();
    }
}
