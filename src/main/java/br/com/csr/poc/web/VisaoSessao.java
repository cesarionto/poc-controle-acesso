package br.com.csr.poc.web;

import io.quarkus.qute.TemplateData;
import java.util.List;
import java.util.Set;

/** O que as telas sabem sobre a pessoa logada. Serve só para mostrar ou esconder; não é barreira. */
@TemplateData
public class VisaoSessao {
    public final String nome;
    public final String login;
    public final List<ItemMenu> menu;
    public final boolean admin;
    public final boolean chat;
    /** Rótulo curto da sessão do provedor: separa a conversa do chat guardada no navegador. */
    public final String chave;
    private final Set<String> permissoes;
    private final Set<String> flags;

    public VisaoSessao(String nome, String login, List<ItemMenu> menu, boolean admin, boolean chat,
            Set<String> permissoes, Set<String> flags, String chave) {
        this.chave = chave;
        this.nome = nome;
        this.login = login;
        this.menu = menu;
        this.admin = admin;
        this.chat = chat;
        this.permissoes = permissoes;
        this.flags = flags;
    }

    public boolean pode(String permissao) {
        return permissoes.contains(permissao);
    }

    public boolean flag(String codigo) {
        return flags.contains(codigo);
    }

    @TemplateData
    public static class ItemMenu {
        public final String nome;
        public final String descricao;
        public final String rota;

        public ItemMenu(String nome, String descricao, String rota) {
            this.nome = nome;
            this.descricao = descricao;
            this.rota = rota;
        }
    }
}
