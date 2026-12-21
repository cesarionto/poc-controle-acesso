package br.com.perinity.poc.acesso;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import java.util.HashSet;
import java.util.Set;

/** Usuário: não tem permissão direta; tudo vem dos grupos de acesso. */
@Entity
@Table(name = "usuario")
public class Usuario extends PanacheEntity {
    public String nome;
    @Column(unique = true)
    public String login;
    public String email;
    public String senhaHash;
    public boolean ativo = true;

    @ManyToMany(fetch = FetchType.EAGER)
    public Set<Grupo> grupos = new HashSet<>();

    public boolean noGrupo(Long id) {
        return grupos.stream().anyMatch(g -> g.id.equals(id));
    }
}
