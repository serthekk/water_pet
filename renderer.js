'use strict';
// Page script. Loaded ONLY by index.html via <script>. Talks to main via window.api (preload.js).
(() => {
  const api = window.api;
  const pet = document.getElementById('pet');
  const cat = document.getElementById('sprite'); // canvas
  const zzz = document.getElementById('zzz');
  const countEl = document.getElementById('count-text');
  const bubble = document.getElementById('bubble');
  const bubbleText = document.getElementById('bubble-text');
  const hideBtn = document.getElementById('hide-btn');
  const resetBtn = document.getElementById('reset-btn');
  const quitBtn = document.getElementById('quit-btn');
  const restartBtn = document.getElementById('restart-btn');
  const settingsBtn = document.getElementById('settings-btn');
  const treatBtn = document.getElementById('treat-btn'); // Stage 10
  const grip = document.getElementById('resize-grip');

  const BUBBLE_MS = 10000;

  let volume = 0.5;
  let soundOn = true; // settings "soundEnabled": every sound checks it
  let cupChirp = true; // Stage 4: a logged drink chirps (then a click doesn't meow)
  let hatOn = false; // Stage 5: party hat (from the goal party until midnight)
  let eyeDx = 0; // Stage 7: -1 / 0 / 1, where the mouse is (from main)
  let moodNow = 'ok'; // Stage 9: 'happy' | 'ok' | 'sad' (from main's state)
  let bubbleTimer = null;
  let pressing = false; // left button is down on the cat

  window.addEventListener('error', (e) => api.report('error', { message: e.message, line: e.lineno }));
  window.addEventListener('unhandledrejection', (e) => api.report('error', { message: String(e.reason) }));

  // --- display -----------------------------------------------------------
  // The drink icon next to the counter: the cat bowl image, or a pixel-art drink (2 px cells).
  let shownDrink = null;
  function showDrink(id) {
    shownDrink = id;
    const c = document.getElementById('drink');
    const isGrid = window.Drinks.draw(c, id, 2);
    c.hidden = !isGrid;
    document.getElementById('bowl').hidden = isGrid;
    api.report('drink', { id, grid: isGrid });
  }
  function render(s) {
    if (typeof s.volume === 'number') volume = s.volume;
    if (typeof s.meowStyle === 'string') meowStyle = s.meowStyle;
    if (typeof s.sound === 'boolean') soundOn = s.sound;
    if (typeof s.cupChirp === 'boolean') cupChirp = s.cupChirp;
    if (typeof s.hat === 'boolean' && s.hat !== hatOn) { hatOn = s.hat; redrawNow(); }
    if (typeof s.treat === 'boolean' && s.treat !== !treatBtn.hidden) showTreat(s.treat);
    if (typeof s.mood === 'string' && s.mood !== moodNow) { moodNow = s.mood; window.__mood = moodNow; redrawNow(); }
    countEl.textContent = `${s.cups} / ${s.goal} ${s.word || 'cups'}`;
    if (s.drink && s.drink !== shownDrink) showDrink(s.drink);
    if (typeof s.mouseResize === 'boolean') document.body.classList.toggle('can-resize', s.mouseResize);
    if (Number.isInteger(s.size) && s.size !== CELL) {
      layout(s.size);
      if (anim) { anim = null; stopFrames(); }
      runBase();
      api.report('size', { size: s.size, canvas: { w: cat.width, h: cat.height, left: canvasLeft }, box: lastBox });
    }
    if (s.look) applyLook(s.look);
  }

  // Colours / pattern / tail / whiskers changed: redraw (main also sends 'colors-changed').
  function applyLook(l) {
    const key = JSON.stringify(l);
    if (key === lookKey) return;
    look = l;
    lookKey = key;
    drawn = null;
    if (anim) { anim = null; stopFrames(); }
    runBase(); // redraw in the new look
    api.report('look', { breed: look.breed, tail: look.tail, whiskers: look.whiskers, pattern: look.pattern, colors: look.colors, box: lastBox });
  }

  // --- sprite + animation ------------------------------------------------
  // Main sets the base pose (sit / sleep / walk) and asks for one-shot animations
  // (stretch / scratch). Frames change a few times a second at most: every repaint
  // of a transparent window costs a little, and she games.
  const S = window.CatSprite; // catsprite.js: layered, recolourable grids
  const SPRITE_TOP = 96; // #sprite top in the window (styles.css / main.js)
  let CELL = 8; // px per sprite cell = the cat size (whole numbers only)
  let canvasLeft = 0;

  // Must match main.js winSizeFor(): width max(240, 30 cells), canvas centred.
  function layout(cell) {
    CELL = cell;
    const w = S.CANVAS.cols * cell;
    const h = S.CANVAS.rows * cell;
    canvasLeft = Math.round((Math.max(240, w) - w) / 2);
    cat.width = w;
    cat.height = h;
    Object.assign(cat.style, { width: `${w}px`, height: `${h}px`, left: `${canvasLeft}px` });
    Object.assign(zzz.style, { left: `${Math.round(canvasLeft + 7.75 * cell)}px`, top: `${Math.round(SPRITE_TOP + 4.25 * cell)}px` });
    drawn = null;
    lastBox = null;
    if (typeof treatBtn !== 'undefined' && treatBtn && !treatBtn.hidden) placeTreat();
  }
  const g = cat.getContext('2d');
  let look = { ...S.PRESETS.gargorl, breed: 'gargorl', tail: true, whiskers: true }; // until main's state arrives
  let lookKey = '';
  let base = { pose: 'sit', facing: 1 };
  let anim = null; // one-shot name
  let frameTimer = null;
  let drawn = null; // key of the current frame
  let reportedPose = null;
  let lastBox = null;
  layout(CELL); // default 100%; main's state message brings the saved size

  const spriteProblems = S.validate();
  if (spriteProblems.length) api.report('error', { message: 'sprite problems: ' + spriteProblems.join('; ') });

  // opts (sleeping spots, Stage E): { spot, spotAlpha, place: {dx, dy}, overlay, lookDx }
  let lastArgs = null; // the frame on screen (redrawNow repaints it, e.g. when the hat changes)
  function redrawNow() { if (lastArgs) drawFrame(...lastArgs); }
  function drawFrame(pose, frame, facing, opts = {}) {
    lastArgs = [pose, frame, facing, opts];
    // Stage 7: sitting with open eyes and no look of her own -> pupils toward the cursor
    if (pose === 'sit' && opts.lookDx === undefined && eyeDx && (frame === 'sit' || frame === 'wag') && !opts.spot) opts = { ...opts, lookDx: eyeDx };
    const key = `${lookKey}|${pose}|${frame}|${facing}|${JSON.stringify(opts)}|${hatOn}|${moodNow}`;
    if (key === drawn) return;
    drawn = key;
    const scene = S.renderScene({
      pose, frame, facing, look: { ...look, mood: moodNow, ...(opts.lookDx ? { lookDx: opts.lookDx } : {}) },
      place: opts.place, spot: opts.spot, spotColors: look.spotColors, spotAlpha: opts.spotAlpha, overlay: opts.overlay,
      hat: hatOn, // Stage 5: party hat until midnight
      accessories: look.accessories, seasonal: look.seasonal, catName: look.catName, // Stage 8
      kneadProp: opts.kneadProp, // Stage 10
    });
    g.imageSmoothingEnabled = false;
    g.clearRect(0, 0, cat.width, cat.height);
    const paint = (grid) => grid.forEach((row, y) => row.forEach((col, x) => {
      if (!col) return;
      g.fillStyle = col;
      g.fillRect(x * CELL, y * CELL, CELL, CELL);
    }));
    paint(scene.under); // spot back + cat
    // whiskers: fine lines (about 1/6 of a sprite pixel thick, whole screen px), under the
    // front of a bed / box so they hide with her
    g.fillStyle = (look.colors && look.colors.whiskers) || '#d9dbe0';
    for (const [px, py, t] of S.whiskerSquares(scene.whiskers, CELL)) g.fillRect(px, py, t, t);
    paint(scene.over); // spot front + her paw / tail over the edge
    drawKitten(pose, frame, opts); // Stage 10
    // the name tag (Stage 8): her initial on the tag
    if (scene.tag && scene.tag.text) {
      const t = scene.tag;
      g.fillStyle = '#3b2f2f';
      g.font = `bold ${Math.max(7, Math.round(CELL * 1.6))}px 'Segoe UI', sans-serif`;
      g.textAlign = 'center';
      g.textBaseline = 'middle';
      g.fillText(t.text.charAt(0).toUpperCase(), (t.x + t.w / 2) * CELL, (t.y + t.h / 2) * CELL + 1);
    }
    // Hit area = the VISIBLE cat only (furniture never takes the mouse).
    const bb = scene.catBox;
    const box = bb && { x: canvasLeft + bb.x * CELL, y: SPRITE_TOP + bb.y * CELL, width: bb.w * CELL, height: bb.h * CELL };
    // the counter + bubble go above the hat too (it is not part of the hit area)
    const hatTop = scene.hatBox ? SPRITE_TOP + scene.hatBox.y * CELL : null;
    if (box) box.overTop = hatTop === null ? box.y : Math.min(box.y, hatTop);
    if (box && JSON.stringify(box) !== JSON.stringify(lastBox)) {
      lastBox = box;
      Object.assign(pet.style, { left: `${box.x}px`, top: `${box.y}px`, width: `${box.width}px`, height: `${box.height}px` });
      placeOverlays(box);
      sendHitRects(); // main needs these for presses Windows swallows
    }
    const sleeping = pose === 'sleep' || (opts.spot === 'box' && frame === 'blink' && opts.place && opts.place.dy === -5);
    zzz.classList.toggle('shown', sleeping);
    if (pose !== reportedPose) {
      reportedPose = pose;
      sendHitRects(); // the nose area only exists while she sits facing us
      api.report('pose', { pose, frame, facing, breed: look.breed, tail: look.tail, whiskers: look.whiskers, box, spot: opts.spot || null });
    }
  }

  // The counter + bubble sit just above her head wherever she is (on the cat tree too),
  // and the z z z float from her head.
  function placeOverlays(box) {
    const countTop = Math.max(36, (box.overTop === undefined ? box.y : box.overTop) - 24);
    document.getElementById('count').style.top = `${countTop}px`;
    bubble.style.top = `${countTop - 4}px`;
    // z z z: over her head, above the counter (never on top of the bowl / numbers)
    Object.assign(zzz.style, { left: `${Math.round(box.x + 6)}px`, top: `${Math.max(0, countTop - 40)}px` });
  }

  // --- Stage 10: the fish treat + the kitten -----------------------------------------------
  const FISH = { grid: ['..KKKK....', '.KOOOOK.KK', 'KEOOOoOKoK', '.KOOOoK.KK', '..KKKK....'], colors: { K: '#3b2f2f', O: '#ff9a3c', o: '#e07a1f', E: '#2b1d14' } };
  function showTreat(on) {
    treatBtn.hidden = !on;
    if (on) placeTreat();
    sendHitRects(); // main must know where it is (presses Windows swallows)
    api.report('treat', { shown: !!on });
  }
  function placeTreat() {
    const sc = Math.max(2, Math.round(CELL / 2));
    const cv = document.getElementById('treat-cv');
    cv.width = FISH.grid[0].length * sc;
    cv.height = FISH.grid.length * sc;
    const tg = cv.getContext('2d');
    tg.imageSmoothingEnabled = false;
    FISH.grid.forEach((row, y) => [...row].forEach((ch, x) => {
      if (ch === '.') return;
      tg.fillStyle = FISH.colors[ch];
      tg.fillRect(x * sc, y * sc, sc, sc);
    }));
    // on the floor to her left (outside her hit area; it may sit in front of the kitten)
    Object.assign(treatBtn.style, { left: `${Math.round(canvasLeft + 4 * CELL - cv.width / 2)}px`, top: `${Math.round(SPRITE_TOP + S.CANVAS.rows * CELL - cv.height - 2)}px` });
  }
  // The kitten: drawn small in the free space to the cat's left, copying what she does.
  // Hidden while she walks / crouches / pounces or sleeps on a spot (no room there).
  function drawKitten(pose, frame, opts) {
    const k = look.kitten;
    window.__kitten = null;
    window.__friend = null;
    if (opts.spot) return;
    if (look.friend && window.Friends && window.Friends.FRIENDS[look.friend]) return drawFriend(look.friend, pose, frame);
    if (!k) return;
    let kp = 'sit';
    let kf = frame === 'blink' ? 'blink' : frame === 'squint' ? 'squint' : 'sit';
    let room = 8 * CELL; // left of the sitting cat
    let kc = Math.max(2, Math.round(CELL / 3));
    if (pose === 'sleep') { kp = 'sleep'; kf = 'a'; room = 5 * CELL; kc = Math.max(2, Math.floor(CELL / 4)); }
    else if (['walk', 'crouch', 'pounce'].includes(pose)) return;
    const grid = S.render(kp, kf, { ...k }, 1);
    const bb = S.bbox(grid);
    if (!bb) return;
    while (kc > 2 && bb.w * kc > room - 2) kc -= 1;
    if (bb.w * kc > room - 2) return;
    const x0 = Math.round(room - 2 - bb.w * kc);
    const y0 = cat.height - bb.h * kc;
    grid.forEach((row, y) => row.forEach((col, x) => {
      if (!col) return;
      g.fillStyle = col;
      g.fillRect(x0 + (x - bb.x) * kc, y0 + (y - bb.y) * kc, kc, kc);
    }));
    window.__kitten = { pose: kp, kc, x: x0, w: bb.w * kc }; // selftest
  }

  // Her friend (Shop): in the same free space to her left, blinking when she blinks and
  // sleeping (eyes closed) when she sleeps. Not part of her hit area.
  function drawFriend(id, pose, frame) {
    if (['walk', 'crouch', 'pounce'].includes(pose)) return;
    const { w, h } = window.Friends.size(id);
    const room = (pose === 'sleep' ? 5 : 8) * CELL - 2;
    let fc = Math.max(2, Math.round(CELL / 3));
    while (fc > 2 && w * fc > room) fc -= 1;
    if (w * fc > room) return;
    const closed = pose === 'sleep' || frame === 'blink' || frame === 'squint';
    const x0 = Math.round(room - w * fc);
    const y0 = cat.height - h * fc;
    for (const [x, y, col] of window.Friends.cells(id, closed)) {
      g.fillStyle = col;
      g.fillRect(x0 + x * fc, y0 + y * fc, fc, fc);
    }
    window.__friend = { id, fc, x: x0, w: w * fc, closed }; // selftest
  }

  function stopFrames() {
    clearTimeout(frameTimer);
    frameTimer = null;
  }

  // Loop a list of [pose, frame, ms, opts?] steps; `once` = one-shot then back to base.
  function sequence(steps, once) {
    stopFrames();
    let i = 0;
    const step = () => {
      if (i >= steps.length) {
        if (once) { const done = anim; anim = null; api.report('anim-done', { name: done }); return runBase(); }
        i = 0;
      }
      const [pose, frame, ms, opts] = steps[i++];
      drawFrame(pose, frame, base.facing, opts || {});
      frameTimer = setTimeout(step, ms);
    };
    step();
  }

  // --- sleeping spots (Stage E) ------------------------------------------------
  const sceneOf = (spot) => S.SPOT_CAT[spot && spot !== 'none' ? spot : 'none'];
  const spotOpts = (spot, extra = {}) => {
    const sc = sceneOf(spot);
    return spot && spot !== 'none' ? { spot, place: sc.place, overlay: sc.overlay, ...extra } : { place: sc.place, ...extra };
  };
  const fade = (spot, alphas, pose = 'sit', frame = 'sit', extra = {}) =>
    alphas.map((a) => [pose, frame, 110, { spot, spotAlpha: a, ...extra }]); // stepped: 4 x 110 ms
  const STRETCH = [['stretch', 'yawn', 350], ['stretch', 'tall', 1100], ['stretch', 'yawn', 300]];
  // Going to sleep: the spot fades in, she hops onto / into it and curls up.
  function enterSteps(spot) {
    if (!spot || spot === 'none') return [['sit', 'blink', 300]];
    const IN = [0.25, 0.5, 0.75, 1];
    if (spot === 'box') {
      // "if I fits, I sits": crouch, wiggle the hindquarters, hop in
      return [
        ['crouch', 'a', 200, { place: { dx: -3 } }], ['crouch', 'b', 170, { place: { dx: -3 } }],
        ['crouch', 'a', 170, { place: { dx: -3 } }], ['crouch', 'b', 170, { place: { dx: -3 } }],
        ...IN.map((a) => ['pounce', 'a', 90, { spot, spotAlpha: a, place: { dy: 9 } }]),
        ['sit', 'sit', 220, spotOpts('box', { place: { dy: -2 } })], // lands inside
        ['sit', 'blink', 200, spotOpts('box')],
      ];
    }
    if (spot === 'tree') {
      return [...fade(spot, IN), ['pounce', 'a', 170, { spot, place: { dy: 8 } }], ['pounce', 'a', 170, { spot, place: { dy: 14 } }],
        ['sleep', 'a', 300, spotOpts('tree')]];
    }
    return [...fade(spot, IN), ['sit', 'sit', 150, { spot, place: { dy: 1 } }], ['sleep', 'a', 300, spotOpts('bed')]];
  }
  // Waking up: (box: ears pop up, peek, hop out), stretch + yawn, the spot fades out.
  function wakeSteps(spot) {
    if (!spot || spot === 'none') return [...STRETCH, ['sit', 'blink', 200]];
    const OUT = [0.75, 0.5, 0.25];
    const withSpot = STRETCH.map(([p, f, ms]) => [p, f, ms, { spot }]);
    if (spot === 'box') {
      return [['sit', 'blink', 380, spotOpts('box', { place: { dy: -4 } })], ['sit', 'sit', 380, spotOpts('box', { place: { dy: -2 } })],
        ['pounce', 'a', 200, { spot, place: { dy: 8 } }], ...withSpot, ...fade(spot, OUT, 'sit', 'blink')];
    }
    return [['sit', 'sit', 200, { spot }], ...withSpot, ...fade(spot, OUT, 'sit', 'blink')];
  }
  function peekSteps(lookDx) {
    return [['sit', 'blink', 250, spotOpts('box', { place: { dy: -4 } })], ['sit', 'sit', 1300, spotOpts('box', { place: { dy: -2 }, lookDx })],
      ['sit', 'blink', 250, spotOpts('box', { place: { dy: -4 } })]];
  }

  function runBase() {
    if (anim) return; // a one-shot is playing; it returns here when done
    if (base.pose === 'sleep') {
      const sc = sceneOf(base.spot);
      return sequence(sc.frames.map((f) => [sc.pose, f, 1400, spotOpts(base.spot)]));
    }
    if (base.pose === 'walk') return sequence([['walk', 'a', 150], ['walk', 'b', 150], ['walk', 'c', 150], ['walk', 'd', 150]]);
    // Sitting: idle life in stepped pixel timing. Every few seconds either a blink
    // (2 frames) or a small tail wag (tail tip flicks right twice); nothing in between,
    // so the window only repaints on those few frames.
    stopFrames();
    drawFrame('sit', 'sit', 1);
    const steps = (list, done) => {
      const [frame, ms] = list[0];
      drawFrame('sit', frame, 1);
      frameTimer = setTimeout(() => (list.length > 1 ? steps(list.slice(1), done) : done()), ms);
    };
    const idle = () => {
      const blink = [['blink', 160], ['sit', 0]];
      const wag = [['wag', 220], ['sit', 220], ['wag', 220], ['sit', 0]];
      // Stage 9 mood: a happy cat wags more, a sad one not at all
      const wagChance = moodNow === 'sad' ? 0 : moodNow === 'happy' ? 0.6 : 0.4;
      steps(Math.random() < wagChance ? wag : blink, () => { frameTimer = setTimeout(idle, 2200 + Math.random() * 3800); });
      window.__idleLife = (window.__idleLife || 0) + 1; // read by the selftest (no log spam)
    };
    frameTimer = setTimeout(idle, 2200 + Math.random() * 3800);
  }

  const ANIMS = {
    stretch: [['stretch', 'yawn', 350], ['stretch', 'tall', 1100], ['stretch', 'yawn', 300], ['sit', 'blink', 200]],
    scratch: Array.from({ length: 12 }, (_, i) => ['scratch', i % 2 ? 'b' : 'a', 220]),
    belly: [['belly', 'a', 3000]], // petted: belly up ~3 s
    boop: [['sit', 'blink', 110], ['sit', 'sit', 120], ['sit', 'blink', 110], ['sit', 'squint', 500]], // surprised blink
    happy: [['sit', 'squint', 900], ['sit', 'blink', 120], ['sit', 'squint', 600]], // a drink was logged (Stage 4)
    // Stage 7 idle moves
    yawn: [['yawn', 'yawn', 1100], ['sit', 'blink', 180], ['sit', 'sit', 200]],
    groom: [...Array.from({ length: 10 }, (_, i) => ['groom', i % 2 ? 'b' : 'a', 260]), ['sit', 'blink', 180]],
    look: [['sit', 'sit', 800, { lookDx: -1 }], ['sit', 'blink', 140, { lookDx: -1 }], ['sit', 'sit', 900, { lookDx: 1 }], ['sit', 'sit', 500, { lookDx: 0 }]],
    // Stage 10
    knead: Array.from({ length: 32 }, (_, i) => ['knead', i % 2 ? 'b' : 'a', 320]), // ~10 s
    chomp: [['yawn', 'yawn', 150], ['sit', 'squint', 150], ['yawn', 'yawn', 150], ['sit', 'squint', 150], ['yawn', 'yawn', 150], ['sit', 'squint', 900]],
    tailcurl: [['sit', 'wag', 600], ['sit', 'sit', 450], ['sit', 'wag', 900], ['sit', 'sit', 300], ['sit', 'wag', 400], ['sit', 'sit', 200]],
    // new moves: a contented loaf (paws tucked in), and a little wave hello
    loaf: [['loaf', 'open', 900], ['loaf', 'a', 2200], ['loaf', 'b', 300], ['loaf', 'a', 2200], ['sit', 'blink', 200]],
    wave: [['wave', 'a', 260], ['wave', 'b', 260], ['wave', 'a', 260], ['wave', 'b', 260], ['wave', 'a', 400], ['sit', 'squint', 400]],
  };
  function playAnim(name, a = {}) {
    let steps = ANIMS[name];
    if (name === 'sleep-enter') steps = enterSteps(a.spot);
    if (name === 'wake') steps = wakeSteps(a.spot);
    if (name === 'peek') steps = peekSteps(a.lookDx || 0);
    if (name === 'knead-stop') return stopKnead('main');
    if (name === 'knead') steps = ANIMS.knead.map(([p, f, ms]) => [p, f, ms, { kneadProp: a.prop === 'dough' ? 'dough' : 'blanket' }]); // Stage 10: a blanket or dough
    if (!steps) return;
    if (anim === 'knead' && name !== 'knead') stopKneadPurr(); // something else takes over
    anim = name;
    api.report('anim', { name, spot: a.spot, forever: !!a.forever });
    if (name === 'knead') {
      // making biscuits: a soft purr all along; asked for from the menu = until she's stopped
      stopKneadPurr();
      purrFor(a.forever ? 4 : 10.2, true);
      if (a.forever) kneadPurr = setInterval(() => { if (anim === 'knead') purrFor(4, true); else stopKneadPurr(); }, 3000);
      return sequence(steps, !a.forever);
    }
    sequence(steps, true);
  }
  let kneadPurr = null;
  function stopKneadPurr() {
    clearInterval(kneadPurr);
    kneadPurr = null;
  }
  function stopKnead(why) {
    stopKneadPurr();
    if (anim !== 'knead') return;
    anim = null;
    api.report('anim-done', { name: 'knead', why });
    runBase();
  }

  function hop() {
    cat.classList.remove('hop');
    void cat.offsetWidth; // restart the animation
    cat.classList.add('hop');
  }
  cat.addEventListener('animationend', (e) => {
    if (e.animationName === 'hop') cat.classList.remove('hop');
  });

  // --- sound (Web Audio) -------------------------------------------------
  // Each clip is decoded once. Every meow gets its own source node, and a meow
  // that is still playing is faded out (never cut mid-waveform -> no clicks/tearing).
  const FADE_S = 0.04;
  let meowStyle = 'random';
  let lastStyle = null;
  const ctx = new AudioContext({ latencyHint: 'playback' });
  let current = null; // { src, gain }
  let buffers = new Map(); // id -> AudioBuffer
  let loadGen = 0;

  // Her own files: same cleanup as make_meows.js (minus ffmpeg's denoiser), done here so
  // no tools are needed on her PC. mono -> trim silence -> max 4 s -> highpass 250 Hz ->
  // lowpass 9 kHz x2 -> fades -> loudness match -> peak <= -3 dBFS.
  const CLEAN = { rate: 48000, maxS: 4, trimDb: -45, targetRmsDb: -12, ceiling: 0.7, fadeIn: 0.012, fadeOut: 0.06 };
  async function cleanClip(src) {
    const n = src.length;
    const mono = new Float32Array(n);
    for (let c = 0; c < src.numberOfChannels; c++) {
      const d = src.getChannelData(c);
      for (let i = 0; i < n; i++) mono[i] += d[i] / src.numberOfChannels;
    }
    let peak = 0;
    for (let i = 0; i < n; i++) peak = Math.max(peak, Math.abs(mono[i]));
    if (peak < 0.001) throw new Error('silent file');
    const thr = peak * Math.pow(10, CLEAN.trimDb / 20);
    let a = 0;
    let b = n - 1;
    while (a < n && Math.abs(mono[a]) < thr) a++;
    while (b > a && Math.abs(mono[b]) < thr) b--;
    a = Math.max(0, a - Math.round(0.01 * src.sampleRate));
    b = Math.min(n, b + Math.round(0.05 * src.sampleRate));
    b = Math.min(b, a + Math.round(CLEAN.maxS * src.sampleRate));
    const len = b - a;
    if (len < 0.05 * src.sampleRate) throw new Error('too short');

    const outLen = Math.ceil((len * CLEAN.rate) / src.sampleRate);
    const off = new OfflineAudioContext(1, outLen, CLEAN.rate);
    const inBuf = off.createBuffer(1, len, src.sampleRate);
    inBuf.copyToChannel(mono.subarray(a, b), 0);
    const s = off.createBufferSource();
    s.buffer = inBuf;
    const hp = new BiquadFilterNode(off, { type: 'highpass', frequency: 250, Q: -3.01 });
    const lp1 = new BiquadFilterNode(off, { type: 'lowpass', frequency: 9000, Q: -3.01 });
    const lp2 = new BiquadFilterNode(off, { type: 'lowpass', frequency: 9000, Q: -3.01 });
    s.connect(hp).connect(lp1).connect(lp2).connect(off.destination);
    s.start();
    const out = await off.startRendering();
    const d = out.getChannelData(0);

    const fin = Math.round(CLEAN.fadeIn * CLEAN.rate);
    const fout = Math.min(Math.round(CLEAN.fadeOut * CLEAN.rate), Math.floor(d.length / 4));
    for (let i = 0; i < fin && i < d.length; i++) d[i] *= i / fin;
    for (let i = 0; i < fout; i++) d[d.length - 1 - i] *= i / fout;

    // Loudness: loudest 50 ms window to target, then cap the peak at the ceiling.
    const w = Math.round(0.05 * CLEAN.rate);
    let rmsPeak = 0;
    let p2 = 0;
    for (let i = 0; i < d.length; i += w) {
      let sum = 0;
      const end = Math.min(d.length, i + w);
      for (let j = i; j < end; j++) sum += d[j] * d[j];
      rmsPeak = Math.max(rmsPeak, Math.sqrt(sum / (end - i)));
    }
    for (let i = 0; i < d.length; i++) p2 = Math.max(p2, Math.abs(d[i]));
    let gain = Math.pow(10, CLEAN.targetRmsDb / 20) / Math.max(rmsPeak, 1e-6);
    gain = Math.min(gain, CLEAN.ceiling / Math.max(p2, 1e-6));
    let finalPeak = 0;
    for (let i = 0; i < d.length; i++) {
      d[i] *= gain;
      finalPeak = Math.max(finalPeak, Math.abs(d[i]));
    }
    return {
      buffer: out,
      stats: { seconds: +out.duration.toFixed(2), srcSeconds: +src.duration.toFixed(2), peak: +finalPeak.toFixed(3), channels: 1, sampleRate: out.sampleRate, gainDb: +(20 * Math.log10(gain)).toFixed(1) },
    };
  }

  async function loadMeows() {
    const gen = ++loadGen;
    const clips = await api.getMeows();
    const next = new Map();
    const cleaned = {};
    await Promise.all(clips.map(async (c) => {
      if (!c.data) return api.report('sound-skipped', { id: c.id, reason: 'unreadable' });
      try {
        const bytes = c.data; // Uint8Array; decodeAudioData needs its own ArrayBuffer
        const decoded = await ctx.decodeAudioData(bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength));
        if (c.clean) {
          const r = await cleanClip(decoded);
          next.set(c.id, r.buffer);
          cleaned[c.id] = r.stats;
        } else {
          next.set(c.id, decoded);
        }
      } catch (err) {
        api.report('sound-skipped', { id: c.id, label: c.label, reason: String(err && err.message ? err.message : err) });
      }
    }));
    if (gen !== loadGen) return; // a newer reload started meanwhile
    buffers = next;
    api.report('meows-loaded', {
      styles: [...buffers.keys()],
      seconds: Object.fromEntries([...buffers].map(([id, b]) => [id, +b.duration.toFixed(2)])),
      cleaned,
      sampleRate: ctx.sampleRate,
      state: ctx.state,
    });
  }

  let meowsReady = loadMeows().catch((err) => api.report('error', { message: 'meow load failed: ' + String(err) }));
  api.onMeowsChanged(() => {
    meowsReady = loadMeows().catch((err) => api.report('error', { message: 'meow reload failed: ' + String(err) }));
  });

  function pickStyle(style) {
    if (style !== 'random' && buffers.has(style)) return style;
    const all = [...buffers.keys()];
    const ids = all.filter((id) => id !== lastStyle);
    return ids.length ? ids[Math.floor(Math.random() * ids.length)] : all[0];
  }

  async function playMeow(style = meowStyle, level = volume) { // level: read NOW, before any await
    if (!soundOn) return api.report('audio', { ok: true, muted: true, requested: style });
    try {
      await meowsReady;
      if (ctx.state !== 'running') await ctx.resume();
      const id = pickStyle(style);
      const buf = buffers.get(id);
      if (!buf) throw new Error('no meow clips loaded');
      const now = ctx.currentTime;
      let interrupted = false;
      if (current) {
        // Fade the previous meow out instead of cutting it.
        const prev = current;
        prev.gain.gain.cancelScheduledValues(now);
        prev.gain.gain.setValueAtTime(prev.gain.gain.value, now);
        prev.gain.gain.linearRampToValueAtTime(0, now + FADE_S);
        try { prev.src.stop(now + FADE_S + 0.01); } catch (_) { /* already stopped */ }
        interrupted = true;
      }
      const vol = Math.min(1, Math.max(0, level));
      const gain = ctx.createGain();
      gain.gain.value = vol;
      const src = ctx.createBufferSource();
      src.buffer = buf;
      src.connect(gain).connect(ctx.destination);
      const node = { src, gain };
      src.onended = () => {
        src.disconnect();
        gain.disconnect();
        if (current === node) current = null;
      };
      src.start(now + (interrupted ? FADE_S / 2 : 0));
      current = node;
      lastStyle = id;
      api.report('audio', { ok: true, style: id, requested: style, volume: vol, interrupted, state: ctx.state });
    } catch (err) {
      api.report('audio', { ok: false, error: String(err) });
    }
  }

  // --- bubble ------------------------------------------------------------
  // persistent: stays until main says a cup was logged / the reminder was dismissed.
  // kind: 'water' (cup reminder) or 'alarm'. A logged cup only clears the water bubble.
  let bubbleKind = null;
  function showBubble(text, persistent, kind = 'water', small = false) {
    bubbleText.textContent = kind === 'alarm' ? `⏰ ${text}` : text;
    bubble.classList.add('shown');
    bubble.classList.toggle('small', !!small); // Stage 9: over a fullscreen game
    bubble.classList.toggle('alarm', kind === 'alarm');
    bubbleKind = kind;
    clearTimeout(bubbleTimer);
    if (!persistent) bubbleTimer = setTimeout(() => hideBubble('timeout'), BUBBLE_MS);
    api.report('bubble', { shown: true, text, kind, persistent: !!persistent, small: !!small });
  }
  function hideBubble(reason) {
    if (!bubble.classList.contains('shown')) return;
    clearTimeout(bubbleTimer);
    bubble.classList.remove('shown', 'alarm', 'small');
    bubbleKind = null;
    api.report('bubble', { shown: false, reason });
  }

  // --- mouse --------------------------------------------------------------
  // Windows can swallow the PRESS on a window that never takes focus (the cat never
  // does, so it can't steal focus from a game); the RELEASE always arrives. So:
  //  * a press is started by whichever comes first: this page's pointerdown, or main
  //    seeing Windows' WM_MOUSEACTIVATE (works even when the press is swallowed);
  //  * this page reports every left RELEASE (mouseup); main decides click / drag / resize;
  //  * the hover buttons act on release too.
  // Main needs to know where things are for the swallowed-press case:
  function sendHitRects() {
    const r = (el) => {
      const b = el.getBoundingClientRect();
      return { x: Math.round(b.x), y: Math.round(b.y), width: Math.round(b.width), height: Math.round(b.height) };
    };
    const n = S.noseRect(reportedPose);
    const nose = n && { x: canvasLeft + n.x * CELL, y: SPRITE_TOP + n.y * CELL, width: n.w * CELL, height: n.h * CELL };
    api.hitRects({ pet: r(pet), grip: r(grip), buttons: [resetBtn, hideBtn, restartBtn, quitBtn, settingsBtn, treatBtn].map(r), nose });
  }

  // --- petting (Stage 3) ----------------------------------------------------
  // Stroking = mouse travel over her with no button held, summed over a rolling 1.2 s.
  // ~250 px of travel = one pet (main owns the 4 s cooldown and the counters).
  const STROKE_WINDOW_MS = 1200;
  const STROKE_PX = 250;
  let strokes = []; // [time, px]
  let lastMove = null;
  let lastAsk = 0;
  pet.addEventListener('pointermove', (e) => {
    if (e.buttons !== 0 || pressing || e.target.closest('button') || e.target === grip) {
      lastMove = null;
      return;
    }
    // SCREEN coordinates: when the window moves or resizes under a still mouse (drag,
    // chase, nap slide, wheel resize) the page sees fake "movement" in client coords.
    const now = performance.now();
    if (lastMove && now - lastMove.t < 200) strokes.push([now, Math.hypot(e.screenX - lastMove.x, e.screenY - lastMove.y)]);
    lastMove = { x: e.screenX, y: e.screenY, t: now };
    strokes = strokes.filter(([t]) => now - t <= STROKE_WINDOW_MS);
    const travel = strokes.reduce((a, [, d]) => a + d, 0);
    if (travel >= STROKE_PX && now - lastAsk > 1000) {
      lastAsk = now;
      strokes = [];
      api.pet().then((r) => api.report('stroke', { travel: Math.round(travel), ...r }));
    }
  });
  pet.addEventListener('pointerleave', () => { lastMove = null; });

  // Pixel hearts floating up from her head.
  function hearts(n) {
    const box = $hearts;
    const scale = Math.max(2, Math.round(CELL / 2));
    const grid = S.renderProp('heart');
    for (let i = 0; i < n; i++) {
      const c = document.createElement('canvas');
      c.width = grid[0].length * scale;
      c.height = grid.length * scale;
      const hg = c.getContext('2d');
      grid.forEach((row, y) => row.forEach((col, x) => { if (col) { hg.fillStyle = col; hg.fillRect(x * scale, y * scale, scale, scale); } }));
      const b = lastBox || { x: 60, y: 110, width: 140 };
      c.style.left = `${Math.round(b.x + b.width * (0.2 + Math.random() * 0.6) - c.width / 2)}px`;
      c.style.top = `${Math.round(b.y + 8)}px`;
      c.style.setProperty('--dx', `${Math.round((Math.random() - 0.5) * 30)}px`);
      c.style.animationDelay = `${i * 220}ms`;
      c.addEventListener('animationend', () => c.remove());
      box.appendChild(c);
    }
  }
  const $hearts = document.getElementById('hearts');

  // Purr: brown noise -> low-pass -> amplitude-modulated at ~25 Hz -> fade in/out.
  // Only ever one purr: a new pet during a purr extends it instead of stacking.
  let purr = null; // { src, lfo, out, endAt }
  let brown = null;
  function brownNoise() {
    if (brown) return brown;
    const len = ctx.sampleRate * 2;
    brown = ctx.createBuffer(1, len, ctx.sampleRate);
    const d = brown.getChannelData(0);
    let last = 0;
    for (let i = 0; i < len; i++) {
      last = (last + 0.02 * (Math.random() * 2 - 1)) / 1.02;
      d[i] = last * 3.5;
    }
    return brown;
  }
  function purrFor(sec, quiet) {
    if (!soundOn) return api.report('purr', { muted: true });
    if (ctx.state !== 'running') ctx.resume();
    const now = ctx.currentTime;
    const level = Math.min(1, Math.max(0, volume)) * (quiet ? 0.3 : 0.9);
    const shape = (p) => {
      const g = p.out.gain;
      g.cancelScheduledValues(now);
      g.setValueAtTime(g.value, now);
      g.linearRampToValueAtTime(level, now + 0.35); // gentle fade-in
      g.setValueAtTime(level, Math.max(now + 0.35, p.endAt - 0.7));
      g.linearRampToValueAtTime(0, p.endAt); // gentle fade-out
      p.src.stop(p.endAt + 0.05);
      p.lfo.stop(p.endAt + 0.05);
    };
    if (purr) {
      purr.endAt = Math.max(purr.endAt, now + sec);
      shape(purr);
      return api.report('purr', { extended: true, until: +(purr.endAt - now).toFixed(2), level: +level.toFixed(2), quiet: !!quiet });
    }
    const src = ctx.createBufferSource();
    src.buffer = brownNoise();
    src.loop = true;
    const lp = ctx.createBiquadFilter();
    lp.type = 'lowpass';
    lp.frequency.value = 320;
    const am = ctx.createGain();
    am.gain.value = 0.55;
    const lfo = ctx.createOscillator();
    lfo.frequency.value = 25; // the purr rumble
    const depth = ctx.createGain();
    depth.gain.value = 0.45;
    lfo.connect(depth).connect(am.gain);
    const out = ctx.createGain();
    out.gain.value = 0;
    src.connect(lp).connect(am).connect(out).connect(ctx.destination);
    const p = { src, lfo, out, endAt: now + sec };
    purr = p;
    src.onended = () => {
      [src, lp, am, lfo, depth, out].forEach((n) => { try { n.disconnect(); } catch (_) { /* gone */ } });
      if (purr === p) purr = null;
    };
    src.start(now);
    lfo.start(now);
    shape(p);
    api.report('purr', { started: true, seconds: sec, level: +level.toFixed(2), quiet: !!quiet });
  }
  window.__purrActive = () => !!purr; // selftest: never more than one

  // Nose boop squeak: a tiny rising chirp.
  function squeak(quiet) {
    if (!soundOn) return api.report('squeak', { muted: true });
    const now = ctx.currentTime;
    const o = ctx.createOscillator();
    const g = ctx.createGain();
    o.type = 'sine';
    o.frequency.setValueAtTime(1700, now);
    o.frequency.exponentialRampToValueAtTime(2700, now + 0.08);
    const lvl = Math.min(1, Math.max(0, volume)) * (quiet ? 0.1 : 0.25);
    g.gain.setValueAtTime(0, now);
    g.gain.linearRampToValueAtTime(lvl, now + 0.01);
    g.gain.exponentialRampToValueAtTime(0.0001, now + 0.12);
    o.connect(g).connect(ctx.destination);
    o.onended = () => { o.disconnect(); g.disconnect(); };
    o.start(now);
    o.stop(now + 0.14);
    api.report('squeak', { ok: true });
  }

  // --- Party (Stage 5) -------------------------------------------------------------
  // Disco ball drops in above her, coloured beams + light spots sweep around it, pulsing to
  // a short synthesized loop (kick, hi-hat, arpeggio) read through an AnalyserNode. No music
  // -> the lights pulse to a timed beat. Drawn at ~12 fps in chunky pixels (light on games).
  const partyCv = document.getElementById('party');
  const BEAM_COLORS = ['#ff5fa2', '#ffd23f', '#5fd3ff', '#b07bff', '#7dff8a', '#ff9a3c'];
  let party = null; // { timer, start, ms, analyser, nodes, peak, frames, angle }
  const BPM = 124;
  const BEAT = 60 / BPM;

  function partyMusic(seconds, vol) {
    if (ctx.state !== 'running') ctx.resume();
    const t0 = ctx.currentTime + 0.05;
    const master = ctx.createGain();
    const level = Math.min(1, Math.max(0, vol)) * 0.35; // quiet: it plays over her game
    master.gain.setValueAtTime(0, t0);
    master.gain.linearRampToValueAtTime(level, t0 + 0.6);
    master.gain.setValueAtTime(level, t0 + seconds - 2);
    master.gain.linearRampToValueAtTime(0, t0 + seconds);
    // instruments -> mix -> analyser -> master (volume) -> speakers: the analyser hears the
    // loop BEFORE the volume, so the lights are just as lively at a low volume
    const mix = ctx.createGain();
    const analyser = ctx.createAnalyser();
    analyser.fftSize = 256;
    mix.connect(analyser);
    analyser.connect(master);
    master.connect(ctx.destination);
    const nodes = [master, analyser, mix];
    const noise = (() => {
      const b = ctx.createBuffer(1, ctx.sampleRate * 0.1, ctx.sampleRate);
      const d = b.getChannelData(0);
      for (let i = 0; i < d.length; i++) d[i] = Math.random() * 2 - 1;
      return b;
    })();
    const kick = (t) => {
      const o = ctx.createOscillator();
      const g2 = ctx.createGain();
      o.frequency.setValueAtTime(140, t);
      o.frequency.exponentialRampToValueAtTime(45, t + 0.12);
      g2.gain.setValueAtTime(0.9, t);
      g2.gain.exponentialRampToValueAtTime(0.001, t + 0.18);
      o.connect(g2).connect(mix);
      o.start(t);
      o.stop(t + 0.2);
    };
    const hat = (t) => {
      const s = ctx.createBufferSource();
      s.buffer = noise;
      const hp = ctx.createBiquadFilter();
      hp.type = 'highpass';
      hp.frequency.value = 7000;
      const g2 = ctx.createGain();
      g2.gain.setValueAtTime(0.25, t);
      g2.gain.exponentialRampToValueAtTime(0.001, t + 0.05);
      s.connect(hp).connect(g2).connect(mix);
      s.start(t);
      s.stop(t + 0.06);
    };
    const note = (t, f) => {
      const o = ctx.createOscillator();
      const g2 = ctx.createGain();
      o.type = 'square';
      o.frequency.value = f;
      g2.gain.setValueAtTime(0.06, t);
      g2.gain.exponentialRampToValueAtTime(0.001, t + BEAT / 4 - 0.01);
      o.connect(g2).connect(mix);
      o.start(t);
      o.stop(t + BEAT / 4);
    };
    // C - Am - F - G, one bar each, arpeggio in 16ths
    const CHORDS = [[523.25, 659.25, 783.99, 1046.5], [440, 523.25, 659.25, 880], [349.23, 440, 523.25, 698.46], [392, 493.88, 587.33, 783.99]];
    for (let beat = 0; beat * BEAT < seconds - 1; beat++) {
      const t = t0 + beat * BEAT;
      kick(t);
      hat(t + BEAT / 2);
      const chord = CHORDS[Math.floor(beat / 4) % CHORDS.length];
      for (let s = 0; s < 4; s++) note(t + (s * BEAT) / 4, chord[(beat * 4 + s) % chord.length]);
    }
    return { analyser, nodes, buf: new Uint8Array(analyser.fftSize) };
  }

  function partyLevel(p, elapsed) {
    if (p.audio) {
      p.audio.analyser.getByteTimeDomainData(p.audio.buf);
      let sum = 0;
      for (const v of p.audio.buf) sum += ((v - 128) / 128) ** 2;
      return Math.min(1, Math.sqrt(sum / p.audio.buf.length) * 2.5);
    }
    const phase = (elapsed / 1000 / BEAT) % 1; // timed beat: a flash on every beat
    return Math.max(0.15, Math.exp(-phase * 4));
  }

  function drawParty() {
    const p = party;
    if (!p) return;
    const elapsed = performance.now() - p.start;
    const W = partyCv.width;
    const H = partyCv.height;
    const pg = partyCv.getContext('2d');
    pg.imageSmoothingEnabled = false;
    pg.clearRect(0, 0, W, H);
    const lvl = partyLevel(p, elapsed);
    p.peak = Math.max(p.peak, lvl);
    p.frames += 1;
    // fade: in over 0.6 s, out over the last 2 s
    const fade = Math.min(1, elapsed / 600, Math.max(0, (p.ms - elapsed) / 2000));
    pg.globalAlpha = fade;
    const sc = Math.max(3, Math.round(CELL * 0.6)); // ball pixel size (whole px)
    const ball = S.renderProp('ball');
    const bw = ball[0].length * sc;
    const bh = ball.length * sc;
    const cx = Math.round((lastBox ? lastBox.x + lastBox.width / 2 : W / 2) - bw / 2);
    const drop = Math.min(1, elapsed / 700); // the ball drops in from above
    const by = Math.round(-bh + (bh + 2) * drop);
    const ox = cx + bw / 2;
    const oy = by + bh * 0.6;
    // beams: chunky squares along 6 rays turning around the ball
    p.angle += 0.09;
    const px = Math.max(3, Math.round(CELL / 2.5));
    for (let i = 0; i < BEAM_COLORS.length; i++) {
      const a = p.angle + (i * Math.PI * 2) / BEAM_COLORS.length;
      pg.fillStyle = BEAM_COLORS[i];
      for (let r = bw * 0.6; r < Math.max(W, H); r += px * 1.6) {
        const x = Math.round((ox + Math.cos(a) * r) / px) * px;
        const y = Math.round((oy + Math.sin(a) * r) / px) * px;
        if (x < -px || y < -px || x > W || y > H) break;
        pg.globalAlpha = fade * (0.3 + 0.6 * lvl) * Math.max(0.35, 1 - r / Math.max(W, H));
        pg.fillRect(x, y, px, px);
      }
      // a light spot where the beam lands (low in the window, sweeping)
      const sx = Math.round((ox + Math.cos(a) * W * 0.45) / px) * px;
      const sy = Math.round((H * 0.62 + Math.sin(a * 2) * H * 0.25) / px) * px;
      pg.globalAlpha = fade * (0.35 + 0.65 * lvl);
      pg.fillRect(sx, sy, px * 3, px * 3);
    }
    // the ball, its mirror tiles sparkling with the music
    pg.globalAlpha = fade;
    ball.forEach((row, y) => row.forEach((col, x) => {
      if (!col) return;
      const sparkle = col === '#ffffff' && lvl > 0.55 && (x + y + p.frames) % 3 === 0;
      pg.fillStyle = sparkle ? BEAM_COLORS[(x + p.frames) % BEAM_COLORS.length] : col;
      pg.fillRect(cx + x * sc, by + y * sc, sc, sc);
    }));
    pg.globalAlpha = 1;
    if (elapsed >= p.ms) stopParty('over');
  }

  function startParty(o) {
    stopParty('restart');
    partyCv.width = window.innerWidth;
    partyCv.height = window.innerHeight;
    partyCv.hidden = false;
    const ms = Math.max(1000, o.ms || 20000);
    const audio = o.music && soundOn ? partyMusic(ms / 1000, typeof o.volume === 'number' ? o.volume : volume) : null;
    party = { start: performance.now(), ms, audio, peak: 0, frames: 0, angle: 0 };
    party.timer = setInterval(drawParty, 80);
    drawParty();
    api.report('party', { started: true, music: !!audio, ms });
  }
  function stopParty(reason) {
    if (!party) return;
    const p = party;
    party = null;
    clearInterval(p.timer);
    if (p.audio) {
      const now = ctx.currentTime;
      try { p.audio.nodes[0].gain.cancelScheduledValues(now); p.audio.nodes[0].gain.setTargetAtTime(0, now, 0.15); } catch (_) { /* gone */ }
      setTimeout(() => p.audio.nodes.forEach((n) => { try { n.disconnect(); } catch (_) { /* gone */ } }), 800);
    }
    partyCv.getContext('2d').clearRect(0, 0, partyCv.width, partyCv.height);
    partyCv.hidden = true;
    api.report('party-end', { reason, frames: p.frames, peak: +p.peak.toFixed(2), music: !!p.audio });
  }
  api.onParty((o) => (o && o.on ? startParty(o) : stopParty('main')));
  api.onEyes((e) => {
    const dx = e && [-1, 0, 1].includes(e.dx) ? e.dx : 0;
    if (dx === eyeDx) return;
    eyeDx = dx;
    if (lastArgs && lastArgs[0] === 'sit') redrawNow();
    window.__eyeDx = dx; // selftest
  });
  window.__partyOn = () => !!party; // selftest

  // Happy drink chirp (Stage 4): two quick rising notes, a little brighter than the squeak.
  function chirp(quiet) {
    if (!soundOn) return api.report('chirp', { muted: true });
    if (ctx.state !== 'running') ctx.resume();
    const lvl = Math.min(1, Math.max(0, volume)) * (quiet ? 0.12 : 0.32);
    const note = (t0, f0, f1) => {
      const o = ctx.createOscillator();
      const g = ctx.createGain();
      o.type = 'triangle';
      o.frequency.setValueAtTime(f0, t0);
      o.frequency.exponentialRampToValueAtTime(f1, t0 + 0.07);
      g.gain.setValueAtTime(0, t0);
      g.gain.linearRampToValueAtTime(lvl, t0 + 0.012);
      g.gain.exponentialRampToValueAtTime(0.0001, t0 + 0.13);
      o.connect(g).connect(ctx.destination);
      o.onended = () => { o.disconnect(); g.disconnect(); };
      o.start(t0);
      o.stop(t0 + 0.15);
    };
    const now = ctx.currentTime;
    note(now, 880, 1100);
    note(now + 0.12, 1175, 1560);
    api.report('chirp', { ok: true, level: +lvl.toFixed(3), quiet: !!quiet });
  }

  api.onPetted((p) => {
    const waking = anim === 'wake'; // petted awake: let her stretch out of her spot first
    if (p.kind === 'treat') { // Stage 10: she ate the fish (main plays 'chomp')
      hearts(5);
      purrFor(2.4, p.quiet);
      return;
    }
    if (p.kind === 'streak') { // Stage 9 milestone: hearts only (main shows the bubble)
      hearts(6);
      return;
    }
    if (p.kind === 'cup') {
      if (!waking) playAnim('happy');
      hearts(3);
      if (p.chirp) chirp(p.quiet);
    } else if (p.kind === 'boop') {
      if (!waking) playAnim('boop');
      squeak(p.quiet);
      hearts(2);
    } else {
      if (!waking) playAnim('belly');
      hearts(5);
      purrFor(3.2, p.quiet);
    }
  });

  // Diagnostics: every press that reaches the page, wherever it lands (capture phase).
  window.addEventListener('pointerdown', (e) => {
    api.report('input', { ev: 'page-down', button: e.button, target: e.target.id || e.target.tagName, x: Math.round(e.clientX), y: Math.round(e.clientY) });
  }, true);

  // Resize with the mouse: drag the corner handle (main follows the cursor), or scroll.
  grip.addEventListener('pointerdown', (e) => {
    if (e.button !== 0) return;
    e.stopPropagation();
    document.body.classList.add('resizing');
    api.resizeStart();
  });
  let wheelAt = 0;
  pet.addEventListener('wheel', (e) => {
    if (!document.body.classList.contains('can-resize')) return;
    e.preventDefault();
    const now = Date.now();
    if (now - wheelAt < 120) return; // one step per notch, not a flood
    wheelAt = now;
    api.resizeStep(e.deltaY < 0 ? 1 : -1);
  }, { passive: false });

  pet.addEventListener('pointerdown', (e) => {
    if (e.button !== 0 || e.target.closest('button') || e.target === grip) return;
    pressing = true;
    try { pet.setPointerCapture(e.pointerId); } catch (_) { /* optional */ }
    api.report('input', { ev: 'down', pointer: e.pointerType });
    api.pressStart();
  });

  // Every left release, anywhere in the window (mouseup fires even if the press was
  // swallowed; pointerup may not).
  const BUTTON_ACTIONS = {
    'reset-btn': () => api.resetCups(),
    'hide-btn': () => api.hideCat(),
    'restart-btn': () => api.restartApp(),
    'quit-btn': () => api.quitApp(),
    'settings-btn': () => api.openSettings(),
    'treat-btn': () => api.eatTreat(), // Stage 10: feed her the fish
  };
  window.addEventListener('mouseup', async (e) => {
    if (e.button !== 0) return;
    const btn = e.target.closest && e.target.closest('button');
    pressing = false;
    pet.classList.remove('dragging');
    document.body.classList.remove('resizing');
    const r = await api.release({ onButton: !!btn });
    api.report('input', { ev: 'up', target: e.target.id || e.target.tagName, click: !!(r && r.click), how: r && r.how });
    if (btn && BUTTON_ACTIONS[btn.id]) BUTTON_ACTIONS[btn.id]();
    else if (r && r.click) {
      hop();
      if (!cupChirp) playMeow(); // with the chirp on, main's 'petted' (cup) plays the sound
      hideBubble('click');
    }
  });

  window.addEventListener('pointercancel', () => {
    if (!pressing) return;
    pressing = false;
    pet.classList.remove('dragging');
    api.report('input', { ev: 'cancel' });
    api.pressCancel();
  });

  api.onDragBegan(() => pet.classList.add('dragging'));

  // Right-click: do NOT preventDefault - main builds the menu from 'context-menu'.
  pet.addEventListener('dragstart', (e) => e.preventDefault());

  // --- from main ---------------------------------------------------------
  api.onState((s) => {
    render(s);
    if (s.added && bubbleKind === 'water') hideBubble(s.source === 'click' ? 'click' : 'cup');
    if (s.hop) hop();
  });
  api.onReminder((r) => {
    if (typeof r.volume === 'number') volume = r.volume;
    if (typeof r.meowStyle === 'string') meowStyle = r.meowStyle;
    showBubble(r.text, r.persistent, r.kind, r.small);
    hop(); // a little jump each time, so a repeat gets noticed
    // Stage 9: the meow cap turns repeats into a soft chirp
    if (r.sound === 'chirp') chirp(true);
    else if (r.sound !== 'none') playMeow(meowStyle, volume * (typeof r.factor === 'number' && r.factor < 1 ? r.factor : 1)); // over a game: 40 %, just this meow
  });
  api.onHideBubble((reason) => hideBubble(reason || 'main'));
  // Quiet, short bubbles (not persistent; a reminder/alarm replaces them, they never cover one):
  // first launch: Gargorl's line; 'update': a new version is ready. No sound.
  api.onIntro((b) => {
    const kind = b.kind || 'intro';
    if (bubble.classList.contains('shown') && bubbleKind !== kind) return;
    showBubble(b.text, false, kind);
  });
  api.onBubbleSet((b) => {
    if (bubble.classList.contains('shown') && bubbleKind === b.kind && bubbleText.textContent.endsWith(b.text)) return;
    showBubble(b.text, true, b.kind);
  });

  api.onPlayMeow((m) => {
    if (m && typeof m.volume === 'number') volume = m.volume;
    playMeow(m && m.style ? m.style : meowStyle);
  });

  api.onPose((p) => {
    base = { pose: p.pose, facing: p.facing === -1 ? -1 : 1, spot: p.spot || null };
    // walking interrupts a one-shot; going to sleep lets the "sleep-enter" animation finish
    if (anim && p.pose === 'walk') { anim = null; }
    if (anim === 'knead' && p.pose !== 'sit') stopKneadPurr(); // sleep / walk end the kneading
    if (anim === 'knead' && p.pose !== 'sit') anim = null;
    runBase();
  });
  api.onAnim((a) => playAnim(a.name, a));
  api.onColorsChanged((l) => applyLook(l));

  api.getState().then((s) => {
    render(s);
    if (s.pose) base = { pose: s.pose, facing: 1 };
    runBase();
    const rect = (el) => {
      const b = el.getBoundingClientRect();
      return { x: b.x, y: b.y, width: b.width, height: b.height };
    };
    // cat = the drawn sitting cat, in window coordinates
    api.report('ready', { cat: lastBox, hideBtn: rect(hideBtn), resetBtn: rect(resetBtn), restartBtn: rect(restartBtn), quitBtn: rect(quitBtn), grip: rect(grip) });
  });
})();
