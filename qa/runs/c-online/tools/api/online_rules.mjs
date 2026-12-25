// 온라인 룰(ON01~ON11)의 경계를 문장마다 테스트 모드로 재생해 기대값과 비교한다. 시간은 모두 advance로 움직인다.
// 사용법: node online_rules.mjs <테스트 모드 서버 주소> <결과.json> [--break]   (--break는 기대값 하나를 틀리게 바꿔 비교가 잡는지 봄)
import { writeFileSync } from 'node:fs';
import { replay } from './scenario.mjs';
const [base, out, brk] = process.argv.slice(2);
const adv = (seconds) => ({ type: 'advance', seconds }), mark = (name) => ({ type: 'mark', name });
const act = (seat, action, amount, more = {}) => ({ type: 'action', seat, action, ...(amount ? { amount } : {}), ...more });
const tryit = (id, seat, action, more = {}) => ({ type: 'attempt', id, seat, action, ...more });
const cut = (seat) => ({ type: 'disconnect', seat }), on = (seat, tab) => ({ type: 'connect', seat, ...(tab ? { tab } : {}) });
const leave = (seat) => ({ type: 'leave', seat }), back = (seat) => ({ type: 'return', seat }), restart = { type: 'serverRestart' };
const S = (...xs) => xs.map((x, i) => ({ seat: i + 1, stack: 3000, ...x })), three = S({}, {}, {}), bot = { kind: 'bot' };
const AA3 = ['Td', 'As', '8d', '6s', 'Ah', '7c', '2c', '9h', 'Jd', '4s', '5c']; // 버튼 1번: 2번 Td6s, 3번 AsAh, 1번 8d7c
const T = [];
const t = (id, text, seats, hands, want) => T.push({ id, text, scenario: { formatVersion: 1, name: id, seats, button: 1, level: 2, hands: (Array.isArray(hands[0]) || hands[0]?.deck ? hands : [hands]).map((h) => (h.deck ? h : { deck: [], events: h })) }, want });
const m = (x) => ({ marks: x });

// ON01·ON02
t('ON01-a', '30초를 다 쓰기 전에는 추가 시간이 줄지 않고, 넘으면 줄어든다', three, [adv(29), mark('a'), adv(1), mark('b'), adv(1), mark('c')],
  m({ a: { toAct: 1, turnRemainingSec: 1, extraTimeSec: { 1: 60 } }, b: { toAct: 1, turnRemainingSec: 0, extraTimeSec: { 1: 60 } }, c: { toAct: 1, turnRemainingSec: 0, extraTimeSec: { 1: 59, 2: 60, 3: 60 } } }));
t('ON01-b', '40초 만에 콜하면 50초 남는다. 다음 핸드에서도 이어서 줄어든다', three,
  [[adv(40), act(1, 'call'), mark('a'), act(2, 'fold'), act(3, 'check'), act(3, 'check'), act(1, 'check'), act(3, 'check'), act(1, 'check'), act(3, 'check'), act(1, 'check')], [act(2, 'fold'), act(3, 'call'), adv(45), mark('b'), act(1, 'check'), mark('c')]],
  m({ a: { extraTimeSec: { 1: 50 }, toAct: 2, turnRemainingSec: 30 }, b: { toAct: 1, extraTimeSec: { 1: 35 } }, c: { extraTimeSec: { 1: 35 } } }));
t('ON01-c', '89초까지는 차례이고 90초에 끝난다', three, [adv(89), mark('a'), adv(1), mark('b')],
  m({ a: { toAct: 1, extraTimeSec: { 1: 1 }, folded: [] }, b: { toAct: 2, folded: [1], extraTimeSec: { 1: 0 }, away: [] } }));
t('ON01-d', '추가 시간이 10초면 39초까지 차례, 40초에 끝난다', S({ extraTimeSec: 10 }, {}, {}), [adv(39), mark('a'), adv(1), mark('b')], m({ a: { toAct: 1, extraTimeSec: { 1: 1 } }, b: { toAct: 2, folded: [1] } }));
t('ON02-a', '레이즈가 없는 BB의 시간이 끝나면 체크', S({}, {}, { extraTimeSec: 0 }), [act(1, 'call'), act(2, 'call'), adv(30), mark('a')], m({ a: { street: 'flop', folded: [], toAct: 2 } }));
t('ON02-b', '베팅을 받은 채 끝나면 폴드', S({}, {}, { extraTimeSec: 0 }), [act(1, 'raise', 300), act(2, 'call'), adv(30), mark('a')], m({ a: { street: 'flop', folded: [3], stacks: { 3: 2900 } } }));
t('ON02-c', '시간이 끝난 직후에 도착한 행동은 거절', S({ extraTimeSec: 0 }, {}, {}), [adv(29), tryit('in', 1, 'raise', { amount: 150 }), adv(1), tryit('late', 1, 'call', { turn: 'last' }), tryit('cur', 1, 'call'), mark('a')],
  { attempts: { in: { accepted: false, reason: 'BELOW_MINIMUM' }, late: { accepted: false, reason: 'TOO_LATE' }, cur: { accepted: false, reason: 'NOT_YOUR_TURN' } }, marks: { a: { toAct: 2, folded: [1], stacks: { 1: 3000 } } } });
t('ON02-d', '거절된 행동은 시간을 되돌리지 않는다', three, [adv(20), tryit('x', 1, 'raise', { amount: 150 }), mark('a')], m({ a: { toAct: 1, turnRemainingSec: 10 } }));
// ON03·ON04
const z = S({ extraTimeSec: 0 }, {}, {});
t('ON03-a', '두 핸드에 걸친 연속 초과도 자리 비움', z, [[adv(30), mark('a'), act(2, 'fold')], [act(2, 'call'), act(3, 'call'), adv(30), mark('b')]], m({ a: { away: [] }, b: { away: [1], street: 'flop' } }));
t('ON03-b', '거절된 행동은 직접 행동이 아니라 횟수를 되돌리지 않는다', z, [act(1, 'call'), act(2, 'call'), act(3, 'check'), act(2, 'check'), act(3, 'check'), adv(30), act(2, 'check'), act(3, 'check'), tryit('x', 1, 'bet', { amount: 1 }), adv(30), mark('b')], { attempts: { x: { accepted: false } }, marks: { b: { away: [1] } } });
t('ON03-c', '"돌아오기" 뒤에는 0부터 다시 센다', S({ extraTimeSec: 0, away: true }, {}, {}), [back(1), mark('r'), adv(30), mark('a'), act(2, 'fold')].concat([]), m({ r: { away: [], toAct: 2 }, }));
t('ON03-d', '돌아온 뒤 한 번 초과로는 자리 비움이 되지 않고 두 번이면 된다', S({}, {}, { extraTimeSec: 0, away: true }), [back(3), act(1, 'call'), act(2, 'call'), adv(30), mark('a'), act(2, 'check'), adv(30), mark('b')], m({ a: { away: [], street: 'flop' }, b: { away: [3] } }));
t('ON03-e', '다시 접속하면 풀린다', S({}, {}, { away: true }), [on(3), mark('a'), act(1, 'call'), act(2, 'call'), mark('b')], m({ a: { away: [], connected: [1, 2, 3] }, b: { toAct: 3, turnRemainingSec: 30 } }));
t('ON03-f', '한 번 초과한 뒤 다시 접속만 하고 또 초과하면 자리 비움(직접 행동만 횟수를 되돌림)', S({}, {}, { extraTimeSec: 0 }), [act(1, 'call'), act(2, 'call'), adv(30), on(3, 'second'), act(2, 'check'), adv(30), mark('b')], m({ b: { away: [3] } }));
t('ON03-g', '한 번 초과한 뒤 서버를 다시 켜도 횟수가 남는다', S({}, {}, { extraTimeSec: 0 }), [act(1, 'call'), act(2, 'call'), adv(30), restart, on(1), on(2), on(3), act(2, 'check'), adv(30), mark('b')], m({ b: { away: [3] } }));
t('ON03-h', '자리 비움인 사람은 레이즈에 바로 폴드하고 카드는 받는다', S({}, {}, { away: true }), { deck: AA3, events: [mark('h'), act(1, 'raise', 300), act(2, 'call'), mark('a')] }.deck ? [{ deck: AA3, events: [mark('h'), act(1, 'raise', 300), act(2, 'call'), mark('a')] }] : [], m({ h: { hole: { 3: ['As', 'Ah'] }, stacks: { 3: 2900 } }, a: { folded: [3], street: 'flop' } }));
t('ON04-a', '자리 비움인데 블라인드로 올인이 된 패도 살아 있어 이긴다', S({}, {}, { stack: 100, away: true }), [{ deck: AA3, events: [act(1, 'call'), act(2, 'call'), act(2, 'check'), act(1, 'check'), act(2, 'check'), act(1, 'check'), act(2, 'check'), act(1, 'check')] }], m({ end: { stacks: { 1: 2900, 2: 2900, 3: 300 }, handOver: true } }));
t('ON04-b', '끊긴 사람이 자기 차례 전에 돌아오면 30초를 그대로 받는다', three, [cut(3), adv(16), act(1, 'call'), mark('a'), on(3), act(2, 'call'), mark('b')], m({ a: { connected: [1, 2], away: [], folded: [] }, b: { toAct: 3, turnRemainingSec: 30, connected: [1, 2, 3] } }));
// ON05~ON07
t('ON05-a', '14초에는 접속, 15초에 끊김', three, [cut(2), adv(14), mark('a'), adv(1), mark('b')], m({ a: { connected: [1, 2, 3] }, b: { connected: [1, 3] } }));
t('ON05-b', '차례에 끊겨도 30초와 추가 시간이 그대로 흐르고, 끝나면 폴드', three, [cut(1), adv(45), mark('a'), adv(45), mark('b')], m({ a: { toAct: 1, connected: [2, 3], extraTimeSec: { 1: 45 } }, b: { toAct: 2, folded: [1], extraTimeSec: { 1: 0 } } }));
t('ON05-c', '14초에 돌아오면 다시 15초를 센다', three, [cut(2), adv(14), on(2), cut(2), adv(14), mark('a'), adv(1), mark('b')], m({ a: { connected: [1, 2, 3] }, b: { connected: [1, 3] } }));
t('ON06-a', '플랍 올인 뒤 끊긴 사람이 지면 그대로 탈락', S({}, {}, { stack: 1000 }), [{ deck: ['As', 'Td', '8d', 'Ah', '6s', '7c', '2c', '9h', 'Jd', '4s', '5c'], events: [act(1, 'fold'), act(2, 'call'), act(3, 'check'), act(2, 'check'), act(3, 'bet', 900), cut(3), adv(16), act(2, 'call'), mark('a')] }], m({ a: { handOver: true, stacks: { 1: 3000, 2: 4000, 3: 0 }, ranks: { 3: 3 }, status: 'running' } }));
t('ON06-b', '올인한 뒤 나가도 이기면 받는다', S({}, {}, { stack: 1000 }), [{ deck: AA3, events: [act(1, 'fold'), act(2, 'call'), act(3, 'raise', 1000), leave(3), act(2, 'call'), mark('a')] }], m({ a: { handOver: true, stacks: { 2: 2000, 3: 2000 } } }));
t('ON07-a', '29초에 돌아오면 1초부터 이어지고 행동할 수 있다', three, [cut(1), adv(29), on(1), mark('a'), act(1, 'call'), mark('b')], m({ a: { toAct: 1, turnRemainingSec: 1, extraTimeSec: { 1: 60 } }, b: { toAct: 2, extraTimeSec: { 1: 60 } } }));
t('ON07-b', '추가 시간 도중에 돌아와도 이어진다', three, [cut(1), adv(89), on(1), mark('a'), act(1, 'call'), mark('b')], m({ a: { toAct: 1, turnRemainingSec: 0, extraTimeSec: { 1: 1 } }, b: { toAct: 2, stacks: { 1: 2900 }, extraTimeSec: { 1: 1 } } }));
// ON08·ON09
t('ON08-a', '세 번째 탭까지 열어도 마지막 탭만 유효하고, 옛 탭의 행동은 모두 거절', three, [on(1, 'b'), on(1, 'c'), tryit('m', 1, 'call'), tryit('b', 1, 'call', { tab: 'b' }), mark('a'), act(1, 'call', 0, { tab: 'c' }), mark('b')], { attempts: { m: { accepted: false }, b: { accepted: false } }, marks: { a: { toAct: 1, stacks: { 1: 3000 }, connected: [1, 2, 3] }, b: { toAct: 2 } } });
t('ON08-b', '두 번째 탭을 연 채 시간이 이어진다(새로 30초를 주지 않음)', three, [adv(20), on(1, 'b'), mark('a')], m({ a: { turnRemainingSec: 10, toAct: 1 } }));
t('ON09-a', '같은 콜을 두 번 보내면 한 번만', three, [act(1, 'call'), tryit('x', 1, 'call', { turn: 'last' }), tryit('y', 1, 'call'), mark('a')], { attempts: { x: { accepted: false, reason: 'TOO_LATE' }, y: { accepted: false, reason: 'NOT_YOUR_TURN' } }, marks: { a: { stacks: { 1: 2900 }, toAct: 2 } } });
// ON10
t('ON10-a', '다른 사람이 있으면 자기 차례에 나가는 즉시 폴드하고 자리 비움', three, [leave(1), mark('a')], m({ a: { toAct: 2, folded: [1], away: [1], connected: [2, 3], status: 'running' } }));
t('ON10-b', '체크할 수 있는 차례에 나가면 체크', three, [act(1, 'call'), act(2, 'call'), leave(3), mark('a')], m({ a: { street: 'flop', folded: [], away: [3], toAct: 2 } }));
t('ON10-c', '나간 사람이 돌아오면 자리 비움이 풀리고 자기 차례에 30초', three, [leave(3), act(1, 'call'), on(3), act(2, 'call'), mark('a')], m({ a: { toAct: 3, turnRemainingSec: 30, away: [], connected: [1, 2, 3] } }));
t('ON10-d', '나간 뒤 서버를 다시 켜도 자리 비움이 남는다', three, [leave(3), restart, on(1), on(2), mark('a')], m({ a: { away: [3], status: 'running', connected: [1, 2] } }));
// ON11
const hb = S({}, bot, bot);
t('ON11-a', '마지막 사람이 자기 차례에 나가면 폴드하지 않고 바로 멈춘다', hb, [adv(10), leave(1), mark('a'), adv(600), mark('b'), on(1), mark('c')], m({ a: { status: 'paused', toAct: 1, folded: [], stacks: { 1: 3000 } }, b: { status: 'paused', toAct: 1, folded: [] }, c: { status: 'running', toAct: 1, turnRemainingSec: 30, away: [], folded: [], level: { number: 2, remainingSec: 170 } } }));
t('ON11-b', '한 명은 나가고 한 명은 끊기면, 끊김으로 표시되는 15초에 멈춘다', S({}, {}, bot), [leave(2), cut(1), adv(14), mark('a'), adv(1), mark('b')], m({ a: { status: 'running' }, b: { status: 'paused', connected: [] } }));
t('ON11-c', '올인해 칩이 0인 사람만 접속해 있으면 진행한다', S({ stack: 500 }, {}, bot, bot), [act(4, 'call'), act(1, 'raise', 500), act(2, 'call'), act(3, 'call'), cut(2), adv(16), mark('a')], m({ a: { status: 'running', stacks: { 1: 0 }, connected: [1] } }));
t('ON11-d', '올인해 칩이 0인 사람도 끊기면 멈춘다', S({ stack: 500 }, bot, bot, bot), [act(4, 'call'), act(1, 'raise', 500), act(2, 'call'), act(3, 'call'), cut(1), adv(14), mark('a'), adv(1), mark('b'), on(1), mark('c')], m({ a: { status: 'running' }, b: { status: 'paused', stacks: { 1: 0 } }, c: { status: 'running' } }));
t('ON11-e', '멈춘 지 1799초에는 멈춤, 1800초에 중단됨. 중단된 뒤 돌아와도 중단됨', hb, [leave(1), adv(1799), mark('a'), adv(1), mark('b'), on(1), mark('c')], m({ a: { status: 'paused' }, b: { status: 'aborted', ranks: null }, c: { status: 'aborted', ranks: null } }));
t('ON11-f', '1799초에 돌아오면 이어 가고, 다시 멈추면 30분을 새로 센다', hb, [leave(1), adv(1799), on(1), mark('a'), leave(1), adv(1799), mark('b'), adv(1), mark('c')], m({ a: { status: 'running', toAct: 1, turnRemainingSec: 30 }, b: { status: 'paused' }, c: { status: 'aborted' } }));
t('ON11-g', '멈춘 동안 서버를 다시 켜도 멈춘 때부터 30분을 센다', hb, [leave(1), adv(600), restart, mark('r'), adv(1199), mark('a'), adv(1), mark('b')], m({ r: { status: 'paused' }, a: { status: 'paused' }, b: { status: 'aborted', ranks: null } }));
t('ON11-h', '추가 시간을 쓰는 중에 멈추면 돌아왔을 때 30초는 새로, 추가 시간은 이어서', hb, [adv(43), leave(1), mark('a'), adv(60), on(1), mark('b'), adv(31), mark('c')], m({ a: { status: 'paused', extraTimeSec: { 1: 47 } }, b: { turnRemainingSec: 30, extraTimeSec: { 1: 47 }, level: { number: 2, remainingSec: 137 } }, c: { extraTimeSec: { 1: 46 }, toAct: 1 } }));
t('ON11-i', '봇 차례에 멈춰도 그 차례 그대로 남는다', hb, [act(1, 'call'), leave(1), mark('a'), adv(300), mark('b'), on(1), act(2, 'call'), act(3, 'check'), mark('c')], m({ a: { status: 'paused', toAct: 2 }, b: { status: 'paused', toAct: 2, stacks: { 1: 2900, 2: 2950, 3: 2900 } }, c: { street: 'flop', toAct: 2, status: 'running' } }));
t('ON11-j', '핸드가 끝난 뒤 멈추면 레벨 시간이 흐르지 않는다', hb, [[act(1, 'fold'), act(2, 'fold'), leave(1), mark('a'), adv(500), mark('b'), on(1), mark('c')], [mark('d')]], m({ a: { status: 'paused', handOver: true, level: { remainingSec: 180 } }, b: { status: 'paused', level: { number: 2, remainingSec: 180 } }, c: { status: 'running', away: [] }, d: { handOver: false, status: 'running', level: { number: 2 } } }));
t('ON11-k', '구경하는 사람이 접속해 있어도 세지 않고, 구경하는 사람이 다시 접속해도 풀리지 않는다', S({}, bot, bot, { stack: 0 }), [leave(1), mark('a'), on(4), mark('b'), leave(4), mark('c'), on(1), mark('d')], m({ a: { status: 'paused' }, b: { status: 'paused' }, c: { status: 'paused' }, d: { status: 'running' } }));
t('ON11-l', '자리 비움이어도 접속해 있으면 멈추지 않는다', S({ away: true }, bot, bot), [mark('a')], m({ a: { status: 'running', toAct: 2, folded: [1], connected: [1] } }));
// serverRestart
const same = { toAct: 1, street: 'flop', stacks: { 1: 2700, 2: 2300, 3: 2700 }, potTotal: 1300, board: ['2c', '9h', 'Jd'], hole: { 1: ['8d', '7c'], 2: ['Td', '6s'], 3: ['As', 'Ah'] }, folded: [3], positions: { button: 1, smallBlind: 2, bigBlind: 3 }, handLevel: 2 };
const rs = [act(1, 'raise', 300), act(2, 'call'), act(3, 'call'), act(2, 'bet', 400), act(3, 'fold')];
t('RS-a', '차례 중간에 다시 켜도 카드, 칩, 팟, 차례가 같고 돌아오면 30초를 새로 센다', three, [{ deck: AA3, events: [...rs, adv(12), mark('a'), restart, mark('b'), on(1), mark('c'), on(2), on(3), act(1, 'call'), mark('d')] }], m({ a: { ...same, turnRemainingSec: 18 }, b: { ...same, status: 'paused', connected: [] }, c: { ...same, status: 'running', turnRemainingSec: 30, connected: [1], extraTimeSec: { 1: 60 } }, d: { street: 'turn', stacks: { 1: 2300 }, potTotal: 1700 } }));
t('RS-b', '올인 공개까지 끝난 핸드 뒤에 다시 켜도 결과가 같고 다음 핸드로 이어진다', S({}, {}, { stack: 1000 }), [{ deck: AA3, events: [act(1, 'call'), act(2, 'fold'), act(3, 'raise', 1000), act(1, 'call'), mark('a'), restart, mark('b'), on(1), on(2), on(3), mark('c')] }, { deck: [], events: [mark('d')] }], m({ a: { handOver: true, stacks: { 1: 2000, 2: 2950, 3: 2050 }, shown: [1, 3] }, b: { status: 'paused', stacks: { 1: 2000, 2: 2950, 3: 2050 }, shown: [1, 3] }, c: { status: 'running' }, d: { positions: { button: 2, smallBlind: 3, bigBlind: 1 }, stacks: { 1: 1900, 2: 2950, 3: 2000 } } }));
t('RS-c', '추가 시간을 쓰는 중에 다시 켜면 30초는 새로, 추가 시간은 저장된 값부터', three, [adv(5), act(1, 'call'), adv(40), mark('a'), restart, on(2), mark('b')], m({ a: { toAct: 2, extraTimeSec: { 2: 50 } }, b: { toAct: 2, turnRemainingSec: 30, status: 'running', stacks: { 1: 2900, 2: 2950, 3: 2900 } } }));
t('RS-d', '진행 중에 다시 켜면 켠 뒤부터 30분을 센다', three, [adv(5), restart, mark('a'), adv(1799), mark('b'), adv(1), mark('c')], m({ a: { status: 'paused' }, b: { status: 'paused' }, c: { status: 'aborted' } }));

const UN = new Set(['folded', 'away', 'connected', 'shown']);
const diff = (e, g, p = '') => {
  if (Array.isArray(e)) { const k = p.split('/').at(-1), n = (a) => JSON.stringify(UN.has(k) && Array.isArray(a) ? [...a].sort() : a); return n(e) === n(g) ? [] : [[p, e, g]]; }
  if (e && typeof e === 'object') return Object.entries(e).flatMap(([k, v]) => diff(v, g?.[k], p + '/' + k));
  return e === g ? [] : [[p, e, g]];
};
if (brk) T[0].want.marks.a.turnRemainingSec = 2;
const rows = await Promise.all(T.map(async (x) => {
  const r = await replay(base, x.scenario); const bad = r.status === 200 ? diff(x.want, r.json.record) : [['응답', 200, r.text.slice(0, 300)]];
  return { id: x.id, text: x.text, pass: !bad.length, bad, want: x.want, scenario: x.scenario, record: r.json?.record ?? null };
}));
for (const r of rows) if (!r.pass) { console.log('어긋남', r.id, r.text); for (const b of r.bad) console.log('   ', b[0], '기대', JSON.stringify(b[1]), '실제', JSON.stringify(b[2])); }
console.log(`줄 ${rows.length}, 통과 ${rows.filter((r) => r.pass).length}`); writeFileSync(out, JSON.stringify(rows));
