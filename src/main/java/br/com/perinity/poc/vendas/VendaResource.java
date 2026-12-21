package br.com.perinity.poc.vendas;

import br.com.perinity.poc.acesso.AutorizacaoService;
import br.com.perinity.poc.acesso.ContextoAcesso;
import br.com.perinity.poc.acesso.Decisao;
import br.com.perinity.poc.acesso.Decisao.Origem;
import br.com.perinity.poc.acesso.RegraException;
import br.com.perinity.poc.acesso.Requer;
import br.com.perinity.poc.clientes.Cliente;
import br.com.perinity.poc.produtos.Produto;
import br.com.perinity.poc.web.Paginas;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import jakarta.inject.Inject;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.math.BigDecimal;
import java.util.List;

@Path("/vendas")
@Produces(MediaType.TEXT_HTML + ";charset=UTF-8")
public class VendaResource {

    @Inject
    @Location("vendas/lista")
    Template lista;
    @Inject
    @Location("vendas/form")
    Template form;
    @Inject
    Paginas paginas;
    @Inject
    ContextoAcesso contexto;
    @Inject
    AutorizacaoService autorizacao;
    @Inject
    VendaService vendas;

    @GET
    @Requer("vendas.venda.ver")
    public String listar() {
        // O filtro já garantiu a permissão; aqui se aplica o escopo devolvido pela decisão.
        Decisao d = autorizacao.avaliar(contexto.usuario(), "vendas.venda.ver", null, Origem.PESSOA);
        List<Venda> lst = d.somenteProprios()
                ? Venda.list("vendedor.id = ?1 order by data desc", contexto.usuario().id)
                : Venda.list("order by data desc");
        return paginas.de(lista).data("vendas", lst).data("somenteProprios", d.somenteProprios()).render();
    }

    @GET
    @Path("/nova")
    @Requer("vendas.venda.criar")
    public Response nova() {
        return formulario(new Venda(), "/vendas");
    }

    @POST
    @Requer("vendas.venda.criar")
    public Response criar(@FormParam("clienteId") Long clienteId, @FormParam("produtoId") List<String> produtoIds,
            @FormParam("quantidade") List<String> quantidades, @FormParam("desconto") String desconto) {
        try {
            vendas.salvar(null, contexto.usuario(), clienteId, VendaService.itens(produtoIds, quantidades), numero(desconto));
            return Paginas.irOk("/vendas", "Venda registrada.");
        } catch (RegraException e) {
            return Paginas.irErro("/vendas/nova", e.getMessage());
        }
    }

    @GET
    @Path("/{id}/editar")
    @Requer("vendas.venda.editar")
    public Response editar(@PathParam("id") Long id) {
        Venda v = Venda.findById(id);
        if (v == null) {
            return Paginas.irErro("/vendas", "Venda não encontrada.");
        }
        Decisao d = noAlcance(v, "vendas.venda.editar");
        if (!d.permitido()) {
            return paginas.negado(d);
        }
        return formulario(v, "/vendas/" + id);
    }

    @POST
    @Path("/{id}")
    @Requer("vendas.venda.editar")
    public Response salvar(@PathParam("id") Long id, @FormParam("clienteId") Long clienteId,
            @FormParam("produtoId") List<String> produtoIds, @FormParam("quantidade") List<String> quantidades,
            @FormParam("desconto") String desconto) {
        Venda v = Venda.findById(id);
        if (v == null) {
            return Paginas.irErro("/vendas", "Venda não encontrada.");
        }
        Decisao d = noAlcance(v, "vendas.venda.editar");
        if (!d.permitido()) {
            return paginas.negado(d);
        }
        try {
            vendas.salvar(id, contexto.usuario(), clienteId, VendaService.itens(produtoIds, quantidades), numero(desconto));
            return Paginas.irOk("/vendas", "Venda alterada.");
        } catch (RegraException e) {
            return Paginas.irErro("/vendas/" + id + "/editar", e.getMessage());
        }
    }

    @POST
    @Path("/{id}/excluir")
    @Requer("vendas.venda.excluir")
    public Response excluir(@PathParam("id") Long id) {
        Venda v = Venda.findById(id);
        if (v == null) {
            return Paginas.irErro("/vendas", "Venda não encontrada.");
        }
        Decisao d = noAlcance(v, "vendas.venda.excluir");
        if (!d.permitido()) {
            return paginas.negado(d);
        }
        vendas.excluir(id);
        return Paginas.irOk("/vendas", "Venda excluída e estoque devolvido.");
    }

    private Decisao noAlcance(Venda v, String permissao) {
        Decisao d = autorizacao.avaliar(contexto.usuario(), permissao, null, Origem.PESSOA);
        return autorizacao.conferirDono(contexto.usuario(), d, v.vendedor.id, permissao, Origem.PESSOA, "venda " + v.id);
    }

    /** A venda usa dados de Clientes e Produtos: a pessoa precisa poder vê-los. */
    private Response formulario(Venda v, String acao) {
        for (String p : List.of("clientes.cliente.ver", "produtos.produto.ver")) {
            Decisao d = autorizacao.decidir(contexto.usuario(), p, Origem.PESSOA, "formulário de venda");
            if (!d.permitido()) {
                return Paginas.irErro("/vendas", "Para registrar vendas é preciso poder ver clientes e produtos.");
            }
        }
        List<ItemLinha> itens = new java.util.ArrayList<>();
        for (ItemVenda i : v.itens) {
            itens.add(new ItemLinha(i.produto.id, i.quantidade));
        }
        if (itens.isEmpty()) {
            itens.add(new ItemLinha(0L, 1));
        }
        return Response.ok(paginas.de(form).data("venda", v).data("acao", acao).data("nova", v.id == null)
                .data("clienteId", v.cliente == null ? 0L : v.cliente.id).data("itens", itens)
                .data("clientes", Cliente.list("order by nome"))
                .data("produtos", Produto.list("order by nome")).render()).build();
    }

    private BigDecimal numero(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(s.trim().replace(",", "."));
        } catch (NumberFormatException e) {
            throw new RegraException("Desconto inválido.");
        }
    }

    @io.quarkus.qute.TemplateData
    public static class ItemLinha {
        public final Long produtoId;
        public final int quantidade;

        ItemLinha(Long produtoId, int quantidade) {
            this.produtoId = produtoId;
            this.quantidade = quantidade;
        }
    }
}
