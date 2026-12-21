package br.com.perinity.poc.acesso;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToMany;
import java.util.HashSet;
import java.util.Set;

/** Perfil de acesso: o que pode ser feito. */
@Entity
public class Perfil extends PanacheEntity {
    public String titulo;
    public String descricao;
    public boolean ativo = true;
    /** Perfil de fábrica: não é editável; para ajustar, duplica-se. */
    public boolean deFabrica;

    @ManyToMany(fetch = FetchType.EAGER)
    public Set<Permissao> permissoes = new HashSet<>();

    public boolean tem(String codigo) {
        return permissoes.stream().anyMatch(p -> p.codigo.equals(codigo));
    }
}
