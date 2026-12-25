"""무작위 핸드로 엔진과 계산기 두 개를 비교한다.

사용법: python3 fuzz.py --hands 100000 --seed 20261225 --cp @<classpath를 적은 파일> --out <폴더> [--workers 10]
작업자마다 JVM 하나를 띄우고(ReplayBatch), 시나리오(토너먼트 하나)를 한 줄씩 보낸다.
행동은 계산기 A로 고르고, 모든 차례 앞에 mark를 넣어 할 수 있는 행동과 칩까지 비교한다.
"""
import argparse, json, multiprocessing as mp, os, random, subprocess, sys
from collections import Counter
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import calc_a, calc_b
from compare import diff

SKIP = {'turnRemainingSec'}          # 제한 시간은 이번 범위가 아님

def make_deck(r, n):
    d = calc_a.ALL[:]; r.shuffle(d); kind = r.random()
    if kind < .12:                   # 무승부가 자주 나오게 보드를 높은 스트레이트로
        b = [x + r.choice('cdhs') for x in 'TJQKA']; r.shuffle(b)
        d = [c for c in d if c not in b]; d[2*n:2*n] = b
    elif kind < .2:                  # 숫자가 적은 덱으로 페어, 풀하우스, 포카드, 무승부를 늘림
        ranks = r.sample(calc_a.RK, max(6, (2*n+8)//4 + 1)); few = [c for c in d if c[0] in ranks]
        d = few + [c for c in d if c[0] not in ranks]
    if r.random() < .05: d = d[:r.randrange(0, 2*n+6)]   # 덜 적은 덱
    return d

def make_seats(r, bb):
    n = r.choice([2, 2, 3, 3, 4, 5, 6, 7, 8, 9]); seats = sorted(r.sample(range(1, 10), n)); style = r.random(); out = []
    same = r.choice([r.randint(1, bb*3), r.randint(bb, bb*20)])
    for s in seats:
        if style < .2: st = same
        elif style < .55: st = r.randint(1, bb*4)
        elif style < .9: st = r.choice([r.randint(1, bb), r.randint(bb, bb*6), r.randint(bb*5, bb*40)])
        else: st = r.randint(bb*20, bb*100)
        out.append(dict(seat=s, stack=st))
    if n < 9 and r.random() < .1:
        out.append(dict(seat=r.choice([x for x in range(1, 10) if x not in seats]), stack=0)); out.sort(key=lambda x: x['seat'])
    return out

def valid_action(r, L, style):
    """종류(폴드, 체크와 콜, 레이즈, 올인)를 가중치로 고른 뒤 금액을 정한다."""
    k = 'bet' if L['bet'] else 'raise' if L['raiseTo'] else None; w = dict(style)
    if not L['fold']: w['fold'] = 0
    if not k: w['small'] = w['allin'] = 0
    if not sum(w.values()): w['call'] = 1
    pick = r.choices(list(w), list(w.values()))[0]
    if pick == 'fold': return 'fold', None
    if pick == 'call': return ('check' if L['check'] else 'call'), None
    lo, hi = (L['bet'] or L['raiseTo'])['min'], (L['bet'] or L['raiseTo'])['max']
    if pick == 'allin': return k, hi
    return k, r.choice([lo, lo, min(hi, lo + r.randint(0, lo)), r.randint(lo, hi)])

def bad_action(r, sim, everyone):
    """거절될 만한 행동. 실제로 거절되는지는 계산기가 정한다."""
    p = sim.actor; L = sim.legal(p); mx = sim.h['rnd'][p] + sim.P[p]['stack']; k = r.random()
    if k < .2:
        q = r.choice([x for x in everyone if x != p])
        return (q, *r.choice([('fold', None), ('check', None), ('call', None), ('bet', 100), ('raise', 500)]))
    if k < .4: return (p, r.choice(['fold', 'check', 'call']), None)
    z = L['bet'] or L['raiseTo']; right = 'bet' if L['bet'] else 'raise'
    a = r.choice(['bet', 'raise', right, right, right])
    amt = r.choice([mx + 1, mx + r.randint(1, 5000), mx, (z['min'] - 1) if z else mx, r.randint(1, max(1, mx)), 0, -r.randint(1, 1000)])
    return p, a, amt

def ask(sim, p, a, amt):
    """(받아들임, 이유). 받아들이면 계산기의 상태가 바뀐다. 0 이하의 금액은 형식이 코드를 정하지 않아 이유를 비운다."""
    if sim.actor != p: return False, 'NOT_YOUR_TURN'
    if a in ('bet', 'raise') and amt <= 0: return False, None
    try: sim.do(p, a, amt); return True, None
    except calc_a.Rej as x: return False, x.args[0]

STYLES = [dict(fold=2, call=80, small=6, allin=0), dict(fold=8, call=70, small=20, allin=2), dict(fold=5, call=60, small=30, allin=5),
          dict(fold=20, call=40, small=20, allin=20), dict(fold=30, call=40, small=25, allin=5), dict(fold=0, call=45, small=45, allin=10)]

def make(r, max_hands, stat):
    lv = r.randint(1, 11); bb = calc_a.LV[lv-1][1]; seats = make_seats(r, bb); alive = [s['seat'] for s in seats if s['stack']]
    dur = r.choice([60, 180, 300]); style = r.choice(STYLES)
    sc = dict(formatVersion=1, name='fuzz', seats=seats, button=r.choice(alive), level=lv, levelDurationSec=dur, levelRemainingSec=r.randint(1, dur), hands=[])
    sim = calc_a.Sim(sc); everyone = [s['seat'] for s in seats]; n = 0
    limit = min(max_hands, r.choice([1, 3, 8, 20]))
    while len(sc['hands']) < limit and sim.status == 'running':
        live = len(sim.alive()); h = dict(deck=make_deck(r, live), events=[]); sc['hands'].append(h); ev = h['events']; sim.start(h); steps = 0
        def mark():
            nonlocal n
            n += 1; ev.append(dict(type='mark', name=f'm{n}')); sim.marks[f'm{n}'] = sim.snap()
        while not sim.h['over']:
            steps += 1
            if steps > 400: raise RuntimeError('계산기에서 핸드가 끝나지 않음')
            mark(); p = sim.actor; L = sim.legal(p)
            if L['raiseTo'] is None and L['fold'] and p in sim.h['acted'] and sim.h['rnd'][p] + sim.P[p]['stack'] > sim.h['cur'] \
               and any(sim.P[x]['stack'] for x in sim.live() if x != p): stat['상황: R08로 레이즈가 막힌 차례'] += 1
            if r.random() < .04:
                s = r.randint(1, 25); ev.append(dict(type='advance', seconds=s)); sim.advance(s)
            accepted = False
            for _ in range(r.choice([0, 0, 0, 1, 2])):
                q, a, amt = bad_action(r, sim, everyone); e = dict(type='attempt', id=f'a{len(sim.attempts)+1}', seat=q, action=a)
                if amt is not None: e['amount'] = amt
                ev.append(e); accepted, why = ask(sim, q, a, amt); sim.attempts[e['id']] = dict(accepted=accepted, reason=why)
                stat['시도: ' + ('받아들임' if accepted else why or '0 이하의 금액(코드 없음)')] += 1
                if accepted: break
            if accepted: continue
            a, amt = valid_action(r, L, style); e = dict(type='action', seat=p, action=a)
            if amt is not None: e['amount'] = amt
            ev.append(e); sim.do(p, a, amt); stat['행동: ' + a] += 1
        mark()
        if sim.status == 'running' and r.random() < .3:
            s = r.randint(1, 2 * dur + 30); ev.append(dict(type='advance', seconds=s)); sim.advance(s); mark()
        count(stat, sim, live)
    sim.marks['end'] = sim.snap()
    return sc, json.loads(json.dumps(dict(attempts=sim.attempts, marks=sim.marks, hands=sim.hands)))

def count(stat, sim, live):
    h, rec = sim.h, sim.hands[-1]; stat[f'인원: {live}명'] += 1
    refund = {x['seat']: x['amount'] for x in rec['refunds']}
    allin = sum(h['tot'][x] + refund.get(x, 0) == h['start'][x] for x in h['order'])
    stat[f'올인: {min(allin, 5)}명' + ('이상' if allin >= 5 else '')] += 1
    stat[f"팟: {min(len(rec['pots']), 5)}개" + ('이상' if len(rec['pots']) >= 5 else '')] += 1
    dead = [h['start'][x] for x in h['order'] if sim.P[x]['stack'] == 0]
    stat[f'탈락: {min(3, len(dead))}명' + ('이상' if len(dead) >= 3 else '')] += 1
    stat['끝: ' + ('모두 폴드' if not rec['shown'] else '올인 쇼다운' if h['open'] else '올인 없는 쇼다운')] += 1
    stat[f"보드: {len(rec['board'])}장"] += 1
    split = [p for p in rec['pots'] if len(p['winners']) > 1]
    for name, yes in {
        '돌려준 금액 있음': refund, '진 패를 버림': rec['mucked'], '무승부로 나눈 팟': split,
        '남는 칩 있음': any(len({w['amount'] for w in p['winners']}) > 1 for p in split),
        '스몰 블라인드 없음': rec['positions']['smallBlind'] is None, '빈자리 버튼': rec['positions']['button'] not in h['order'],
        '빅 블라인드보다 적은 BB': h['start'][rec['positions']['bigBlind']] < h['bb'], '토너먼트가 끝남': sim.status == 'finished',
        '둘째 이후의 핸드': rec['number'] > 1, '같은 칩으로 함께 탈락': len(set(dead)) < len(dead)}.items():
        if yes: stat['상황: ' + name] += 1

def strip(rec):
    """형식이 값을 정하지 않은 칸을 비교에서 뺀다."""
    for m in rec['marks'].values():
        for k in SKIP: m.pop(k, None)
        if m['handOver']: m.pop('street', None)          # 핸드가 끝난 뒤의 라운드 이름은 형식에 없음
        if m['toAct'] is None: m['legal'] = None
        if m['level']['number'] == 11: m['level'].pop('remainingSec', None)  # 마지막 레벨의 남은 시간은 정해지지 않음
    for h in rec['hands']:
        if not h.get('showOrder'): h.pop('showOrder', None)
    for a in rec['attempts'].values(): a.setdefault('reason', None)
    return rec

def loosen(attempts, wanted):
    """0 이하의 금액: 거절만 비교하고 코드는 비교하지 않는다."""
    for i, w in wanted.items():
        if not w['accepted'] and w['reason'] is None and i in attempts: attempts[i]['reason'] = None

def invariants(sc, rec):
    """계산기를 쓰지 않고 엔진의 기록만으로 보는 것"""
    total = sum(s['stack'] for s in sc['seats']); bad = []
    for name, m in rec['marks'].items():
        if sum(m['stacks'].values()) + m['potTotal'] != total: bad.append(f'{name}: 칩 총합')
        if min(m['stacks'].values()) < 0: bad.append(f'{name}: 음수 스택')
        cards = m['board'] + [c for h in m['hole'].values() for c in h]
        if len(cards) != len(set(cards)): bad.append(f'{name}: 카드 중복')
    if not rec['marks']['end']['handOver'] or len(rec['hands']) != len(sc['hands']): bad.append('끝나지 않은 핸드')
    for h in rec['hands']:
        if sum(h['stacks'].values()) != total: bad.append(f"hand {h['number']}: 칩 총합")
        for p in h['pots']:
            if sum(w['amount'] for w in p['winners']) != p['amount']: bad.append(f"hand {h['number']}: 팟과 나눈 금액")
    return bad

def common(small, big):
    """big에 있는 칸만 남긴다(계산기 B는 일부 칸을 만들지 않는다)."""
    return {k: v for k, v in small.items() if k in big}

def check_b(sc, exp):
    t = calc_b.T(sc); t.run(); b = json.loads(json.dumps(dict(marks=t.marks, attempts=t.att, hands=t.hands)))
    strip(b); loosen(b['attempts'], exp['attempts']); bad = []
    for k in ('attempts', 'marks'):
        _, d = diff({i: common(x, exp[k][i]) for i, x in b[k].items()}, exp[k], k, k); bad += d
    for x, y in zip(b['hands'], exp['hands']):
        _, d = diff(common(x, y), y, f"hands/{y['number']}"); bad += d
    return bad

def worker(job):
    seed, hands, a = job; r = random.Random(seed); stat = Counter(); fails = []; done = scen = values = checked_b = failed = 0
    jvm = subprocess.Popen(['java', '-Xmx1g', '-XX:ActiveProcessorCount=1', '-cp', a.cp, 'ReplayBatch'], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
    while done < hands:
        sc, exp = make(r, hands - done, stat); done += len(sc['hands']); scen += 1; bad = []
        jvm.stdin.write(json.dumps(sc) + '\n'); jvm.stdin.flush(); got = json.loads(jvm.stdout.readline())
        strip(exp)
        try: bad += [('계산기끼리 다름', *x) for x in check_b(sc, exp)]; checked_b += len(sc['hands'])
        except Exception as x: bad.append(('계산기 B 오류', repr(x)[:300], None, None))
        if 'error' in got: bad.append(('엔진 오류', got['error'], None, None))
        else:
            rec = got['record']; bad += [('불변 조건', x, None, None) for x in invariants(sc, rec)]
            strip(rec); loosen(rec['attempts'], exp['attempts'])
            for k in ('attempts', 'marks', 'hands'):
                if len(rec[k]) != len(exp[k]): bad.append(('개수', k, len(exp[k]), len(rec[k])))
                n, d = diff(exp[k], rec[k], k, k); values += n; bad += [('엔진이 다름', *x) for x in d]
        if bad:
            failed += 1
            if len(fails) < 200: fails.append(dict(seed=seed, index=scen, bad=bad[:20], scenario=sc))
    jvm.stdin.close()
    if jvm.wait(): raise RuntimeError(f'재생 JVM이 {jvm.returncode}로 끝남 (작업자 시드 {seed})')
    return done, scen, values, checked_b, stat, fails, failed

if __name__ == '__main__':
    p = argparse.ArgumentParser(); p.add_argument('--hands', type=int, default=1000); p.add_argument('--seed', type=int, default=1)
    p.add_argument('--cp', required=True); p.add_argument('--out', required=True); p.add_argument('--workers', type=int, default=10); a = p.parse_args()
    if a.cp.startswith('@'): a.cp = open(a.cp[1:]).read().strip()
    os.makedirs(a.out, exist_ok=True); per = [a.hands // a.workers + (i < a.hands % a.workers) for i in range(a.workers)]
    with mp.Pool(a.workers) as pool: res = pool.map(worker, [(a.seed * 1000 + i, n, a) for i, n in enumerate(per)], chunksize=1)
    stat = Counter(); fails = []
    for x in res: stat += x[4]; fails += x[5]
    kinds = Counter(k for f in fails for k in {b[0] for b in f['bad']})
    lines = [f'시드 {a.seed} (작업자 {a.workers}개의 시드는 {a.seed*1000}부터 차례로)',
             f'핸드 {sum(x[0] for x in res)}, 시나리오 {sum(x[1] for x in res)}, 엔진과 비교한 값 {sum(x[2] for x in res)}, 계산기 B로도 계산한 핸드 {sum(x[3] for x in res)}',
             f'어긋난 시나리오 {sum(x[6] for x in res)}', '종류별(저장한 것): ' + json.dumps(kinds, ensure_ascii=False), ''] + [f'{k}\t{v}' for k, v in sorted(stat.items())]
    open(os.path.join(a.out, 'summary.txt'), 'w').write('\n'.join(lines) + '\n'); json.dump(fails, open(os.path.join(a.out, 'failures.json'), 'w'), ensure_ascii=False)
    print('\n'.join(lines))
    # 어긋난 시나리오가 있거나 핸드 수가 모자라면 실패
    if sum(x[6] for x in res) or sum(x[0] for x in res) != a.hands: raise SystemExit(1)
