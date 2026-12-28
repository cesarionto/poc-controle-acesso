package br.com.csr.poc.acesso;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import java.util.HashSet;
import java.util.Set;

/** Grupo de acesso: a unidade que concede acesso. Junta perfis (o que) e Acesso (onde). */
@Entity
@Table(name = "grupo_acesso")
public class Grupo extends PanacheEntity {
    public String titulo;
    public String descricao;
    public boolean ativo = true;
    /**
     * Nome do grupo no provedor de identidade (Keycloak, que pode espelhar LDAP/AD). Quando preenchido,
     * a participação neste grupo é governada pelo provedor: segue a claim "groups" do token.
     */
    public String grupoNoProvedor;
    /**
     * Acesso do grupo: quando marcado, as permissões concedidas por este grupo
     * valem apenas sobre registros do próprio usuário (escopo "próprio usuário").
     */
    public boolean somenteProprios;

    @ManyToMany(fetch = FetchType.EAGER)
    public Set<Perfil> perfis = new HashSet<>();

    public boolean temPerfil(Long id) {
        return perfis.stream().anyMatch(p -> p.id.equals(id));
    }
}
