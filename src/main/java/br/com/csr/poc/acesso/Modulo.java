package br.com.csr.poc.acesso;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.util.Arrays;
import java.util.List;

@Entity
public class Modulo extends PanacheEntityBase {
    @Id
    public String codigo;
    public String nome;
    public String descricao;
    /** Contratação: quem liga e desliga é o operador CSR Software e Consultoria, na tela oculta. */
    public boolean ativo;
    /** Módulos de base (Ambiente, Plataforma) não podem ser desligados. */
    public boolean fixo;
    /** Códigos dos módulos de que este depende, separados por vírgula. */
    public String dependeDe;
    public String rota;
    /** Permissão que dá entrada no módulo (aparece no menu quem a tem). */
    public String permissaoEntrada;
    public int ordem;

    public List<String> dependencias() {
        if (dependeDe == null || dependeDe.isBlank()) {
            return List.of();
        }
        return Arrays.asList(dependeDe.split(","));
    }
}
