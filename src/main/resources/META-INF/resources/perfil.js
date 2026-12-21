// Marcação em lote na matriz de permissões do perfil.
document.querySelectorAll('[data-marcar]').forEach(botao => {
  botao.onclick = () => {
    const modo = botao.dataset.marcar;
    document.querySelectorAll('input[name="permissoes"]:not(:disabled)').forEach(caixa => {
      caixa.checked = modo === 'todas' || (modo === 'ver' && caixa.dataset.acao === 'ver');
    });
  };
});
