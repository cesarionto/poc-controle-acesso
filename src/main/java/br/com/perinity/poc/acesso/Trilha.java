package br.com.perinity.poc.acesso;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Entity;
import java.time.LocalDateTime;

@Entity
public class Trilha extends PanacheEntity {
    public LocalDateTime quando;
    public String login;
    /** PESSOA, PESSOA_COM_AUDARA ou OPERADOR. */
    public String origem;
    public String permissao;
    public String recurso;
    public boolean permitido;
    public String motivo;
}
