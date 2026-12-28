package br.com.csr.poc.web;

import br.com.csr.poc.acesso.AutorizacaoService;
import br.com.csr.poc.acesso.ContextoAcesso;
import br.com.csr.poc.acesso.Decisao;
import br.com.csr.poc.acesso.Funcionalidade;
import br.com.csr.poc.acesso.Modulo;
import br.com.csr.poc.acesso.Seed;
import br.com.csr.poc.acesso.Usuario;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateInstance;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Apoio às telas: junta ao template os dados da sessão e as mensagens. */
@ApplicationScoped
public class Paginas {

    @Inject
    ContextoAcesso contexto;
    @Inject
    AutorizacaoService autorizacao;
    @Inject
    @Location("negado")
    Template negado;

    public TemplateInstance de(Template t) {
        return t.data("sessao", visao()).data("ok", contexto.ok() == null ? "" : contexto.ok())
                .data("erro", contexto.erro() == null ? "" : contexto.erro());
    }

    public VisaoSessao visao() {
        Usuario u = contexto.usuario();
        Set<String> permissoes = autorizacao.permissoesEfetivas(u);
        List<VisaoSessao.ItemMenu> menu = new ArrayList<>();
        for (Modulo m : Modulo.<Modulo>list("order by ordem")) {
            if (m.ativo && !m.fixo && m.rota != null && permissoes.contains(m.permissaoEntrada)) {
                menu.add(new VisaoSessao.ItemMenu(m.nome, m.descricao, m.rota));
            }
        }
        Set<String> flags = new HashSet<>();
        for (Funcionalidade f : Funcionalidade.values()) {
            if (autorizacao.flagLigada(f.codigo)) {
                flags.add(f.codigo);
            }
        }
        return new VisaoSessao(u.nome, u.login, menu, permissoes.contains(Seed.ADMIN_ACESSO),
                flags.contains(Funcionalidade.ASSISTENTE_CHAT.codigo), permissoes, flags,
                Integer.toHexString(String.valueOf(contexto.token()).hashCode()));
    }

    public Response negado(Decisao d) {
        String html = de(negado).data("mensagem", d.mensagem()).data("motivo", d.motivo().name()).render();
        return Response.status(403).type(MediaType.TEXT_HTML + ";charset=UTF-8").entity(html).build();
    }

    public static Response ir(String rota) {
        return Response.seeOther(URI.create(rota)).build();
    }

    public static Response irOk(String rota, String mensagem) {
        return ir(rota + "?ok=" + URLEncoder.encode(mensagem, StandardCharsets.UTF_8));
    }

    public static Response irErro(String rota, String mensagem) {
        return ir(rota + "?erro=" + URLEncoder.encode(mensagem, StandardCharsets.UTF_8));
    }
}
