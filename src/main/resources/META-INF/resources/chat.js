// Widget da assistente. A conversa visível fica no sessionStorage para acompanhar a navegação
// entre telas; o histórico usado pelo modelo fica no servidor, preso à sessão.
(function () {
  const painel = document.getElementById('chat');
  const abrir = document.getElementById('chat-abrir');
  const fechar = document.getElementById('chat-fechar');
  const limpar = document.getElementById('chat-limpar');
  const lista = document.getElementById('chat-mensagens');
  const form = document.getElementById('chat-form');
  const texto = document.getElementById('chat-texto');
  const enviar = document.getElementById('chat-enviar');
  // Uma conversa por sessão do provedor: quem entra depois no mesmo navegador não vê a anterior.
  const CHAVE = 'poc.chat.' + (painel.dataset.chave || '');
  Object.keys(sessionStorage).forEach(k => { if (k.startsWith('poc.chat') && k !== CHAVE) { sessionStorage.removeItem(k); } });
  let estado = { aberto: false, itens: [] };
  try { estado = JSON.parse(sessionStorage.getItem(CHAVE)) || estado; } catch (e) { /* começa vazio */ }

  function salvar() {
    try {
      sessionStorage.setItem(CHAVE, JSON.stringify(estado));
    } catch (e) {
      // Sem espaço: guarda a conversa sem os detalhes dos passos mais antigos.
      estado.itens.forEach(i => { if (i.passos) { i.passos.forEach(p => { p.detalhe = ''; }); } });
      try { sessionStorage.setItem(CHAVE, JSON.stringify(estado)); } catch (e2) { /* segue só em memória */ }
    }
  }

  function escapar(s) {
    return s.replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  }

  // Formatação mínima: negrito, código e listas com asterisco.
  function formatar(s) {
    return escapar(s)
      .replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
      .replace(/`([^`]+)`/g, '<code>$1</code>')
      .replace(/^\s*[*-]\s+/gm, '• ');
  }

  function desenhar() {
    painel.hidden = !estado.aberto;
    abrir.hidden = estado.aberto;
    lista.innerHTML = '';
    if (estado.itens.length === 0) {
      const vazio = document.createElement('div');
      vazio.className = 'chat-vazio';
      vazio.innerHTML = '<strong>Como posso ajudar?</strong>Consulto e proponho cadastros dentro do que o seu acesso permite.' +
        '<div class="chat-sugestoes"></div>';
      ['Quais produtos estão com estoque baixo?', 'Liste os clientes cadastrados', 'O que eu posso fazer por aqui?'].forEach(s => {
        const b = document.createElement('button');
        b.type = 'button';
        b.textContent = s;
        b.onclick = () => mandar(s);
        vazio.querySelector('.chat-sugestoes').appendChild(b);
      });
      lista.appendChild(vazio);
      return;
    }
    estado.itens.forEach((item, i) => {
      if (item.tipo === 'proposta') {
        lista.appendChild(cartao(item, i));
        if (item.passos && item.passos.length) { lista.appendChild(grupoPassos(item.passos, false)); }
        return;
      }
      if (item.tipo === 'passos') {
        lista.appendChild(grupoPassos(item.passos, false));
        return;
      }
      const el = document.createElement('div');
      el.className = 'msg msg-' + item.tipo;
      el.innerHTML = item.tipo === 'cesinhaia' ? formatar(item.texto) : escapar(item.texto);
      lista.appendChild(el);
    });
    lista.scrollTop = lista.scrollHeight;
  }

  function duracao(ms) {
    if (ms === null || ms === undefined) { return ''; }
    return ms < 1000 ? ms + ' ms' : (ms / 1000).toFixed(1).replace('.', ',') + ' s';
  }

  // Uma linha por chamada; o clique abre o detalhe completo daquela chamada.
  function linhaPasso(p) {
    const d = document.createElement('details');
    d.className = 'passo passo-' + p.situacao;
    d.innerHTML = '<summary><i></i><span class="passo-resumo">' + escapar(p.resumo) + '</span><span class="passo-ms">' +
      duracao(p.ms) + '</span></summary><pre>' + escapar(p.detalhe || 'Sem detalhe.') + '</pre>';
    return d;
  }

  // Depois que o turno termina, o passo a passo fica recolhido em uma única linha.
  function grupoPassos(passos, aberto) {
    const g = document.createElement('details');
    g.className = 'passos';
    g.open = aberto;
    const ultimo = passos[passos.length - 1];
    const total = ultimo && ultimo.tipo === 'resposta' ? ' · ' + duracao(ultimo.ms) : '';
    const falhas = passos.filter(p => p.situacao === 'erro' || p.situacao === 'negado').length;
    const cab = document.createElement('summary');
    cab.textContent = 'Passo a passo · ' + passos.length + (passos.length === 1 ? ' etapa' : ' etapas') + total +
      (falhas ? ' · ' + falhas + (falhas === 1 ? ' negada ou com erro' : ' negadas ou com erro') : '');
    g.appendChild(cab);
    passos.forEach(p => g.appendChild(linhaPasso(p)));
    return g;
  }

  function cartao(item, indice) {
    const el = document.createElement('div');
    el.className = 'cartao-aprovacao';
    let html = '<h4>' + escapar(item.titulo) + '</h4><small>A assistente propôs. Nada é gravado sem a sua confirmação.</small><dl>';
    item.campos.forEach(c => { html += '<dt>' + escapar(c[0]) + '</dt><dd>' + escapar(c[1]) + '</dd>'; });
    html += '</dl>';
    if (item.estado) {
      html += '<div class="estado">' + escapar(item.estado) + '</div>';
    } else {
      html += '<div class="acoes"><button type="button" class="btn btn-primario" data-a="confirmar">Confirmar</button>' +
        '<button type="button" class="btn" data-a="cancelar">Cancelar</button></div>';
    }
    el.innerHTML = html;
    el.querySelectorAll('button').forEach(b => { b.onclick = () => responder(indice, b.dataset.a); });
    return el;
  }

  async function chamar(rota, corpo) {
    const r = await fetch(rota, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', 'X-Requested-With': 'JavaScript' },
      body: corpo ? JSON.stringify(corpo) : '{}'
    });
    let dados = {};
    try { dados = await r.json(); } catch (e) { /* resposta sem corpo */ }
    // 499: a sessão no Keycloak acabou; recarregar leva ao login.
    if (r.status === 401 || r.status === 499) { window.location.reload(); }
    if (!r.ok) {
      const erro = new Error(dados.erro || 'Não foi possível concluir (' + r.status + ').');
      erro.passos = dados.passos || [];
      throw erro;
    }
    return dados;
  }

  async function responder(indice, acao) {
    const item = estado.itens[indice];
    try {
      const d = await chamar('/chat/propostas/' + item.id + '/' + acao);
      item.estado = acao === 'confirmar' ? 'Confirmado por você. ' + d.texto : 'Cancelado por você.';
      item.passos = d.passos || [];
    } catch (e) {
      item.estado = 'Não gravado: ' + e.message;
      item.passos = e.passos || [];
    }
    salvar();
    desenhar();
  }

  async function mandar(mensagem) {
    estado.itens.push({ tipo: 'usuario', texto: mensagem });
    salvar();
    desenhar();
    // Em vez de "processando": uma única linha com a contagem de etapas e o tempo correndo.
    // O que foi feito por baixo dos panos só aparece se a pessoa clicar.
    const turno = Date.now().toString(36) + Math.random().toString(36).slice(2, 10);
    const inicio = Date.now();
    const vivo = document.createElement('details');
    vivo.className = 'passos passos-vivo';
    const cab = document.createElement('summary');
    cab.innerHTML = '<span class="digitando"><span></span><span></span><span></span></span><span class="passos-contagem"></span>';
    vivo.appendChild(cab);
    const espera = document.createElement('div');
    espera.className = 'passo-espera';
    espera.innerHTML = '<span class="passo-agora">iniciando…</span>';
    vivo.appendChild(espera);
    lista.appendChild(vivo);
    lista.scrollTop = lista.scrollHeight;
    enviar.disabled = true;

    function contar() {
      const n = vistos.length;
      cab.querySelector('.passos-contagem').textContent = 'Passo a passo · ' + n + (n === 1 ? ' etapa' : ' etapas') +
        ' · ' + ((Date.now() - inicio) / 1000).toFixed(1).replace('.', ',') + ' s';
    }
    const relogio = setInterval(contar, 100);

    let vistos = [];
    let ativo = true;
    contar();
    function receber(passos) {
      passos.forEach(p => {
        if (p.n > vistos.length) {
          vistos.push(p);
          vivo.insertBefore(linhaPasso(p), espera);
        }
      });
      contar();
      if (vivo.open) { lista.scrollTop = lista.scrollHeight; }
    }
    (async function acompanhar() {
      while (ativo) {
        await new Promise(ok => setTimeout(ok, 350));
        if (!ativo) { break; }
        try {
          const r = await fetch('/chat/passos?turno=' + turno + '&desde=' + vistos.length, { headers: { 'X-Requested-With': 'JavaScript' } });
          if (r.ok && ativo) {
            const d = await r.json();
            receber(d.passos || []);
            if (d.agora) { espera.querySelector('.passo-agora').textContent = d.agora; }
          }
        } catch (e) { /* tenta de novo na próxima volta */ }
      }
    })();

    try {
      const d = await chamar('/chat/mensagem', { texto: mensagem, turno: turno });
      ativo = false;
      clearInterval(relogio);
      if ((d.passos || []).length) { estado.itens.push({ tipo: 'passos', passos: d.passos }); }
      (d.propostas || []).forEach(p => estado.itens.push({ tipo: 'proposta', id: p.id, titulo: p.titulo, campos: p.campos }));
      estado.itens.push({ tipo: 'cesinhaia', texto: d.texto || '' });
    } catch (e) {
      ativo = false;
      clearInterval(relogio);
      if (vistos.length) { estado.itens.push({ tipo: 'passos', passos: vistos }); }
      estado.itens.push({ tipo: 'erro', texto: e.message });
    }
    enviar.disabled = false;
    salvar();
    desenhar();
    texto.focus();
  }

  abrir.onclick = () => { estado.aberto = true; salvar(); desenhar(); texto.focus(); };
  fechar.onclick = () => { estado.aberto = false; salvar(); desenhar(); };
  limpar.onclick = async () => {
    try { await chamar('/chat/limpar'); } catch (e) { /* segue limpando a tela */ }
    estado.itens = [];
    salvar();
    desenhar();
  };
  form.onsubmit = ev => {
    ev.preventDefault();
    const m = texto.value.trim();
    if (!m || enviar.disabled) { return; }
    texto.value = '';
    texto.style.height = 'auto';
    mandar(m);
  };
  texto.addEventListener('keydown', ev => {
    if (ev.key === 'Enter' && !ev.shiftKey) { ev.preventDefault(); form.requestSubmit(); }
  });
  texto.addEventListener('input', () => {
    texto.style.height = 'auto';
    texto.style.height = Math.min(texto.scrollHeight, 128) + 'px';
  });

  desenhar();
})();
