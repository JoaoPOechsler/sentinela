// Página de status: atualiza por SSE e formata horários no fuso configurado.
// O conteúdo vindo da API entra só por textContent e APIs do DOM, nunca por innerHTML.
(function () {
  'use strict';

  var fuso = document.body.dataset.fuso || 'America/Sao_Paulo';
  var LIMITE_SILENCIO_MS = 10000;
  var ROTULOS = { NO_AR: 'no ar', FORA: 'fora', SEM_DADOS: 'sem dados' };

  var horaFmt = new Intl.DateTimeFormat('pt-BR', { timeZone: fuso, hour: '2-digit', minute: '2-digit' });
  var diaFmt = new Intl.DateTimeFormat('pt-BR', { timeZone: fuso, day: '2-digit', month: '2-digit' });
  var chaveDiaFmt = new Intl.DateTimeFormat('en-CA', { timeZone: fuso, year: 'numeric', month: '2-digit', day: '2-digit' });
  var numeroFmt = new Intl.NumberFormat('pt-BR', { maximumFractionDigits: 1 });

  function el(tag, classe, texto) {
    var e = document.createElement(tag);
    if (classe) { e.className = classe; }
    if (texto !== undefined) { e.textContent = texto; }
    return e;
  }

  function duracao(ms) {
    var s = Math.max(0, Math.round(ms / 1000));
    if (s < 60) { return s + ' s'; }
    var min = Math.floor(s / 60);
    if (min < 60) { return min + ' min'; }
    var h = Math.floor(min / 60);
    var resto = min % 60;
    return resto === 0 ? h + ' h' : h + ' h ' + resto + ' min';
  }

  function momento(data) {
    var hoje = chaveDiaFmt.format(new Date());
    var dia = chaveDiaFmt.format(data);
    var hora = horaFmt.format(data);
    if (dia === hoje) { return 'às ' + hora; }
    var ontem = chaveDiaFmt.format(new Date(Date.now() - 24 * 3600 * 1000));
    if (dia === ontem) { return 'ontem ' + hora; }
    return diaFmt.format(data) + ' ' + hora;
  }

  // Preenche um <time> conforme seu data-modo; chamado também a cada segundo (tempos relativos).
  function preencher(t) {
    var inicio = new Date(t.dataset.instante);
    if (isNaN(inicio.getTime())) { t.textContent = ''; return; }
    var modo = t.dataset.modo;
    t.setAttribute('datetime', t.dataset.instante);
    if (modo === 'relativo') {
      t.textContent = 'há ' + duracao(Date.now() - inicio.getTime());
    } else if (modo === 'duracao') {
      t.textContent = 'durou ' + duracao(new Date(t.dataset.fim).getTime() - inicio.getTime());
    } else {
      t.textContent = 'aberto ' + momento(inicio);
    }
  }

  function atualizarTempos() {
    document.querySelectorAll('time[data-instante]').forEach(preencher);
    document.querySelectorAll('[data-percentual]').forEach(function (e) {
      e.textContent = numeroFmt.format(Number(e.dataset.percentual));
    });
  }

  function tempo(instante, modo, fim) {
    var t = el('time');
    t.dataset.instante = instante;
    t.dataset.modo = modo;
    if (fim) { t.dataset.fim = fim; }
    preencher(t);
    return t;
  }

  function linhaSistema(s) {
    var li = el('li', 'linha sistema estado-' + s.estado);
    var coluna = el('span');
    coluna.appendChild(el('span', 'selo', ROTULOS[s.estado] || s.estado));
    li.appendChild(coluna);

    var nome = el('span', 'nome', s.nome);
    if (s.foraDesde) {
      var sub = el('span', 'sub', 'fora desde ');
      sub.appendChild(tempo(s.foraDesde, 'relativo'));
      nome.appendChild(sub);
    }
    li.appendChild(nome);
    li.appendChild(el('span', 'numero', s.tempoMs === null ? '--' : s.tempoMs + ' ms'));
    li.appendChild(el('span', 'numero',
      s.disponibilidade24h === null ? '--' : numeroFmt.format(s.disponibilidade24h) + ' % em 24 h'));
    return li;
  }

  function linhaIncidente(i) {
    var li = el('li', 'linha incidente');
    li.appendChild(el('span', 'nome', i.sistemaNome));
    var quando = el('span');
    quando.appendChild(tempo(i.abertoEm, 'aberto'));
    li.appendChild(quando);
    if (i.encerradoEm) {
      var d = el('span', 'numero');
      d.appendChild(tempo(i.abertoEm, 'duracao', i.encerradoEm));
      li.appendChild(d);
    } else {
      li.appendChild(el('span', 'numero em-andamento', 'em andamento'));
    }
    return li;
  }

  function preencherLista(id, itens, criar, textoVazio) {
    var ul = document.getElementById(id);
    var novos = itens.map(criar);
    if (novos.length === 0) { novos.push(el('li', 'vazio', textoVazio)); }
    ul.replaceChildren.apply(ul, novos);
  }

  function renderizar(painel) {
    var noAr = painel.sistemas.filter(function (s) { return s.estado === 'NO_AR'; }).length;
    var resumo = document.getElementById('resumo');
    resumo.textContent = painel.sistemas.length === 0
      ? 'Nenhum sistema cadastrado'
      : noAr + ' de ' + painel.sistemas.length + ' no ar';
    resumo.className = 'resumo ' + (painel.sistemas.length > 0
      ? (noAr === painel.sistemas.length ? 'tudo-ok' : 'com-problema') : '');
    preencherLista('sistemas', painel.sistemas, linhaSistema, 'Nenhum sistema cadastrado');
    preencherLista('incidentes', painel.incidentes, linhaIncidente, 'Nenhum incidente');
    avisoDados.hidden = !painel.desatualizado;
  }

  var aviso = document.getElementById('aviso');
  var avisoDados = document.getElementById('aviso-dados');
  var fonte = null;
  var ultimaMensagem = Date.now();
  var religando = null;

  // Sem conexão, o que está na tela pode estar velho: o aviso aparece e a lista fica esmaecida.
  function mostrarAviso(visivel) {
    aviso.hidden = !visivel;
    document.body.classList.toggle('sem-conexao', visivel);
  }

  function conectar() {
    if (fonte) { fonte.close(); }
    // Nunca dois temporizadores de reconexão: o pendente é cancelado antes de abrir a nova conexão.
    clearTimeout(religando);
    religando = null;
    ultimaMensagem = Date.now();
    fonte = new EventSource('/api/status/ao-vivo');
    fonte.onmessage = function (evento) {
      ultimaMensagem = Date.now();
      try {
        renderizar(JSON.parse(evento.data));
        mostrarAviso(false);
      } catch (e) {
        mostrarAviso(true);
      }
    };
    fonte.onerror = function () {
      mostrarAviso(true);
      // O navegador religa sozinho enquanto a conexão não for fechada; se ele desistiu, religamos nós.
      if (fonte.readyState === EventSource.CLOSED && !religando) {
        religando = setTimeout(conectar, 3000);
      }
    };
  }

  // Segurança extra: se nada chegar por um tempo (proxy segurando a conexão), reconecta.
  setInterval(function () {
    if (Date.now() - ultimaMensagem > LIMITE_SILENCIO_MS) {
      mostrarAviso(true);
      conectar();
    }
  }, 2000);

  setInterval(atualizarTempos, 1000);
  atualizarTempos();
  conectar();
})();
