package br.com.csr.poc.cesinhaia;

import br.com.csr.poc.acesso.AutorizacaoService;
import br.com.csr.poc.acesso.Decisao;
import br.com.csr.poc.acesso.Decisao.Origem;
import br.com.csr.poc.acesso.RegraException;
import br.com.csr.poc.acesso.Usuario;
import br.com.csr.poc.cesinhaia.Ferramenta.Efeito;
import br.com.csr.poc.clientes.Cliente;
import br.com.csr.poc.produtos.Produto;
import br.com.csr.poc.produtos.ProdutoResource;
import br.com.csr.poc.vendas.ItemVenda;
import br.com.csr.poc.vendas.Venda;
import br.com.csr.poc.vendas.VendaService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Catálogo de capacidades da assistente e o filtro do que cada pessoa recebe. */
@ApplicationScoped
public class CatalogoFerramentas {

    @Inject
    ObjectMapper json;
    @Inject
    AutorizacaoService autorizacao;
    @Inject
    VendaService vendas;

    private final List<Ferramenta> todas = new ArrayList<>();

    @PostConstruct
    void montar() {
        todas.add(new Ferramenta("listar_clientes", "Lista os clientes cadastrados. Aceita um texto de busca pelo nome.",
                "clientes.cliente.ver", Efeito.LEITURA, params(p("busca", "STRING", "Parte do nome (opcional)")),
                this::listarClientes, null));
        todas.add(new Ferramenta("listar_produtos", "Lista os produtos com preço e quantidade em estoque.",
                "produtos.produto.ver", Efeito.LEITURA, params(p("busca", "STRING", "Parte do nome (opcional)")),
                this::listarProdutos, null));
        todas.add(new Ferramenta("listar_vendas", "Lista as vendas que a pessoa pode ver, com cliente, itens e total.",
                "vendas.venda.ver", Efeito.LEITURA, params(), this::listarVendas, null));
        todas.add(new Ferramenta("criar_cliente", "Propõe o cadastro de um cliente. A pessoa precisa aprovar.",
                "clientes.cliente.criar", Efeito.ESCRITA,
                params("nome", p("nome", "STRING", "Nome"), p("email", "STRING", "E-mail"),
                        p("telefone", "STRING", "Telefone"), p("cpfCnpj", "STRING", "CPF ou CNPJ")),
                this::criarCliente,
                a -> new CartaoAprovacao("Cadastrar cliente").campo("Nome", texto(a, "nome"))
                        .campo("E-mail", texto(a, "email")).campo("Telefone", texto(a, "telefone"))
                        .campo("CPF/CNPJ", texto(a, "cpfCnpj"))));
        todas.add(new Ferramenta("criar_produto", "Propõe o cadastro de um produto. A pessoa precisa aprovar.",
                "produtos.produto.criar", Efeito.ESCRITA,
                params("nome,preco,estoque", p("nome", "STRING", "Nome"), p("descricao", "STRING", "Descrição"),
                        p("preco", "NUMBER", "Preço unitário"), p("estoque", "INTEGER", "Quantidade em estoque")),
                this::criarProduto,
                a -> new CartaoAprovacao("Cadastrar produto").campo("Nome", texto(a, "nome"))
                        .campo("Descrição", texto(a, "descricao")).campo("Preço", precoLegivel(texto(a, "preco")))
                        .campo("Estoque", texto(a, "estoque"))));

        ObjectNode item = json.createObjectNode();
        item.put("type", "OBJECT");
        ObjectNode ip = item.putObject("properties");
        ip.set("produtoId", p("produtoId", "INTEGER", "Id do produto").get("produtoId"));
        ip.set("quantidade", p("quantidade", "INTEGER", "Quantidade").get("quantidade"));
        item.putArray("required").add("produtoId").add("quantidade");
        ObjectNode itens = json.createObjectNode();
        ObjectNode def = itens.putObject("itens");
        def.put("type", "ARRAY");
        def.put("description", "Produtos da venda");
        def.set("items", item);
        todas.add(new Ferramenta("registrar_venda",
                "Propõe o registro de uma venda para um cliente. Use os ids vindos de listar_clientes e listar_produtos. A pessoa precisa aprovar.",
                "vendas.venda.criar", Efeito.ESCRITA,
                params("clienteId,itens", p("clienteId", "INTEGER", "Id do cliente"), itens),
                this::registrarVenda, this::resumoVenda));
    }

    /**
     * Pré-checagem: a assistente só recebe as ferramentas que a pessoa poderia usar agora.
     * Evita oferecer o que não pode; a barreira de verdade é a decisão feita em cada chamada.
     */
    public List<Ferramenta> disponiveis(Usuario u) {
        List<Ferramenta> r = new ArrayList<>();
        for (Ferramenta f : todas) {
            if (autorizacao.avaliar(u, f.permissao, null, Origem.PESSOA_COM_CESINHAIA).permitido()) {
                r.add(f);
            }
        }
        return r;
    }

    public List<Ferramenta> todas() {
        return todas;
    }

    public Ferramenta porNome(String nome) {
        return todas.stream().filter(f -> f.nome.equals(nome)).findFirst().orElse(null);
    }

    // ---------- leituras ----------

    private Object listarClientes(Usuario u, JsonNode args, Decisao d) {
        String busca = texto(args, "busca");
        List<Cliente> lst = busca.isBlank() ? Cliente.list("order by nome")
                : Cliente.list("lower(nome) like ?1 order by nome", "%" + busca.toLowerCase() + "%");
        List<Map<String, Object>> r = new ArrayList<>();
        for (Cliente c : lst) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id);
            m.put("nome", c.nome);
            m.put("email", c.email);
            m.put("telefone", c.telefone);
            // Obrigação da decisão para a assistente: documento sai mascarado.
            m.put("cpfCnpj", mascarar(c.cpfCnpj));
            r.add(m);
        }
        return Map.of("clientes", r);
    }

    private Object listarProdutos(Usuario u, JsonNode args, Decisao d) {
        String busca = texto(args, "busca");
        List<Produto> lst = busca.isBlank() ? Produto.list("order by nome")
                : Produto.list("lower(nome) like ?1 order by nome", "%" + busca.toLowerCase() + "%");
        List<Map<String, Object>> r = new ArrayList<>();
        for (Produto p : lst) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", p.id);
            m.put("nome", p.nome);
            m.put("descricao", p.descricao);
            m.put("preco", p.preco);
            m.put("estoque", p.estoque);
            r.add(m);
        }
        return Map.of("produtos", r);
    }

    private Object listarVendas(Usuario u, JsonNode args, Decisao d) {
        // Mesmo filtro de escopo da tela: quem só alcança as próprias vendas só recebe as próprias.
        List<Venda> lst = d.somenteProprios() ? Venda.list("vendedor.id = ?1 order by data desc", u.id)
                : Venda.list("order by data desc");
        List<Map<String, Object>> r = new ArrayList<>();
        for (Venda v : lst) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", v.id);
            m.put("data", v.data.toString());
            m.put("cliente", v.cliente.nome);
            m.put("vendedor", v.vendedor.nome);
            m.put("total", v.total);
            List<String> itens = new ArrayList<>();
            for (ItemVenda i : v.itens) {
                itens.add(i.quantidade + " x " + i.produto.nome);
            }
            m.put("itens", itens);
            r.add(m);
        }
        return Map.of("vendas", r, "escopo", d.somenteProprios() ? "somente as vendas da própria pessoa" : "todas as vendas");
    }

    // ---------- escritas (rodam só depois da aprovação, dentro da transação de CesinhaIAService.confirmar) ----------

    Object criarCliente(Usuario u, JsonNode args, Decisao d) {
        if (texto(args, "nome").isBlank()) {
            throw new RegraException("Informe o nome do cliente.");
        }
        Cliente c = new Cliente();
        c.nome = texto(args, "nome");
        c.email = texto(args, "email");
        c.telefone = texto(args, "telefone");
        c.cpfCnpj = texto(args, "cpfCnpj");
        c.persist();
        return "Cliente \"" + c.nome + "\" cadastrado (id " + c.id + ").";
    }

    Object criarProduto(Usuario u, JsonNode args, Decisao d) {
        Produto p = new Produto();
        String erro = ProdutoResource.preencher(p, texto(args, "nome"), texto(args, "descricao"),
                texto(args, "preco"), texto(args, "estoque").isBlank() ? "0" : texto(args, "estoque"));
        if (erro != null) {
            throw new RegraException(erro);
        }
        p.persist();
        return "Produto \"" + p.nome + "\" cadastrado (id " + p.id + ").";
    }

    private Object registrarVenda(Usuario u, JsonNode args, Decisao d) {
        Venda v = vendas.salvar(null, u, args.path("clienteId").asLong(), itensDe(args), null);
        return "Venda " + v.id + " registrada. Total: " + moeda(v.total) + ".";
    }

    private CartaoAprovacao resumoVenda(JsonNode args) {
        Cliente c = Cliente.findById(args.path("clienteId").asLong());
        CartaoAprovacao cartao = new CartaoAprovacao("Registrar venda")
                .campo("Cliente", c == null ? "(não encontrado)" : c.nome);
        BigDecimal total = BigDecimal.ZERO;
        for (Map.Entry<Long, Integer> e : itensDe(args).entrySet()) {
            Produto p = Produto.findById(e.getKey());
            if (p == null) {
                cartao.campo("Item", "(produto " + e.getKey() + " não encontrado)");
                continue;
            }
            cartao.campo("Item", e.getValue() + " x " + p.nome);
            total = total.add(p.preco.multiply(BigDecimal.valueOf(e.getValue())));
        }
        return cartao.campo("Total", moeda(total));
    }

    private Map<Long, Integer> itensDe(JsonNode args) {
        Map<Long, Integer> r = new LinkedHashMap<>();
        for (JsonNode i : args.path("itens")) {
            r.merge(i.path("produtoId").asLong(), i.path("quantidade").asInt(), Integer::sum);
        }
        return r;
    }

    // ---------- apoio ----------

    private static String texto(JsonNode args, String campo) {
        JsonNode n = args == null ? null : args.get(campo);
        return n == null || n.isNull() ? "" : n.asText().trim();
    }

    private static String moeda(BigDecimal valor) {
        return java.text.NumberFormat.getCurrencyInstance(java.util.Locale.of("pt", "BR")).format(valor);
    }

    private static String precoLegivel(String valor) {
        try {
            return moeda(new BigDecimal(valor.replace(",", ".")));
        } catch (NumberFormatException e) {
            return valor;
        }
    }

    static String mascarar(String doc) {
        if (doc == null || doc.length() < 4) {
            return "***";
        }
        return "***" + doc.substring(doc.length() - 2);
    }

    private ObjectNode p(String nome, String tipo, String descricao) {
        ObjectNode n = json.createObjectNode();
        ObjectNode def = n.putObject(nome);
        def.put("type", tipo);
        def.put("description", descricao);
        return n;
    }

    private ObjectNode params(ObjectNode... props) {
        return params("", props);
    }

    private ObjectNode params(String obrigatorios, ObjectNode... props) {
        ObjectNode schema = json.createObjectNode();
        schema.put("type", "OBJECT");
        ObjectNode properties = schema.putObject("properties");
        for (ObjectNode prop : props) {
            properties.setAll(prop);
        }
        if (!obrigatorios.isBlank()) {
            ArrayNode req = schema.putArray("required");
            for (String o : obrigatorios.split(",")) {
                req.add(o);
            }
        }
        return schema;
    }
}
