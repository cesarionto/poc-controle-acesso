package br.com.perinity.poc.vendas;

import br.com.perinity.poc.acesso.Usuario;
import br.com.perinity.poc.clientes.Cliente;
import io.quarkus.hibernate.orm.panache.PanacheEntity;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
public class Venda extends PanacheEntity {
    @ManyToOne(optional = false)
    public Cliente cliente;
    /** Dono do registro: é sobre ele que o escopo "próprio usuário" é aplicado. */
    @ManyToOne(optional = false)
    public Usuario vendedor;
    public LocalDateTime data;
    @Column(precision = 5, scale = 2)
    public BigDecimal descontoPct = BigDecimal.ZERO;
    @Column(precision = 14, scale = 2)
    public BigDecimal total = BigDecimal.ZERO;

    @OneToMany(mappedBy = "venda", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.EAGER)
    public List<ItemVenda> itens = new ArrayList<>();
}
