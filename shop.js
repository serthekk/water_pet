'use strict';
// Shop window: her treats, the friends (buy / bring one to the desktop) and the newer items.
// Loaded ONLY by shop.html. Data from main ('shop:get' / 'shop:changed').
(() => {
  const api = window.shopApi;
  const $ = (id) => document.getElementById(id);
  window.addEventListener('error', (e) => api.report('error', { message: e.message, line: e.lineno }));

  let data = null;
  let msgTimer = null;
  function say(text) {
    $('msg').textContent = text;
    clearTimeout(msgTimer);
    msgTimer = setTimeout(() => { $('msg').textContent = ''; }, 4000);
  }

  // a friend as pixels (whole-number cells, never smoothed); a dark silhouette until met
  function friendCanvas(f, locked) {
    const cv = document.createElement('canvas');
    const w = f.rows[0].length;
    const h = f.rows.length;
    const s = Math.max(2, Math.floor(Math.min(120 / w, 60 / h)));
    cv.width = w * s;
    cv.height = h * s;
    const g = cv.getContext('2d');
    g.imageSmoothingEnabled = false;
    f.rows.forEach((row, y) => [...row].forEach((ch, x) => {
      if (!f.colors[ch]) return;
      g.fillStyle = locked ? 'rgba(59, 47, 47, 0.35)' : f.colors[ch];
      g.fillRect(x * s, y * s, s, s);
    }));
    return cv;
  }

  function card({ id, pic, title, about, extra }) {
    const c = document.createElement('div');
    c.className = 'card';
    c.dataset.id = id;
    const p = document.createElement('div');
    p.className = 'pic';
    if (typeof pic === 'string') p.textContent = pic; else p.appendChild(pic);
    const b = document.createElement('b');
    b.textContent = title;
    const a = document.createElement('div');
    a.className = 'about';
    a.textContent = about || '';
    c.append(p, b, a, ...extra);
    return c;
  }

  function buyButton(item) {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'buy';
    btn.textContent = `🐟 ${item.price}`;
    btn.disabled = data.treats < item.price;
    if (btn.disabled) btn.title = `${item.price - data.treats} more 🐟 to go`;
    btn.addEventListener('click', async () => {
      const r = await api.buy(item.id);
      if (r && r.ok) say(item.kind === 'friend' ? `${item.label} moved in! 🐾` : `${item.label} is yours! ✨`);
      else if (r && r.why === 'treats') say(`${r.need} more 🐟 to go`);
      if (r && r.data) render(r.data);
      api.report('buy', { id: item.id, ok: !!(r && r.ok) });
    });
    return btn;
  }

  function render(d) {
    data = d;
    $('treats').textContent = String(d.treats);
    document.querySelectorAll('.cat-name').forEach((el) => { el.textContent = d.catName || 'her'; });
    // friends
    const fbox = $('friends');
    fbox.textContent = '';
    for (const f of d.friends) {
      const item = d.items.find((i) => i.id === `friend:${f.id}`);
      const extra = [];
      const home = d.companion === f.id;
      if (f.met) {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'home-btn';
        btn.textContent = home ? 'On the desktop ✓' : 'Bring to the desktop';
        btn.addEventListener('click', async () => render(await api.companion(home ? '' : f.id)));
        extra.push(btn);
      } else if (item) {
        if (item.free) {
          const n = document.createElement('div');
          n.className = 'about';
          n.textContent = item.free;
          extra.push(n);
        }
        extra.push(buyButton(item));
      }
      const pic = friendCanvas(f, !f.met);
      const c = card({ id: `friend:${f.id}`, pic, title: f.met ? f.name : '???', about: f.met ? f.about : 'Who could it be?', extra });
      c.classList.toggle('home', home);
      if (f.met) {
        const p = c.querySelector('.pic');
        p.classList.add('tap');
        p.title = `Say hi to ${f.name}`;
        p.addEventListener('click', () => api.say(f.id));
      }
      fbox.appendChild(c);
    }
    // the other items
    const ibox = $('items');
    ibox.textContent = '';
    for (const it of d.items.filter((i) => i.kind !== 'friend')) {
      let pic = it.icon;
      if (it.kind === 'drink' && window.Drinks) {
        const cv = document.createElement('canvas');
        if (window.Drinks.draw(cv, it.ref, 4)) pic = cv;
      }
      const where = { acc: 'Wear it: Customize → Accessories', drink: 'Pick it: Settings → Drink', toy: 'Play with it: right-click → Play' }[it.kind];
      const extra = [];
      if (it.owned) {
        const o = document.createElement('div');
        o.className = 'owned';
        o.textContent = 'Yours ✓';
        extra.push(o);
      } else extra.push(buyButton(it));
      ibox.appendChild(card({ id: it.id, pic, title: it.label, about: it.owned ? where : { acc: 'Something to wear', drink: 'A new drink for the counter', toy: 'A new toy for play time' }[it.kind], extra }));
    }
  }

  $('close').addEventListener('click', () => window.close());
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape') window.close(); });
  api.onChanged(render);
  api.get().then((d) => { render(d); api.report('ready', { treats: d.treats, items: d.items.length }); });
})();
