package br.com.perinity.poc.acesso;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/** Item do catálogo único: módulo -> tipo de registro -> ação. */
@Entity
public class Permissao extends PanacheEntityBase {
    /** Identificador estável, por exemplo "clientes.cliente.ver". */
    @Id
    public String codigo;
    public String modulo;
    public String tipoRegistro;
    public String acao;
    public String rotulo;
    /** Restrita ao fornecedor: nunca é oferecida nas telas do cliente. */
    public boolean restritaFornecedor;

    public Permissao() {
    }

    public Permissao(String modulo, String tipoRegistro, String acao, String rotulo, boolean restrita) {
        this.codigo = modulo + "." + tipoRegistro + "." + acao;
        this.modulo = modulo;
        this.tipoRegistro = tipoRegistro;
        this.acao = acao;
        this.rotulo = rotulo;
        this.restritaFornecedor = restrita;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Permissao p && codigo != null && codigo.equals(p.codigo);
    }

    @Override
    public int hashCode() {
        return codigo == null ? 0 : codigo.hashCode();
    }
}
