package br.com.perinity.poc.web;

import br.com.perinity.poc.acesso.AutorizacaoService;
import br.com.perinity.poc.acesso.ContextoAcesso;
import br.com.perinity.poc.acesso.Funcionalidade;
import br.com.perinity.poc.acesso.FuncionalidadeEstado;
import br.com.perinity.poc.acesso.Modulo;
import br.com.perinity.poc.acesso.Requer;
import br.com.perinity.poc.acesso.Seed;
import br.com.perinity.poc.acesso.TrilhaService;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import io.quarkus.qute.TemplateData;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.List;

/**
 * Tela oculta do operador Perinity: liga e desliga módulos e funcionalidades da instalação.
 * Não tem link em nenhum menu e exige uma permissão restrita ao fornecedor.
 * Substitui o servidor de licenças: o estado fica no banco.
 */
@Path("/plataforma/modulos")
@Produces(MediaType.TEXT_HTML + ";charset=UTF-8")
@Requer(Seed.PLATAFORMA)
public class PlataformaResource {

    private static final String ROTA = "/plataforma/modulos";

    @Inject
    @Location("plataforma/modulos")
    Template tela;
    @Inject
    Paginas paginas;
    @Inject
    ContextoAcesso contexto;
    @Inject
    AutorizacaoService autorizacao;
    @Inject
    TrilhaService trilha;

    @GET
    public String ver() {
        List<LinhaFlag> flags = new ArrayList<>();
        for (Funcionalidade f : Funcionalidade.values()) {
            FuncionalidadeEstado e = FuncionalidadeEstado.findById(f.codigo);
            flags.add(new LinhaFlag(f, e != null && e.ligada, autorizacao.flagLigada(f.codigo)));
        }
        return paginas.de(tela).data("modulos", Modulo.list("order by ordem")).data("flags", flags).render();
    }

    @POST
    @Path("/{codigo}/alternar")
    @Transactional
    public Response alternarModulo(@PathParam("codigo") String codigo) {
        Modulo m = Modulo.findById(codigo);
        if (m == null || m.fixo) {
            return Paginas.irErro(ROTA, "Este módulo não pode ser alterado.");
        }
        if (!m.ativo) {
            for (String dep : m.dependencias()) {
                Modulo d = Modulo.findById(dep);
                if (d == null || !d.ativo) {
                    return Paginas.irErro(ROTA, m.nome + " depende de " + (d == null ? dep : d.nome) + ". Ligue-o antes.");
                }
            }
        } else {
            for (Modulo outro : Modulo.<Modulo>listAll()) {
                if (outro.ativo && outro.dependencias().contains(m.codigo)) {
                    return Paginas.irErro(ROTA, outro.nome + " depende de " + m.nome + ". Desligue-o antes.");
                }
            }
        }
        m.ativo = !m.ativo;
        trilha.registrar(contexto.usuario().login, "OPERADOR", Seed.PLATAFORMA,
                "módulo " + m.codigo + " -> " + (m.ativo ? "ligado" : "desligado"), true, "PERMITIDO");
        return Paginas.irOk(ROTA, "Módulo " + m.nome + (m.ativo ? " ligado." : " desligado."));
    }

    @POST
    @Path("/funcionalidades/{codigo}/alternar")
    @Transactional
    public Response alternarFlag(@PathParam("codigo") String codigo) {
        Funcionalidade f = Funcionalidade.porCodigo(codigo);
        FuncionalidadeEstado e = FuncionalidadeEstado.findById(codigo);
        if (f == null || e == null) {
            return Paginas.irErro(ROTA, "Funcionalidade fora do catálogo.");
        }
        if (!e.ligada && !f.estagio.podeLigar) {
            trilha.registrar(contexto.usuario().login, "OPERADOR", Seed.PLATAFORMA,
                    "funcionalidade " + codigo + " -> ligar", false, "NAO_HOMOLOGADA");
            return Paginas.irErro(ROTA, "Funcionalidade não homologada não pode ser ligada em cliente.");
        }
        e.ligada = !e.ligada;
        trilha.registrar(contexto.usuario().login, "OPERADOR", Seed.PLATAFORMA,
                "funcionalidade " + codigo + " -> " + (e.ligada ? "ligada" : "desligada"), true, "PERMITIDO");
        return Paginas.irOk(ROTA, f.nome + (e.ligada ? " ligada." : " desligada."));
    }

    @TemplateData
    public static class LinhaFlag {
        public final String codigo;
        public final String nome;
        public final String descricao;
        public final String modulo;
        public final String estagio;
        public final boolean podeLigar;
        public final boolean ligada;
        public final boolean emEfeito;

        LinhaFlag(Funcionalidade f, boolean ligada, boolean emEfeito) {
            this.codigo = f.codigo;
            this.nome = f.nome;
            this.descricao = f.descricao;
            this.modulo = f.modulo;
            this.estagio = f.estagio.rotulo;
            this.podeLigar = f.estagio.podeLigar;
            this.ligada = ligada;
            this.emEfeito = emEfeito;
        }
    }
}
