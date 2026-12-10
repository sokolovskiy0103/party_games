// «Не мекай!» UI. Rendered by the shell; game state is api.g.
(function () {
  'use strict';
  const { esc, ui } = PG.api;

  let api = PG.api;

  const FILLERS = ['е-е-е', 'м-м-м', 'ну', 'типу', 'короче', 'як би', 'цей'];

  const g = () => api.g;
  const me = () => g() && g().me;
  const isSpeaker = () => !!(me() && g().speaker === me().id);
  const canDrive = () => isSpeaker() || api.isHost;
  const name = id => api.nameOf(id);
  const plural = (n, one, few, many) => {
    const a = Math.abs(n) % 100, b = a % 10;
    return a > 10 && a < 20 ? many : b === 1 ? one : b >= 2 && b <= 4 ? few : many;
  };
  const pts = n => plural(n, 'очко', 'очки', 'очок');

  // ---------- pieces ----------
  function header() {
    const s = g();
    return `<div class="row"><span class="tag">хід ${Math.min(s.turnsDone + (s.phase === 'RESULT' ? 0 : 1), s.turnsTotal)} з ${s.turnsTotal}</span>
      <span class="grow"></span><span class="small muted">говорить <b>${name(s.speaker)}</b></span></div>`;
  }

  function cardView() {
    const s = g();
    return `<div class="card stack center" data-k="card${s.round}">
      <div class="muted small">Тема</div><div class="headline">${esc(s.topic || '')}</div>
      <div class="muted small">Заборонене слово (у будь-якій формі)</div><div class="word sm c-bad">🚫 ${esc(s.ban || '')}</div>
      ${s.challenge ? `<div class="notice">🎭 Виклик: <b>${esc(s.challenge)}</b></div>` : ''}
      <div class="chips" style="justify-content:center">${FILLERS.map(f => `<span class="chip">${esc(f)}</span>`).join('')}</div>
      <div class="muted small">…і паузи довші за 3 секунди</div></div>`;
  }

  function clock() {
    const s = g();
    if (s.deadline) return `<div class="stack center">${ui.timer({ deadline: s.deadline, low: 10000 })}${ui.timerBar({ deadline: s.deadline, total: s.total, low: 10000 })}</div>`;
    if (s.left != null) return `<div class="stack center">${ui.timer({ ms: s.left })}${ui.timerBar({ ms: s.left, total: s.total })}<div class="muted small">⏸ годинник зупинено</div></div>`;
    return '';
  }

  function lastLine() {
    const l = g().last;
    if (!l || l.stands) return '';
    return `<div class="notice">❌ ${name(l.buzzer)} натиснув(ла) марно (${l.yes} за, ${l.no} проти) — +1 промовцю</div>`;
  }

  function scoreboard() {
    const s = g();
    const list = s.players.slice().sort((a, b) => b.score - a.score);
    return `<div class="card">${list.map(p => `
      <div class="li"><span class="dot ${p.connected ? '' : 'off'}"></span>
        <span class="name">${esc(p.name)}${me() && p.id === me().id ? ' <span class="muted">(ти)</span>' : ''}${p.id === s.speaker ? ' 🎤' : ''}</span>
        <span class="pts">${p.score}</span></div>`).join('')}</div>`;
  }

  // ---------- views ----------
  function lobbyView() {
    const s = g();
    const n = s.players.length;
    const enough = n >= s.minPlayers;
    const chips = (act, list, cur, label) => api.isHost
      ? `<div class="chips">${list.map(v => `<button class="chip ${cur === v ? 'on' : ''}" data-act="${act}" data-v="${v}">${label(v)}</button>`).join('')}</div>`
      : `<div class="chips"><span class="chip on">${label(cur)}</span></div>`;
    let h = '';
    if (s.notice) h += `<div class="notice">${esc(s.notice)}</div>`;
    h += `<div class="card stack"><b>Час на промову</b>${chips('speech', s.speechTimes, s.speechSec, v => v + ' с')}
      <b>Виклики</b>${chips('challenges', [true, false], s.challenges, v => v ? '🎭 Іноді' : 'Без викликів')}
      <b>Кожен говорить</b>${chips('cycles', s.cyclesList, s.cycles, v => v === 1 ? '1 раз' : v + ' рази')}
      <div class="muted small">Промовець говорить на тему без «е-е-е», «ну», «типу», пауз і забороненого слова.
        Почув(ла) запинку — тисни 🚨, решта голосує. Спіймав(ла) — +1 тобі; промахнувся(лася) — +1 промовцю;
        дотягнув(ла) до кінця — +2 промовцю.</div></div>`;
    if (!api.isHost) h += ui.wait('Чекаємо, поки хост почне', '👑');
    h += `<h2>Гравці · ${n}</h2><div class="card chips">${s.players.map(p => `<span class="chip"><span class="dot ${p.connected ? '' : 'off'}"></span>${esc(p.name)}</span>`).join('') || '<span class="muted">Поки нікого</span>'}</div>`;
    if (api.isHost) {
      h += `<button class="big" data-act="start" ${enough ? '' : 'disabled'}>Почати</button>`;
      if (!enough) h += `<div class="muted small center">Потрібно щонайменше ${s.minPlayers} гравці.</div>`;
    }
    return h;
  }

  function prepView() {
    const s = g();
    let h = header() + cardView();
    if (isSpeaker()) {
      h += `<div class="muted small center">Говори ${s.speechSec} с. Слухачі ловитимуть кожну запинку.</div>`;
      if (!s.swapped) h += `<button class="soft" data-act="swap">Інша картка (один раз)</button>`;
      h += `<button class="big" data-act="begin">Почати промову</button>`;
    } else {
      h += ui.wait(`<b>${name(s.speaker)}</b> готується до промови`, ((s.players.find(p => p.id === s.speaker) || {}).name) || '?');
      if (api.isHost) h += `<div class="grid2"><button class="soft" data-act="begin">Почати за нього</button><button class="ghost" data-act="skip">Пропустити</button></div>`;
    }
    return h;
  }

  function speechView() {
    let h = header() + clock() + lastLine() + cardView();
    if (isSpeaker()) {
      h += `<div class="banner meh">Говори! Не зупиняйся 🗣️</div>`;
    } else if (me()) {
      h += me().canBuzz
        ? `<button class="big bad" data-act="buzz">🚨 Запинка!</button>`
        : `<div class="muted small center">Ти вже натискав(ла) марно — цей хід лише слухаєш.</div>`;
    }
    return h;
  }

  function buzzView() {
    const s = g();
    const voters = s.players.filter(p => p.id !== s.speaker && p.id !== s.buzzer);
    let h = header() + clock();
    h += `<div class="banner bad"><span class="emoji">🚨</span><h1>${name(s.buzzer)}</h1><div>почув(ла) запинку</div></div>`;
    h += `<div class="stack center">${ui.timer({ deadline: s.voteDeadline, fmt: 'sec', pre: 'Голосування: ', cls: 'sm' })}${ui.timerBar({ deadline: s.voteDeadline, total: s.voteTotal })}</div>`;
    const mine = me() && me().vote;
    if (isSpeaker()) {
      h += `<div class="muted small center">Слухачі вирішують, чи була запинка. Якщо так — визнай чесно.</div>
        <button class="soft" data-act="admit">Так, було 🙈</button>`;
    } else if (me() && me().id !== s.buzzer) {
      h += `<b class="center">Запинка була?</b><div class="grid2">
        <button class="good ${mine === true ? 'on' : ''}" data-act="vote" data-v="1">Було</button>
        <button class="bad ${mine === false ? 'on' : ''}" data-act="vote" data-v="0">Не було</button></div>`;
    } else if (me()) {
      h += `<div class="muted small center">Чекаємо на вердикт інших слухачів. Нічия — на користь промовця.</div>`;
    }
    h += `<div class="card">${voters.map(p => `
      <div class="li"><span class="dot ${p.connected ? '' : 'off'}"></span><span class="name">${esc(p.name)}</span>
        <span class="small ${s.voted.includes(p.id) ? 'c-good' : 'muted'}">${s.voted.includes(p.id) ? 'проголосував(ла) ✓' : '…'}</span></div>`).join('')}</div>`;
    return h + cardView();
  }

  function resultView() {
    const s = g();
    let h = header();
    if (s.catcher) {
      const l = s.last || {};
      h += `<div class="banner bad"><span class="emoji">🙊</span><h1>Спіймано!</h1>
        <div>${name(s.catcher)} отримує +1${l.admitted ? ' — промовець визнав(ла)' : ` (${l.yes} за, ${l.no} проти)`}</div></div>`;
    } else {
      h += `<div class="banner good"><span class="emoji">🏅</span><h1>Без жодного «е-е-е»!</h1><div>${name(s.speaker)} отримує +2</div></div>`;
    }
    h += cardView();
    h += `<h2>Рахунок</h2>` + scoreboard();
    const last = s.turnsDone >= s.turnsTotal;
    h += canDrive()
      ? `<button class="big" data-act="next">${last ? 'Підсумки' : 'Наступний промовець'}</button>`
      : '<div class="muted center small">Далі — коли промовець чи хост натисне.</div>';
    return h;
  }

  function overView() {
    const s = g();
    const list = s.players.slice().sort((a, b) => b.score - a.score);
    const top = list.length ? list[0].score : 0;
    const winners = list.filter(p => p.score === top).map(p => esc(p.name)).join(', ');
    const ear = list.slice().sort((a, b) => b.caught - a.caught)[0];
    const iron = list.slice().sort((a, b) => b.survived - a.survived)[0];
    let h = `<div class="banner good"><span class="emoji">🏆</span><h1>${winners}</h1><div>${top} ${pts(top)}</div></div>`;
    h += scoreboard();
    if (iron && iron.survived > 0) h += `<div class="card flat center small">🗣️ Залізний оратор: <b>${esc(iron.name)}</b> — ${iron.survived} ${plural(iron.survived, 'промова', 'промови', 'промов')} без запинок</div>`;
    if (ear && ear.caught > 0) h += `<div class="card flat center small">👂 Найпильніше вухо: <b>${esc(ear.name)}</b> — ${ear.caught} ${plural(ear.caught, 'спіймана запинка', 'спіймані запинки', 'спійманих запинок')}</div>`;
    h += api.isHost
      ? `<button class="big" data-act="start" ${s.players.length >= s.minPlayers ? '' : 'disabled'}>Ще раз</button>`
      : '<div class="muted center small">Хост почне заново.</div>';
    return h;
  }

  PG.register('umm', {
    render(a) {
      api = a;
      const s = g();
      if (!s) return '';
      let h;
      switch (s.phase) {
        case 'LOBBY': h = lobbyView(); break;
        case 'PREP': h = prepView(); break;
        case 'SPEECH': h = speechView(); break;
        case 'BUZZ': h = buzzView(); break;
        case 'RESULT': h = resultView(); break;
        case 'OVER': h = overView(); break;
        default: h = '';
      }
      return `<div class="umm stack">${h}</div>`;
    },

    onState(prev, next, a) {
      api = a;
      if (!next) return;
      if (prev && prev.phase !== next.phase) a.vibrate(next.phase === 'BUZZ' ? [80, 60, 80] : 120);
    },

    menu() { return ['newGame']; },

    click(e, a) {
      api = a;
      const el = e.target.closest('[data-act]');
      if (!el || el.disabled) return;
      const d = el.dataset;
      switch (d.act) {
        case 'speech': return a.send({ t: 'speech', v: +d.v });
        case 'cycles': return a.send({ t: 'cycles', v: +d.v });
        case 'challenges': return a.send({ t: 'challenges', v: d.v === 'true' });
        case 'start': return a.send({ t: 'start' });
        case 'swap': return a.send({ t: 'swap' });
        case 'begin': return a.send({ t: 'begin' });
        case 'skip': return a.send({ t: 'skip' });
        case 'buzz': return a.send({ t: 'buzz' });
        case 'vote': return a.send({ t: 'vote', v: d.v === '1' });
        case 'admit': return a.send({ t: 'admit' });
        case 'next': return a.send({ t: 'next' });
      }
    },
  });
})();
