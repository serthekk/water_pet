'use strict';
// Friends: little animals that can live next to her (one at a time). Pixel art (one letter
// per pixel, '.' = empty; 'lid' = what the top eye row becomes in a blink, lower eye rows
// become K). The single source for both apps: the Android app's assets/friends.json is
// written from this file by android/scripts/export_sprites.js.
//   Desktop: bought in the Shop, or met on the phone (synced), the cockatiel after a 7-day streak.
//   Phone:   met on adventures (capybara, chinchilla), streaks / the bird feeder (cockatiel, fat birb).
(function (root) {
  const FRIENDS = {
    capybara: {
      name: 'Capybara',
      about: 'Unbothered. Moisturized. Friends with absolutely everyone.',
      lines: ['*sits in perfect peace*', 'Capybara is vibing.', '🍊 (there is an orange on its head)', 'Everyone is friends with the capybara.'],
      scale: 0.62, lid: 'B',
      colors: { K: '#3d2a1e', B: '#a8754a', D: '#8c5d38', E: '#1d1410', N: '#4a2f20', M: '#b98a5e', I: '#6e4630' },
      rows: [
        '..............KK......',
        '.....KKKKKK..KIIK.....',
        '...KKBBBBBBKKBBBKKK...',
        '..KBBBBBBBBBBBBBBBBK..',
        '.KBBBBBBBBBBBBBBBEBBK.',
        '.KBBBBBBBBBBBBBBBBBBBK',
        'KBBBBBBBBBBBBBBBBBBBNK',
        'KBBBBBBBBBBBBBBBBBBMMK',
        'KDBBBBBBBBBBBBBBBBKKK.',
        'KDDBBBBBBBBBBBBBBDK...',
        '.KDDDDDDDDDDDDDDDDK...',
        '.KDK.KDK.....KDK.KDK..',
        '.KKK.KKK.....KKK.KKK..',
      ],
    },
    chinchilla: {
      name: 'Chinchilla',
      about: 'The softest thing in the world. Loves dust baths and tiny jumps.',
      lines: ['*does a tiny popcorn jump*', 'So soft. So round. ☁️', '*rolls in the dust*', 'Chinchilla would like a raisin.'],
      scale: 0.55, lid: 'G',
      colors: { K: '#3a3a44', G: '#b9bcc8', L: '#e8eaf1', D: '#8f93a3', P: '#f2b8c6', E: '#15151a', W: '#ffffff', N: '#d98a9e' },
      rows: [
        '..KK.......KK....',
        '.KPPK.....KPPK...',
        '.KPPK.....KPPK...',
        '.KPGKKKKKKKGPK...',
        '..KGGGGGGGGGGK...',
        '.KGGWEGGGGWEGGK..',
        '.KGGEEGGGGEEGGK..',
        '.KGGGGGNNGGGGGK..',
        '..KGGGGLLGGGGK.KK',
        '.KGGGLLLLLLGGGKDK',
        '.KGGLLLLLLLLGGKDK',
        '.KGGLLLLLLLLGGKDK',
        '..KGGLLLLLLGGKDDK',
        '...KKDKKKKDKKKKK.',
      ],
    },
    cockatiel: {
      name: 'Cockatiel',
      about: 'Whistles the same tune all day. Crest goes up when happy.',
      lines: ['🎵 *whistles a little tune*', 'Pretty bird! Drink water!', '*crest goes up* !', 'Peep! Hydrate! Peep!'],
      scale: 0.55, lid: 'Y',
      colors: { K: '#3b3a40', G: '#a3a3ad', D: '#72727e', W: '#eeeef3', Y: '#f5d34a', O: '#f08a3a', E: '#15151a', B: '#d9c7b0', F: '#c99a8a' },
      rows: [
        '..KK..........',
        '.KYYK.........',
        '..KYYK........',
        '...KYYYK......',
        '.....KYYYYYK..',
        '....KYYYYYYYK.',
        '....KYYYYEYYBK',
        '....KYYYOOYBBK',
        '...KGYYYOOYKK.',
        '..KGGGYYYYYK..',
        '..KDGGGGGGGK..',
        '.KDDWGGGGGGK..',
        '.KDDWWGGGGGK..',
        '.KDDDWGGGGGK..',
        'KDDDDDGGGGK...',
        'KDDKKGGGGK....',
        'KDK..KFKFK....',
        'KK...FF.FF....',
      ],
    },
    fatbirb: {
      name: 'Fat birb',
      about: 'birb. Extremely round. Too round to fly, happy anyway.',
      lines: ['birb.', '*becomes slightly rounder*', 'Too round to fly. Happy anyway.', 'chirp (fat)'],
      scale: 0.55, lid: 'B',
      colors: { K: '#2f2622', B: '#8a6248', D: '#6b4a36', L: '#f6e8cf', O: '#f2a65a', E: '#15151a', W: '#ffffff', Y: '#f0b840', F: '#e08a5a' },
      rows: [
        '.....KKKKKK.....',
        '...KKBBBBBBKK...',
        '..KBBBBBBBBBBK..',
        '.KBBBBBBBBEWBBK.',
        '.KBBBBBBBBEEBBBY',
        'KBBBBBBBBBOOOOK.',
        'KBDDDBBBBOOOOOK.',
        'KBDDDDBBOOOOOOK.',
        'KBBDDDDBOLLLLOK.',
        'KBBBDDDBLLLLLLK.',
        '.KBBBBBLLLLLLK..',
        '..KBBBLLLLLLK...',
        '...KKKKKKKKK....',
        '.....F...F......',
        '....FF..FF......',
      ],
    },
  };
  const IDS = Object.keys(FRIENDS);

  // Eyes closed: the top eye row becomes the lid colour, lower eye rows the outline.
  function blinkRows(id) {
    const f = FRIENDS[id];
    let top = -1;
    return f.rows.map((r, y) => {
      if (!r.includes('E')) return r;
      if (top < 0) top = y;
      const to = y === top ? f.lid : 'K';
      return r.replace(/[EW]/g, to);
    });
  }

  // [[x, y, colour], ...] for one frame (open / closed eyes).
  function cells(id, closed) {
    const f = FRIENDS[id];
    if (!f) return [];
    const out = [];
    (closed ? blinkRows(id) : f.rows).forEach((row, y) => [...row].forEach((ch, x) => { if (f.colors[ch]) out.push([x, y, f.colors[ch]]); }));
    return out;
  }

  function validate() {
    const problems = [];
    for (const id of IDS) {
      const f = FRIENDS[id];
      const w = f.rows[0].length;
      f.rows.forEach((r, y) => {
        if (r.length !== w) problems.push(`${id} row ${y}: ${r.length} != ${w}`);
        for (const ch of r) if (ch !== '.' && !f.colors[ch]) problems.push(`${id} row ${y}: no colour for ${ch}`);
      });
    }
    return problems;
  }

  const api = { FRIENDS, IDS, blinkRows, cells, validate, size: (id) => ({ w: FRIENDS[id].rows[0].length, h: FRIENDS[id].rows.length }) };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  else root.Friends = api;
})(typeof window !== 'undefined' ? window : globalThis);
