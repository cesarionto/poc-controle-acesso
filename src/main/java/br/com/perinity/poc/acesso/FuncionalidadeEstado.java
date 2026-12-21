package br.com.perinity.poc.acesso;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

/** Estado da feature flag no banco. O catálogo e o estágio ficam em {@link Funcionalidade}. */
@Entity
public class FuncionalidadeEstado extends PanacheEntityBase {
    @Id
    public String codigo;
    public boolean ligada;
}
