package br.com.perinity.poc.produtos;

import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import java.math.BigDecimal;

@Entity
public class Produto extends PanacheEntity {
    public String nome;
    public String descricao;
    @Column(precision = 12, scale = 2)
    public BigDecimal preco = BigDecimal.ZERO;
    public int estoque;
}
