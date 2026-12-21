package br.com.perinity.poc.vendas;

import br.com.perinity.poc.acesso.AutorizacaoService;
import br.com.perinity.poc.acesso.Funcionalidade;
import br.com.perinity.poc.acesso.RegraException;
import br.com.perinity.poc.acesso.Usuario;
import br.com.perinity.poc.clientes.Cliente;
import br.com.perinity.poc.produtos.Produto;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** Regra da venda, usada tanto pela tela quanto pela assistente. */
@ApplicationScoped
public class VendaService {

    @Inject
    AutorizacaoService autorizacao;

    /**
     * Cria (id nulo) ou altera uma venda: calcula o total e movimenta o estoque.
     *
     * @param itens produtoId -> quantidade
     */
    @Transactional
    public Venda salvar(Long id, Usuario autor, Long clienteId, Map<Long, Integer> itens, BigDecimal descontoPct) {
        Cliente cliente = clienteId == null ? null : Cliente.findById(clienteId);
        if (cliente == null) {
            throw new RegraException("Selecione um cliente.");
        }
        if (itens == null || itens.isEmpty()) {
            throw new RegraException("Inclua ao menos um produto.");
        }
        Venda v;
        if (id == null) {
            v = new Venda();
            v.vendedor = Usuario.findById(autor.id);
            v.data = LocalDateTime.now();
        } else {
            v = Venda.findById(id);
            if (v == null) {
                throw new RegraException("Venda não encontrada.");
            }
            devolverEstoque(v);
            v.itens.clear();
        }
        v.cliente = cliente;

        BigDecimal bruto = BigDecimal.ZERO;
        for (Map.Entry<Long, Integer> e : itens.entrySet()) {
            Produto p = Produto.findById(e.getKey());
            int qtd = e.getValue();
            if (p == null) {
                throw new RegraException("Produto não encontrado.");
            }
            if (qtd <= 0) {
                throw new RegraException("Quantidade inválida para " + p.nome + ".");
            }
            if (p.estoque < qtd) {
                throw new RegraException("Estoque insuficiente de " + p.nome + " (disponível: " + p.estoque + ").");
            }
            p.estoque -= qtd;
            ItemVenda item = new ItemVenda();
            item.venda = v;
            item.produto = p;
            item.quantidade = qtd;
            item.precoUnitario = p.preco;
            v.itens.add(item);
            bruto = bruto.add(item.subtotal());
        }

        // O desconto só existe se a flag estiver ligada; fora disso é ignorado no servidor.
        BigDecimal desconto = BigDecimal.ZERO;
        if (autorizacao.flagLigada(Funcionalidade.VENDAS_DESCONTO.codigo) && descontoPct != null) {
            if (descontoPct.signum() < 0 || descontoPct.compareTo(BigDecimal.valueOf(100)) > 0) {
                throw new RegraException("O desconto deve ficar entre 0 e 100%.");
            }
            desconto = descontoPct;
        }
        v.descontoPct = desconto;
        BigDecimal fator = BigDecimal.ONE.subtract(desconto.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP));
        v.total = bruto.multiply(fator).setScale(2, RoundingMode.HALF_UP);
        v.persist();
        return v;
    }

    @Transactional
    public void excluir(Long id) {
        Venda v = Venda.findById(id);
        if (v == null) {
            throw new RegraException("Venda não encontrada.");
        }
        devolverEstoque(v);
        v.delete();
    }

    private void devolverEstoque(Venda v) {
        for (ItemVenda i : v.itens) {
            i.produto.estoque += i.quantidade;
        }
    }

    public static Map<Long, Integer> itens(java.util.List<String> produtoIds, java.util.List<String> quantidades) {
        Map<Long, Integer> r = new LinkedHashMap<>();
        if (produtoIds == null || quantidades == null) {
            return r;
        }
        for (int i = 0; i < produtoIds.size() && i < quantidades.size(); i++) {
            String pid = produtoIds.get(i);
            String q = quantidades.get(i);
            if (pid == null || pid.isBlank() || q == null || q.isBlank()) {
                continue;
            }
            try {
                r.merge(Long.parseLong(pid.trim()), Integer.parseInt(q.trim()), Integer::sum);
            } catch (NumberFormatException e) {
                throw new RegraException("Quantidade inválida.");
            }
        }
        return r;
    }
}
