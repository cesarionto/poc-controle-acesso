package br.com.perinity.poc.acesso;

/**
 * Catálogo de feature flags. Fica no código: uma flag só existe se o código que ela
 * protege existe. O estágio também é do código (muda com a entrega), e é ele que
 * impede uma funcionalidade não homologada de aparecer no cliente.
 * O banco guarda apenas se a flag está ligada nesta instalação.
 */
public enum Funcionalidade {
    ASSISTENTE_CHAT("assistente.chat", "ambiente", "Assistente (chat)",
            "Mostra a assistente em todas as telas.", Estagio.HOMOLOGADA, true),
    VENDAS_DESCONTO("vendas.desconto", "vendas", "Desconto na venda",
            "Campo de desconto percentual no registro da venda.", Estagio.HOMOLOGADA, false),
    PRODUTOS_EXPORTAR("produtos.exportar_csv", "produtos", "Exportar produtos (CSV)",
            "Ainda em desenvolvimento: não pode ser ligada em nenhum cliente.", Estagio.EM_DESENVOLVIMENTO, false);

    public enum Estagio {
        EM_DESENVOLVIMENTO("Em desenvolvimento", false),
        HOMOLOGADA("Homologada", true);

        public final String rotulo;
        public final boolean podeLigar;

        Estagio(String rotulo, boolean podeLigar) {
            this.rotulo = rotulo;
            this.podeLigar = podeLigar;
        }
    }

    public final String codigo;
    public final String modulo;
    public final String nome;
    public final String descricao;
    public final Estagio estagio;
    public final boolean ligadaNaInstalacao;

    Funcionalidade(String codigo, String modulo, String nome, String descricao, Estagio estagio, boolean padrao) {
        this.codigo = codigo;
        this.modulo = modulo;
        this.nome = nome;
        this.descricao = descricao;
        this.estagio = estagio;
        this.ligadaNaInstalacao = padrao;
    }

    public static Funcionalidade porCodigo(String codigo) {
        for (Funcionalidade f : values()) {
            if (f.codigo.equals(codigo)) {
                return f;
            }
        }
        return null;
    }
}
