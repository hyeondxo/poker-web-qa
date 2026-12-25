// 서버의 HTTP와 WebSocket을 쓰는 작은 도구. 받은 글자를 모두 raw에 남긴다.
export const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
export class Server {
  constructor(base) { this.base = base; this.http = []; }
  async req(method, path, body, raw = false) {
    const r = await fetch(this.base + path, { method, headers: body === undefined ? {} : { 'content-type': 'application/json' }, body: body === undefined ? undefined : raw ? body : JSON.stringify(body), signal: AbortSignal.timeout(20000) });
    const text = await r.text(); let json = null; try { json = JSON.parse(text); } catch {}
    this.http.push({ method, path, status: r.status, text }); return { status: r.status, json, text };
  }
  create(nickname, more = {}) { return this.req('POST', '/api/rooms', { nickname, ...more }); }
  join(code, nickname) { return this.req('POST', `/api/rooms/${code}/join`, { nickname }); }
  cmd(code, token, type, more = {}) { return this.req('POST', `/api/rooms/${code}/commands`, { token, type, ...more }); }
  room(code) { return this.req('GET', `/api/rooms/${code}`); }
  hands(code) { return this.req('GET', `/api/rooms/${code}/hands`); }
  actions(code, n) { return this.req('GET', `/api/rooms/${code}/hands/${n}/actions`); }
}
export class Seat {
  constructor(base, code, token) { Object.assign(this, { base, code, token, raw: [], state: null, rejected: [], errors: [], closed: null, waiters: [], onstate: null }); }
  open(hello = true) {
    return new Promise((ok, no) => {
      const w = this.ws = new WebSocket(this.base.replace('http', 'ws') + '/ws/rooms/' + this.code);
      w.onopen = () => { if (hello) this.send({ type: 'hello', token: this.token }); ok(this); };
      w.onerror = (e) => no(new Error('ws ' + (e.message ?? '')));
      w.onclose = (e) => { this.closed = { code: e.code, reason: e.reason }; this.wake(); };
      w.onmessage = (e) => { if (!this.page) this.receive(e.data); };
    });
  }
  receive(data) {
    this.raw.push(data); const m = JSON.parse(data);
    if (m.type === 'state') { this.state = m; this.at = Date.now(); this.onstate?.(m); } else if (m.type === 'rejected') this.rejected.push(m); else if (m.type === 'error') this.errors.push(m); else if (m.type === 'ping') { this.pings = (this.pings ?? 0) + 1; if (!this.mute && !this.page) this.send({ type: 'pong' }); } else if (m.type === 'welcome') this.order = m.order; else if (m.type === 'replaced') this.replaced = true;
    this.wake();
  }
  wake() { for (const f of this.waiters) f(); }
  send(m) { this.ws.send(typeof m === 'string' ? m : JSON.stringify(m)); }
  act(action, amount, more = {}) { const h = this.state.hand; const m = { type: 'act', hand: h.number, turn: h.turn, action, ...more }; if (amount !== undefined && amount !== null) m.amount = amount; this.send(m); }
  async until(test, ms = 10000, what = '') {
    const end = Date.now() + ms;
    while (!test(this)) {
      const left = end - Date.now(); if (left <= 0) throw new Error('기다리던 상태가 오지 않음: ' + what);
      await new Promise((r) => { const f = () => { clearTimeout(t); this.waiters.splice(this.waiters.indexOf(f), 1); r(); }; const t = setTimeout(f, Math.min(left, 500)); this.waiters.push(f); });
    }
    return this.state;
  }
  // 행동을 보내고 거절 이유(또는 null)를 돌려준다.
  async tryAct(m) {
    const n = this.rejected.length, h = this.state.hand, key = [h.number, h.turn].join(); this.send(m);
    await this.until((s) => s.rejected.length > n || s.closed || [s.state.hand.number, s.state.hand.turn].join() !== key || s.state.hand.over !== h.over, 5000, 'act 응답');
    return this.rejected.length > n ? this.rejected.at(-1).reason : this.closed ? 'CLOSED ' + this.closed.code : null;
  }
  close() { this.ws?.close(); }
}
// 사람 names명과 봇 bots개의 방을 만들고 시작한 뒤 모두 접속한다.
export async function table(srv, humans, bots = 0, more = {}, start = true) {
  const a = (await srv.create('p1', more)).json; const seats = [new Seat(srv.base, a.code, a.token)];
  for (let i = 2; i <= humans; i++) { const j = (await srv.join(a.code, 'p' + i)).json; seats.push(new Seat(srv.base, a.code, j.token)); }
  for (let i = 0; i < bots; i++) await srv.cmd(a.code, a.token, 'addBot');
  for (const s of seats) await s.open();
  for (const s of seats) await s.until((x) => x.state);
  if (start) { const r = await srv.cmd(a.code, a.token, 'start'); if (r.status !== 200) throw new Error('start ' + r.text); for (const s of seats) await s.until((x) => x.state?.hand); }
  return { code: a.code, seats };
}
