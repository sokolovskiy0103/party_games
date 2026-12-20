// «Абревіатури» UI. Rendered by the shell; game state is api.g.
(function () {
  'use strict';
  const { esc, ui } = PG.api;

  let api = PG.api;
  let sel = -1;        // word picked for a hint
  let selRound = -1;
  let editing = false; // changing an answer already sent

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
  const gap = t => t ? `<span class="punct">${esc(t.trim())}</span>${/\s$/.test(t) ? '<span class="sp"></span>' : ''}` : '';
  const lead = t => t ? `<span class="punct">${esc(t.trim())}</span>` : '';

  function board(reveal) {
    const s = g();
    return `<div class="board">${s.words.map((w, i) => {
      let cell;
      if (w.free) cell = `<span class="chip w free">${esc(w.text)}</span>`;
      else if (reveal) cell = `<span class="chip w ${w.opened ? 'hinted' : w.hit ? 'ok' : 'bad'}">${esc(w.text)}</span>`;
      else if (w.opened) cell = `<span class="chip w hinted" data-k="o${i}">${esc(w.text)}</span>`;
      else cell = `<button class="chip w ${sel === i ? 'on' : ''}" data-act="pick" data-i="${i}">${esc(w.first)}</button>`;
      return `${i === 0 ? lead(w.pre) : ''}${cell}${gap(w.post)}`;
    }).join('')}</div>`;
  }

  // The abbreviation as plain text, for the answer field's placeholder.
  const abbrText = () => g().words.map((w, i) => (i === 0 ? w.pre : '') + (w.text && (w.free || w.opened) ? w.text : w.first) + w.post).join('');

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
        <span class="small ${p.answered ? 'c-good' : 'muted'}">${p.gaveUp ? 'здався(лася)' : p.answered ? 'відповів(ла) ✓' : 'думає…'}</span>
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
      <div class="muted small">Ти бачиш картинку новини і лише перші літери заголовка. Напиши заголовок цілком:
        за кожне вгадане слово <b>+${s.perLetter}</b> за букву (одруківки рахуються), за весь заголовок ще <b>+${s.fullBonus}</b>.
        Застряг(ла)? Відкрий слово за <b>${s.hintCost}</b> ${pts(s.hintCost)}.</div></div>`;
    if (!api.isHost) h += ui.wait('Чекаємо, поки хост почне', '👑');
    h += `<h2>Гравці · ${s.players.length}</h2><div class="card chips">${s.players.map(p => `<span class="chip"><span class="dot ${p.connected ? '' : 'off'}"></span>${esc(p.name)}</span>`).join('') || '<span class="muted">Поки нікого</span>'}</div>`;
    if (api.isHost) h += `<button class="big" data-act="start" ${s.players.length ? '' : 'disabled'}>Почати</button>`;
    return h;
  }

  function roundView() {
    const s = g();
    const m = me();
    if (selRound !== s.round) { sel = -1; selRound = s.round; editing = false; }
    if (sel >= 0 && (!s.words[sel] || s.words[sel].opened || s.words[sel].free)) sel = -1;
    let h = header() + picture() + `<div class="card">${board(false)}</div>`;
    if (m && !m.gaveUp && (!m.answer || editing)) {
      h += `<div class="card flat stack">
        <input id="abbrIn-${s.round}-${editing ? 'e' : 'n'}" type="text" maxlength="300" value="${esc(editing ? m.answer || '' : '')}"
          placeholder="${esc(abbrText())}" enterkeyhint="send" autocomplete="off" spellcheck="false">
        <button class="big" data-act="answer">Відповісти</button></div>`;
    } else if (m && m.answer) {
      h += `<div class="card flat stack"><span class="muted small">Твоя відповідь</span><b>${esc(m.answer)}</b>
        <button class="ghost" data-act="edit">Змінити</button></div>`;
    } else if (m) h += `<div class="banner meh">Ти здався(лася) — чекаємо на інших</div>`;
    if (m && !m.gaveUp) {
      h += sel >= 0
        ? `<button class="soft" data-act="hint">🔤 Відкрити слово на «${esc(s.words[sel].first)}» (−${s.hintCost})</button>`
        : `<div class="muted small center">Торкнись літери, щоб відкрити слово за ${s.hintCost} ${pts(s.hintCost)}.</div>`;
      if (!m.answer) h += `<button class="ghost" data-act="giveUp">Здаюсь</button>`;
    }
    h += progress();
    if (api.isHost) h += `<button class="ghost" data-act="reveal">Показати відповідь</button>`;
    return h;
  }

  function answersCard() {
    const s = g();
    const rows = s.players.filter(p => p.answer || p.gaveUp).map(p => `
      <div class="li" data-k="a${esc(p.id)}"><span class="name stack"><b>${esc(p.name)}${p.full ? ' 🎯' : ''}</b>
        <span class="small ${p.answer ? '' : 'muted'}">${p.answer ? esc(p.answer) : 'здався(лася)'}</span></span>
        <span class="small muted">${p.hits || 0} з ${s.total}</span></div>`);
    return rows.length ? `<h2>Відповіді</h2><div class="card">${rows.join('')}</div>` : '';
  }

  function revealView() {
    const s = g();
    const m = me();
    let h = header() + picture() + `<div class="card">${board(true)}</div>`;
    if (m) h += `<div class="banner ${m.gain > 0 ? 'good' : 'meh'}">${m.full ? '🎯 Весь заголовок! ' : ''}${m.gain > 0 ? '+' : ''}${m.gain} ${pts(m.gain)} за раунд</div>`;
    h += answersCard();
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

  function sendAnswer(a) {
    const el = document.querySelector('input[id^="abbrIn-"]');
    if (!el || !el.value.trim()) return;
    editing = false;
    a.send({ t: 'answer', text: el.value });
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
        case 'answer': return sendAnswer(a);
        case 'edit': editing = true; return a.render();
        case 'pick': sel = sel === +el.dataset.i ? -1 : +el.dataset.i; return a.render();
        case 'hint': if (sel >= 0) a.send({ t: 'hint', i: sel }); return;
      }
    },

    key(e, a) {
      api = a;
      if (e.key === 'Enter' && e.target.id && e.target.id.startsWith('abbrIn-')) sendAnswer(a);
    },
  });
})();
