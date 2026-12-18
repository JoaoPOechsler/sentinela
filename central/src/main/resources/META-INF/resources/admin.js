// Página de administração: cadastro de sistemas e controle dos sistemas de demonstração.
// Textos vindos do servidor entram só por textContent; nunca por innerHTML.
(function () {
  'use strict';

  var DEMO = [
    { nome: 'loja', rotulo: 'Loja' },
    { nome: 'pagamentos', rotulo: 'Pagamentos' },
    { nome: 'estoque', rotulo: 'Estoque' }
  ];

  var lista = document.getElementById('sistemas');
  var formulario = document.getElementById('formulario');
  var campoNome = document.getElementById('nome');
  var campoUrl = document.getElementById('url');
  var botaoSalvar = document.getElementById('salvar');
  var botaoCancelar = document.getElementById('cancelar');
  var titulo = document.getElementById('titulo-formulario');
  var mensagem = document.getElementById('mensagem');
  var editando = null;
  var temporizador = null;

  function el(tag, classe, texto) {
    var e = document.createElement(tag);
    if (classe) { e.className = classe; }
    if (texto !== undefined) { e.textContent = texto; }
    return e;
  }

  function avisar(texto, tipo) {
    clearTimeout(temporizador);
    mensagem.textContent = texto;
    mensagem.className = 'mensagem ' + tipo;
    mensagem.hidden = false;
    if (tipo === 'sucesso') {
      temporizador = setTimeout(function () { mensagem.hidden = true; }, 4000);
    }
  }

  // Chama a API; devolve o corpo JSON (ou null). Erros viram exceção com a mensagem da API.
  async function chamar(metodo, caminho, corpo) {
    var opcoes = { method: metodo, credentials: 'same-origin', headers: {} };
    if (corpo !== undefined) {
      opcoes.headers['Content-Type'] = 'application/json';
      opcoes.body = JSON.stringify(corpo);
    }
    var resposta;
    try {
      resposta = await fetch(caminho, opcoes);
    } catch (e) {
      throw new Error('Não foi possível falar com o servidor. Verifique a conexão.');
    }
    if (resposta.status === 401) {
      window.location.href = '/login';
      throw new Error('Sessão expirada. Entre novamente.');
    }
    var dados = null;
    var texto = await resposta.text();
    if (texto) {
      try { dados = JSON.parse(texto); } catch (e) { dados = null; }
    }
    if (!resposta.ok) {
      throw new Error((dados && dados.mensagem) || 'Erro ' + resposta.status + ' ao processar o pedido.');
    }
    return dados;
  }

  function linhaSistema(s) {
    var li = el('li', 'linha admin-linha');
    var nome = el('span', 'nome', s.nome);
    nome.appendChild(el('span', 'url', s.url));
    li.appendChild(nome);
    var acoes = el('span', 'acoes');
    var editar = el('button', null, 'Editar');
    editar.type = 'button';
    editar.addEventListener('click', function () { iniciarEdicao(s); });
    var remover = el('button', 'perigo', 'Remover');
    remover.type = 'button';
    remover.addEventListener('click', function () { remove(s, remover); });
    acoes.appendChild(editar);
    acoes.appendChild(remover);
    li.appendChild(acoes);
    return li;
  }

  async function carregar() {
    try {
      var sistemas = await chamar('GET', '/api/admin/sistemas');
      var itens = sistemas.map(linhaSistema);
      if (itens.length === 0) { itens.push(el('li', 'vazio', 'Nenhum sistema cadastrado')); }
      lista.replaceChildren.apply(lista, itens);
    } catch (e) {
      avisar(e.message, 'erro');
    }
  }

  function iniciarEdicao(s) {
    editando = s.id;
    campoNome.value = s.nome;
    campoUrl.value = s.url;
    titulo.textContent = 'Editar sistema';
    botaoSalvar.textContent = 'Salvar alterações';
    botaoCancelar.hidden = false;
    campoNome.focus();
  }

  function limparFormulario() {
    editando = null;
    formulario.reset();
    titulo.textContent = 'Novo sistema';
    botaoSalvar.textContent = 'Cadastrar';
    botaoCancelar.hidden = true;
  }

  async function remove(s, botao) {
    if (!window.confirm('Remover o sistema "' + s.nome + '"? O incidente aberto, se houver, será encerrado.')) { return; }
    botao.disabled = true;
    try {
      await chamar('DELETE', '/api/admin/sistemas/' + encodeURIComponent(s.id));
      if (editando === s.id) { limparFormulario(); }
      avisar('Sistema "' + s.nome + '" removido.', 'sucesso');
      await carregar();
    } catch (e) {
      avisar(e.message, 'erro');
      botao.disabled = false;
    }
  }

  formulario.addEventListener('submit', async function (evento) {
    evento.preventDefault();
    var corpo = { nome: campoNome.value, url: campoUrl.value };
    botaoSalvar.disabled = true;
    try {
      if (editando) {
        await chamar('PUT', '/api/admin/sistemas/' + encodeURIComponent(editando), corpo);
        avisar('Sistema atualizado.', 'sucesso');
      } else {
        await chamar('POST', '/api/admin/sistemas', corpo);
        avisar('Sistema cadastrado.', 'sucesso');
      }
      limparFormulario();
      await carregar();
    } catch (e) {
      avisar(e.message, 'erro');
    } finally {
      botaoSalvar.disabled = false;
    }
  });

  botaoCancelar.addEventListener('click', limparFormulario);

  async function acionarDemo(item, acao, botoes) {
    botoes.forEach(function (b) { b.disabled = true; });
    try {
      await chamar('POST', '/api/admin/demo/' + item.nome + '/' + acao);
      avisar(item.rotulo + (acao === 'derrubar' ? ' derrubado.' : ' religado.')
        + ' A página de status mostra a mudança em instantes.', 'sucesso');
    } catch (e) {
      avisar(e.message, 'erro');
    } finally {
      botoes.forEach(function (b) { b.disabled = false; });
    }
  }

  function montarDemo() {
    var ul = document.getElementById('demo');
    var itens = DEMO.map(function (item) {
      var li = el('li', 'linha demo-linha');
      li.appendChild(el('span', 'nome', item.rotulo));
      var acoes = el('span', 'acoes');
      var derrubar = el('button', 'perigo', 'Derrubar');
      var religar = el('button', null, 'Religar');
      derrubar.type = 'button';
      religar.type = 'button';
      derrubar.addEventListener('click', function () { acionarDemo(item, 'derrubar', [derrubar, religar]); });
      religar.addEventListener('click', function () { acionarDemo(item, 'religar', [derrubar, religar]); });
      acoes.appendChild(derrubar);
      acoes.appendChild(religar);
      li.appendChild(acoes);
      return li;
    });
    ul.replaceChildren.apply(ul, itens);
  }

  montarDemo();
  carregar();
})();
