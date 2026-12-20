// «Абревіатури» UI. Rendered by the shell; game state is api.g.
(function () {
  'use strict';
  const { esc, ui } = PG.api;

  let api = PG.api;
  let sel = -1;        // word picked for a letter hint
  let selRound = -1;

  const g = () => api.g;
  const me = () => g() && g().me;
  const pts = n => { const a = Math.abs(n) % 100, b = a % 10; return a > 10 && a < 20 ? 'балів' : b === 1 ? 'бал' : b >= 2 && b <= 4 ? 'бали' : 'балів'; };
  const secLabel = s => s ? (s % 60 ? s + ' с' : s / 60 + ' хв') : 'без ліміту';
  const imgSrc = p => /^https?:/.test(p) ? p : 'static/' + p;

  function picture() {
    const s = g();
    if (!s.img) return '';
    return `<div class="card flat pic-wrap" data-k="${esc(s.img)}"><img class="pic" src="${esc(imgSrc(s.img))}" alt="" referrerpolicy="no-referrer"></div>`;
  }

  // Punctuation and spaces around words stay visible: they are part of the abbreviation.
  const gap = t => t ? `<span class="punct">${esc(t.trim()) || ''}</span>${/\s$/.test(t) ? '<span class="sp"></span>' : ''}` : '';
  const lead = t => t ? `<span class="punct">${esc(t.trim())}</span>` : '';

  function board(reveal) {
    const s = g();
    const done = me() && me().finished;
    return `<div class="board">${s.words.map((w, i) => {
      let cell;
      if (w.free) cell = `<span class="chip w free">${esc(w.text)}</span>`;
      else if (reveal) cell = `<span class="chip w ${w.solved ? 'ok' : 'bad'}">${esc(w.text)}</span>`;
      else if (w.solved) cell = `<span class="chip w ok" data-k="s${i}">${esc(w.text)}</span>`;
      else cell = `<button class="chip w ${sel === i ? 'on' : ''}" data-act="pick" data-i="${i}" ${done ? 'disabled' : ''}>${esc(w.shown)}<span class="muted">…</span></button>`;
      return `${i === 0 ? lead(w.pre) : ''}${cell}${gap(w.post)}`;
    }).join('')}</div>`;
  }

  function header() {
    const s = g();
    return `<div class="row head"><span class="tag">раунд ${s.round} з ${s.rounds}</span><span class="grow"></span>
      ${s.deadline && s.phase === 'ROUND' ? ui.timer({ deadline: s.deadline, low: 10000, cls: 'sm' }) : ''}</div>`;
  }

  function scoreboard(withGain) {
    const s = g();
    const list = s.players.slice().sort((a, b) => b.score - a.score);
    return `<div class="card">${list.map(p => `
      <div class="li">
        <span class="dot ${p.connected ? '' : 'off'}"></span>
        <span class="name">${esc(p.name)}${me() && p.id === me().id ? ' <span class="muted">(ти)</span>' : ''}</span>
        ${withGain && p.gain ? `<span class="${p.gain > 0 ? 'plus' : 'small c-bad'}">${p.gain > 0 ? '+' : ''}${p.gain}</span>` : ''}
        <span class="pts">${p.score}</span>
      </div>`).join('')}</div>`;
  }

  function progress() {
    const s = g();
    if (s.players.length < 2) return '';
    return `<h2>Гравці</h2><div class="card">${s.players.map(p => `
      <div class="li">
        <span class="dot ${p.connected ? '' : 'off'}"></span>
        <span class="name">${esc(p.name)}</span>
        <span class="small ${p.finished ? 'c-good' : 'muted'}">${p.gaveUp ? 'здався(лася)' : `${p.solved || 0} з ${s.total}`}</span>
        <span class="pts">${p.score}</span>
      </div>`).join('')}</div>`;
  }

  // ---------- views ----------
  function feedLine() {
    const f = g().feed || {};
    if (!f.live) return 'Новини з вбудованого набору.';
    if (f.fetching) return `${ui.typing('sm')} Шукаю свіжі новини…`;
    if (f.fresh) return `🟢 Свіжих новин: <b>${f.fresh}</b>`;
    if (f.failed) return '⚠️ Немає інтернету — гратимемо вбудовані новини.';
    return 'Свіжі новини закінчились — далі вбудовані.';
  }

  function lobbyView() {
    const s = g();
    const f = s.feed || {};
    const chips = (list, cur, act, label) => api.isHost
      ? `<div class="chips">${list.map(k => `<button class="chip ${cur === k ? 'on' : ''}" data-act="${act}" data-v="${k}">${label(k)}</button>`).join('')}</div>`
      : `<div class="chips"><span class="chip on">${label(cur)}</span></div>`;
    let h = '';
    if (s.notice) h += `<div class="notice">${esc(s.notice)}</div>`;
    h += `<div class="card stack"><b>Раундів</b>${chips(s.roundsList, s.rounds, 'rounds', k => k)}
      <b>Час на раунд</b>${chips(s.secondsList, s.seconds, 'seconds', secLabel)}
      ${api.isHost ? `<label class="toggle"><input type="checkbox" class="switch" data-act="live" ${f.live ? 'checked' : ''}> 🌐 Свіжі новини з інтернету</label>` : ''}
      <div class="small muted">${feedLine()}</div>
      <div class="muted small">Ти бачиш картинку новини і лише перші літери заголовка. Вгадуй слова: за кожне
        <b>+${s.perLetter}</b> за букву${s.players.length > 1 ? `, хто перший — ще <b>+${s.firstBonus}</b>` : ''}.
        Застряг(ла)? Відкрий букву за <b>${s.letterCost}</b> ${pts(s.letterCost)}.</div></div>`;
    if (!api.isHost) h += ui.wait('Чекаємо, поки хост почне', '👑');
    h += `<h2>Гравці · ${s.players.length}</h2><div class="card chips">${s.players.map(p => `<span class="chip"><span class="dot ${p.connected ? '' : 'off'}"></span>${esc(p.name)}</span>`).join('') || '<span class="muted">Поки нікого</span>'}</div>`;
    if (api.isHost) h += `<button class="big" data-act="start" ${s.players.length ? '' : 'disabled'}>Почати</button>`;
    return h;
  }

  function roundView() {
    const s = g();
    const m = me();
    if (selRound !== s.round) { sel = -1; selRound = s.round; }
    if (sel >= 0 && (!s.words[sel] || s.words[sel].solved || s.words[sel].free)) sel = -1;
    let h = header() + picture() + `<div class="card">${board(false)}</div>`;
    if (m && !m.finished) {
      if (m.lastGuess) {
        const res = [m.lastHits ? `є! +${m.lastHits} сл.` : '', m.lastNear ? 'майже — хост зможе зарахувати після раунду' : ''].filter(Boolean).join(' · ') || 'немає такого слова';
        h += `<div class="small center ${m.lastHits ? 'c-good' : m.lastNear ? 'c-warn' : 'muted'}" data-k="g${esc(m.lastGuess)}">«${esc(m.lastGuess)}» — ${res}</div>`;
      }
      h += `<div class="row"><input id="abbrIn-${s.round}" type="text" maxlength="80" placeholder="Слово або кілька" enterkeyhint="send" autocomplete="off" autocapitalize="off" spellcheck="false">
        <button data-act="guess">OK</button></div>`;
      h += sel >= 0
        ? `<button class="soft" data-act="hint">🔤 Відкрити букву в «${esc(s.words[sel].shown)}…» (−${s.letterCost})</button>`
        : `<div class="muted small center">Торкнись слова, щоб відкрити в ньому букву за ${s.letterCost} ${pts(s.letterCost)}.</div>`;
      h += `<button class="ghost" data-act="giveUp">Здаюсь</button>`;
    } else if (m) {
      h += `<div class="banner ${m.gaveUp ? 'meh' : 'good'}">${m.gaveUp ? 'Чекаємо на інших' : 'Розгадано! 🎉'}<div class="small">У цьому раунді: ${m.gain > 0 ? '+' : ''}${m.gain}</div></div>`;
    }
    h += progress();
    if (api.isHost) h += `<button class="ghost" data-act="reveal">Показати відповідь</button>`;
    return h;
  }

  // Near misses (typos, another ending): the host decides once everyone can see the headline.
  function claimsCard() {
    const list = g().claims || [];
    if (!list.length) return '';
    const row = c => {
      const who = g().players.length > 1 ? `<b>${esc(c.name)}</b>: ` : '';
      const what = `${who}«${esc(c.typed)}» → «${esc(c.word)}»`;
      let right;
      if (c.state === 'open') right = api.isHost
        ? `<button class="chip ok" data-act="judge" data-pid="${esc(c.pid)}" data-i="${c.i}" data-ok="1">✓ +${c.pts}</button>
           <button class="chip bad" data-act="judge" data-pid="${esc(c.pid)}" data-i="${c.i}" data-ok="0">✗</button>`
        : '<span class="small muted">хост вирішує…</span>';
      else right = `<span class="small ${c.state === 'ok' ? 'c-good' : 'c-bad'}">${c.state === 'ok' ? `зараховано +${c.pts}` : 'не зараховано'}</span>
        ${api.isHost ? `<button class="chip" data-act="unjudge" data-pid="${esc(c.pid)}" data-i="${c.i}">↺</button>` : ''}`;
      return `<div class="li" data-k="c${esc(c.pid)}-${c.i}"><span class="name small">${what}</span>${right}</div>`;
    };
    return `<h2>Майже вгадані</h2><div class="card">${list.map(row).join('')}</div>`;
  }

  function revealView() {
    const s = g();
    const m = me();
    let h = header() + picture() + `<div class="card">${board(true)}</div>`;
    if (m) h += `<div class="banner ${m.gain > 0 ? 'good' : 'meh'}">${m.gain > 0 ? '+' : ''}${m.gain} ${pts(m.gain)} за раунд</div>`;
    h += claimsCard();
    const firsts = s.words.filter(w => w.first && !w.free);
    if (s.players.length > 1 && firsts.length) {
      h += `<div class="card flat small">${firsts.map(w => `<b>${esc(w.text)}</b> — ${esc(w.first)}`).join(' · ')}</div>`;
    }
    h += `<h2>Рахунок</h2>` + scoreboard(true);
    h += api.isHost
      ? `<button class="big" data-act="next">${s.round >= s.rounds ? 'Підсумки' : 'Наступна новина'}</button>`
      : '<div class="muted center small">Далі — коли хост натисне.</div>';
    return h;
  }

  function overView() {
    const s = g();
    const list = s.players.slice().sort((a, b) => b.score - a.score);
    const top = list.length ? list[0].score : 0;
    const winners = list.filter(p => p.score === top).map(p => esc(p.name)).join(', ');
    let h = `<div class="banner good"><span class="emoji">🏆</span><h1>${s.players.length > 1 ? winners : 'Готово!'}</h1><div>${top} ${pts(top)}</div></div>`;
    h += scoreboard(false);
    h += api.isHost ? `<button class="big" data-act="start">Ще раз</button>` : '<div class="muted center small">Хост почне заново.</div>';
    return h;
  }

  function sendGuess(a) {
    const el = document.getElementById('abbrIn-' + g().round);
    if (!el || !el.value.trim()) return;
    a.send({ t: 'guess', text: el.value });
    el.value = '';
    el.focus();
  }

  PG.register('abbr', {
    render(a) {
      api = a;
      const s = g();
      if (!s) return '';
      let h = '';
      switch (s.phase) {
        case 'LOBBY': h = lobbyView(); break;
        case 'ROUND': h = roundView(); break;
        case 'REVEAL': h = revealView(); break;
        case 'OVER': h = overView(); break;
      }
      return `<div class="abbr stack">${h}</div>`;
    },

    onState(prev, next, a) {
      api = a;
      if (!next || !prev) return;
      if (prev.phase !== next.phase) a.vibrate(120);
      const pm = prev.me, nm = next.me;
      if (pm && nm && nm.lastGuess && (nm.score !== pm.score || nm.lastGuess !== pm.lastGuess)) a.vibrate(nm.lastHits ? [40, 40, 40] : 200);
    },

    menu() { return ['newGame']; },

    click(e, a) {
      api = a;
      const el = e.target.closest('[data-act]');
      if (!el || el.disabled) return;
      switch (el.dataset.act) {
        case 'rounds': return a.send({ t: 'rounds', v: +el.dataset.v });
        case 'seconds': return a.send({ t: 'seconds', v: +el.dataset.v });
        case 'live': return a.send({ t: 'live', v: el.checked });
        case 'start': return a.send({ t: 'start' });
        case 'next': return a.send({ t: 'next' });
        case 'reveal': return a.send({ t: 'reveal' });
        case 'giveUp': return a.send({ t: 'giveUp' });
        case 'guess': return sendGuess(a);
        case 'pick': sel = sel === +el.dataset.i ? -1 : +el.dataset.i; return a.render();
        case 'hint': if (sel >= 0) a.send({ t: 'hint', i: sel }); return;
        case 'judge': return a.send({ t: 'judge', pid: el.dataset.pid, i: +el.dataset.i, ok: el.dataset.ok === '1' });
        case 'unjudge': return a.send({ t: 'unjudge', pid: el.dataset.pid, i: +el.dataset.i });
      }
    },

    key(e, a) {
      api = a;
      if (e.key === 'Enter' && e.target.id && e.target.id.startsWith('abbrIn-')) sendGuess(a);
    },
  });
})();
