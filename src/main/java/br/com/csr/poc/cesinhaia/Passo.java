package br.com.csr.poc.cesinhaia;

/**
 * Uma linha do passo a passo de um turno da assistente: o que foi chamado, o resultado
 * e quanto demorou. O resumo cabe em uma linha; o detalhe aparece só quando a pessoa clica.
 * Nunca carrega segredo (a chave do Gemini não entra aqui).
 */
public class Passo {

    private static final int MAX_DETALHE = 3000;

    public int n;
    /** contexto, gemini, acesso, ferramenta, cartao, gravacao, resposta. */
    public String tipo;
    public String resumo;
    /** ok, negado, erro ou info. */
    public String situacao;
    public Long ms;
    public String detalhe;

    public Passo(String tipo, String situacao, String resumo, Long ms, String detalhe) {
        this.tipo = tipo;
        this.situacao = situacao;
        this.resumo = resumo;
        this.ms = ms;
        String d = detalhe == null ? "" : detalhe;
        this.detalhe = d.length() > MAX_DETALHE ? d.substring(0, MAX_DETALHE) + "\n… (cortado)" : d;
    }
}
