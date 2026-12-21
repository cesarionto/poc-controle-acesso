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
  const CHAVE = 'poc.chat';
  let estado = { aberto: false, itens: [] };
  try { estado = JSON.parse(sessionStorage.getItem(CHAVE)) || estado; } catch (e) { /* começa vazio */ }

  function salvar() { sessionStorage.setItem(CHAVE, JSON.stringify(estado)); }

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
        return;
      }
      const el = document.createElement('div');
      el.className = 'msg msg-' + item.tipo;
      el.innerHTML = item.tipo === 'cesinhaia' ? formatar(item.texto) : escapar(item.texto);
      lista.appendChild(el);
    });
    lista.scrollTop = lista.scrollHeight;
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
      headers: { 'Content-Type': 'application/json' },
      body: corpo ? JSON.stringify(corpo) : '{}'
    });
    let dados = {};
    try { dados = await r.json(); } catch (e) { /* resposta sem corpo */ }
    if (r.status === 401) { window.location = '/login'; }
    if (!r.ok) { throw new Error(dados.erro || 'Não foi possível concluir (' + r.status + ').'); }
    return dados;
  }

  async function responder(indice, acao) {
    const item = estado.itens[indice];
    try {
      const d = await chamar('/chat/propostas/' + item.id + '/' + acao);
      item.estado = acao === 'confirmar' ? 'Confirmado por você. ' + d.texto : 'Cancelado por você.';
    } catch (e) {
      item.estado = 'Não gravado: ' + e.message;
    }
    salvar();
    desenhar();
  }

  async function mandar(mensagem) {
    estado.itens.push({ tipo: 'usuario', texto: mensagem });
    salvar();
    desenhar();
    const espera = document.createElement('div');
    espera.className = 'digitando';
    espera.innerHTML = '<span></span><span></span><span></span>';
    lista.appendChild(espera);
    lista.scrollTop = lista.scrollHeight;
    enviar.disabled = true;
    try {
      const d = await chamar('/chat/mensagem', { texto: mensagem });
      (d.propostas || []).forEach(p => estado.itens.push({ tipo: 'proposta', id: p.id, titulo: p.titulo, campos: p.campos }));
      estado.itens.push({ tipo: 'cesinhaia', texto: d.texto || '' });
    } catch (e) {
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
