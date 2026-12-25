// 서버 문서에 적힌 모양과 비교한다.
// shapes.mjs events <play.mjs가 남긴 JSONL>...        끝난 핸드의 사건: 칸의 이름, amount가 핸드 기록 API와 같은지
// shapes.mjs outage <서버 주소> <compose.yaml>        Cassandra를 멈춘 채 HTTP 요청마다 답의 모양
import { readFileSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { Server, table } from './client.mjs';

const [mode, ...args] = process.argv.slice(2);
const FIELDS = {
  blind: 'seat,blind,amount', action: 'seat,action,amount,paid', street: 'street,cards', refund: 'seat,amount',
  reveal: 'hands', show: 'seat,cards', muck: 'seat', award: 'pot,amount,winners', end: '',
};
const sorted = (s) => s.split(',').filter(Boolean).sort().join();

if (mode === 'events') {
  const count = {}, wrong = [];
  let hands = 0;
  for (const file of args) for (const line of readFileSync(file, 'utf8').trim().split('\n')) {
    const d = JSON.parse(line);
    for (const [n, events] of Object.entries(d.events)) {
      hands++;
      for (const e of events) {
        const k = e.type === 'action' ? 'action ' + e.action : e.type; count[k] = (count[k] ?? 0) + 1;
        const names = Object.keys(e).filter((x) => x !== 'type').sort().join();
        if (FIELDS[e.type] === undefined || names !== sorted(FIELDS[e.type])) wrong.push(`${d.code} ${n} ${e.type}: ${names}`);
      }
      const a = events.filter((e) => e.type === 'action').map((e) => [e.seat, e.action, e.amount, e.paid].join());
      const b = d.actions[n].map((e) => [e.seat, e.action, e.amount, e.paid].join());
      if (a.join('|') !== b.join('|')) wrong.push(`${d.code} ${n} 핸드 기록과 다름`);
    }
  }
  console.log(`핸드 ${hands}`, JSON.stringify(count)); console.log('문서나 핸드 기록과 다른 것', wrong.length, wrong.slice(0, 5));
} else {
  const [base, compose] = args, srv = new Server(base);
  const dc = (...a) => execFileSync('docker', ['compose', '-f', compose, ...a], { stdio: 'ignore' });
  const t = await table(srv, 2);
  const lobby = (await srv.create('방장')).json;
  await srv.hands(t.code);
  dc('pause', 'cassandra');
  try {
    // 앞의 저장 실패로 방이 되살아나는 중이 된 뒤에 조회한다.
    const first = await Promise.all([srv.create('a'), srv.join(lobby.code, 'b')]);
    const rest = await Promise.all([srv.room(lobby.code), srv.cmd(lobby.code, lobby.token, 'addBot'), srv.hands(t.code), srv.actions(t.code, 1)]);
    const names = ['방 만들기', '입장', '방 조회', '방장의 조작', '핸드 목록', '행동 목록'];
    [...first, ...rest].forEach((r, i) => console.log(r.status === 500 && r.text === '{"error":"RESULT_UNKNOWN"}' ? '[같음]' : '[다름]', names[i], r.status, r.text.slice(0, 80)));
  } finally { dc('unpause', 'cassandra'); }
}
process.exit(0);
