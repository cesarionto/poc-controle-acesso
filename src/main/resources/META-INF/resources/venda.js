// Formulário de venda: linhas de produto e prévia do total. O valor que vale é o calculado no servidor.
(function () {
  const itens = document.getElementById('venda-itens');
  const total = document.getElementById('venda-total');
  const desconto = document.getElementById('desconto');
  const moeda = v => v.toLocaleString('pt-BR', { style: 'currency', currency: 'BRL' });

  function recalcular() {
    let soma = 0;
    itens.querySelectorAll('.venda-linha').forEach(linha => {
      const opcao = linha.querySelector('select').selectedOptions[0];
      const preco = opcao && opcao.dataset.preco ? parseFloat(opcao.dataset.preco) : 0;
      const qtd = parseInt(linha.querySelector('input').value, 10) || 0;
      const sub = preco * qtd;
      linha.querySelector('.venda-subtotal').textContent = moeda(sub);
      soma += sub;
    });
    const pct = desconto ? Math.min(Math.max(parseFloat(desconto.value) || 0, 0), 100) : 0;
    total.textContent = moeda(soma * (1 - pct / 100));
  }

  document.getElementById('venda-adicionar').onclick = () => {
    const nova = itens.querySelector('.venda-linha').cloneNode(true);
    nova.querySelector('select').value = '';
    nova.querySelector('input').value = 1;
    itens.appendChild(nova);
    recalcular();
  };
  itens.addEventListener('click', ev => {
    if (ev.target.classList.contains('venda-remover') && itens.querySelectorAll('.venda-linha').length > 1) {
      ev.target.closest('.venda-linha').remove();
      recalcular();
    }
  });
  itens.addEventListener('input', recalcular);
  itens.addEventListener('change', recalcular);
  if (desconto) { desconto.addEventListener('input', recalcular); }
  recalcular();
})();
