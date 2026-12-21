package br.com.perinity.poc.audara;

import br.com.perinity.poc.acesso.Decisao;
import br.com.perinity.poc.acesso.Usuario;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Uma capacidade da assistente. Cada ferramenta declara a permissão do catálogo que exige;
 * a assistente não tem permissão própria, usa a da pessoa.
 */
public class Ferramenta {

    public enum Efeito {
        LEITURA,
        /** Nunca grava direto: vira um cartão de aprovação para a pessoa confirmar. */
        ESCRITA
    }

    public interface Execucao {
        Object rodar(Usuario usuario, JsonNode args, Decisao decisao);
    }

    public interface Resumo {
        CartaoAprovacao montar(JsonNode args);
    }

    public final String nome;
    public final String descricao;
    public final String permissao;
    public final Efeito efeito;
    public final ObjectNode parametros;
    public final Execucao execucao;
    public final Resumo resumo;

    public Ferramenta(String nome, String descricao, String permissao, Efeito efeito, ObjectNode parametros,
            Execucao execucao, Resumo resumo) {
        this.nome = nome;
        this.descricao = descricao;
        this.permissao = permissao;
        this.efeito = efeito;
        this.parametros = parametros;
        this.execucao = execucao;
        this.resumo = resumo;
    }
}
