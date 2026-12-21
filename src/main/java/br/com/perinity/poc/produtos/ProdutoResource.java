package br.com.perinity.poc.produtos;

import br.com.perinity.poc.acesso.Requer;
import br.com.perinity.poc.vendas.ItemVenda;
import br.com.perinity.poc.web.Paginas;
import io.quarkus.qute.Location;
import io.quarkus.qute.Template;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.FormParam;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Path("/produtos")
@Produces(MediaType.TEXT_HTML + ";charset=UTF-8")
public class ProdutoResource {

    @Inject
    @Location("produtos/lista")
    Template lista;
    @Inject
    @Location("produtos/form")
    Template form;
    @Inject
    Paginas paginas;

    @GET
    @Requer("produtos.produto.ver")
    public String listar() {
        return paginas.de(lista).data("produtos", Produto.list("order by nome")).render();
    }

    /** Depende de uma flag ainda em desenvolvimento: o servidor recusa mesmo que alguém digite a URL. */
    @GET
    @Path("/exportar")
    @Produces("text/csv;charset=UTF-8")
    @Requer(value = "produtos.produto.ver", flag = "produtos.exportar_csv")
    public String exportar() {
        StringBuilder sb = new StringBuilder("id;nome;preco;estoque\n");
        List<Produto> todos = Produto.list("order by nome");
        for (Produto p : todos) {
            sb.append(p.id).append(';').append(p.nome).append(';').append(p.preco).append(';').append(p.estoque).append('\n');
        }
        return sb.toString();
    }

    @GET
    @Path("/novo")
    @Requer("produtos.produto.criar")
    public String novo() {
        return paginas.de(form).data("produto", new Produto()).data("acao", "/produtos").render();
    }

    @POST
    @Transactional
    @Requer("produtos.produto.criar")
    public Response criar(@FormParam("nome") String nome, @FormParam("descricao") String descricao,
            @FormParam("preco") String preco, @FormParam("estoque") String estoque) {
        Produto p = new Produto();
        String erro = preencher(p, nome, descricao, preco, estoque);
        if (erro != null) {
            return Paginas.irErro("/produtos/novo", erro);
        }
        p.persist();
        return Paginas.irOk("/produtos", "Produto criado.");
    }

    @GET
    @Path("/{id}/editar")
    @Requer("produtos.produto.editar")
    public Response editar(@PathParam("id") Long id) {
        Produto p = Produto.findById(id);
        if (p == null) {
            return Paginas.irErro("/produtos", "Produto não encontrado.");
        }
        return Response.ok(paginas.de(form).data("produto", p).data("acao", "/produtos/" + id).render()).build();
    }

    @POST
    @Path("/{id}")
    @Transactional
    @Requer("produtos.produto.editar")
    public Response salvar(@PathParam("id") Long id, @FormParam("nome") String nome,
            @FormParam("descricao") String descricao, @FormParam("preco") String preco,
            @FormParam("estoque") String estoque) {
        Produto p = Produto.findById(id);
        if (p == null) {
            return Paginas.irErro("/produtos", "Produto não encontrado.");
        }
        Produto rascunho = new Produto();
        String erro = preencher(rascunho, nome, descricao, preco, estoque);
        if (erro != null) {
            return Paginas.irErro("/produtos/" + id + "/editar", erro);
        }
        p.nome = rascunho.nome;
        p.descricao = rascunho.descricao;
        p.preco = rascunho.preco;
        p.estoque = rascunho.estoque;
        return Paginas.irOk("/produtos", "Produto alterado.");
    }

    @POST
    @Path("/{id}/excluir")
    @Transactional
    @Requer("produtos.produto.excluir")
    public Response excluir(@PathParam("id") Long id) {
        Produto p = Produto.findById(id);
        if (p == null) {
            return Paginas.irErro("/produtos", "Produto não encontrado.");
        }
        if (ItemVenda.count("produto", p) > 0) {
            return Paginas.irErro("/produtos", "Este produto aparece em vendas e não pode ser excluído.");
        }
        p.delete();
        return Paginas.irOk("/produtos", "Produto excluído.");
    }

    public static String preencher(Produto p, String nome, String descricao, String preco, String estoque) {
        if (nome == null || nome.isBlank()) {
            return "Informe o nome.";
        }
        try {
            p.preco = new BigDecimal(preco.trim().replace(",", ".")).setScale(2, RoundingMode.HALF_UP);
            p.estoque = Integer.parseInt(estoque.trim());
        } catch (RuntimeException e) {
            return "Preço ou quantidade inválidos.";
        }
        if (p.preco.signum() < 0 || p.estoque < 0) {
            return "Preço e quantidade não podem ser negativos.";
        }
        p.nome = nome.trim();
        p.descricao = descricao;
        return null;
    }
}
