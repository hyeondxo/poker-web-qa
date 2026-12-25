"""서버의 핸드 기록(hands, actions)과 자리들이 받은 손패로 토너먼트를 계산기 A에서 처음부터 다시 진행해 비교한다.

사용법: python3 verify_records.py <e2e가 남긴 JSONL>
모르는 손패(공개하지 않고 버린 봇의 패)는 아는 어떤 패보다도 낮은 패로 본다. 아는 패를 이겨야 맞는 기록이면 어긋남으로 나온다.
남은 사람이 모두 모르는 손패인 팟은 기록의 승자를 그대로 따르고 '승자를 다시 정하지 못한 핸드'로 따로 센다.
"""
import collections, json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import calc_a
real = calc_a.best; recorded = set()
calc_a.best = lambda cs: (-1, cs[0][1] in recorded) if cs[0][0] == '?' else real(cs)   # 모르는 카드는 '?자리번호'
stat = collections.Counter(); bad = []
def check(t):
    code = t['code']; hs = t['hands']; no = lambda *x: bad.append((code, *x))
    if [h['hand'] for h in hs] != list(range(1, len(hs) + 1)): no('핸드 번호가 이어지지 않음', [h['hand'] for h in hs])
    first = hs[0]; sc = dict(seats=[dict(seat=int(k), stack=v) for k, v in first['startingStacks'].items()], button=first['button'], level=first['level'], hands=[])
    sim = calc_a.Sim(sc); lv = 0
    for h in hs:
        n = str(h['hand']); acts = t['actions'][n]; sim.lvl = h['level']
        if h['level'] < lv: no(n, '레벨이 내려감'); 
        lv = h['level']; live = sim.alive(); stat['핸드'] += 1
        start = {k: v for k, v in h['startingStacks'].items() if v}
        if start != {str(k): sim.P[k]['stack'] for k in live}: return no(n, '시작 스택', start)
        pos = sim.pos; sim.place(); bt = sim.pos['button']; order = [sim.pos['bigBlind'], bt] if len(live) == 2 else sim.order(bt, live); sim.pos = pos
        hole = {int(k): v for k, v in t['holes'].get(n, {}).items()}; get = lambda p: hole.get(p, [f'?{p}'] * 2); recorded.clear(); recorded.update(k for k, v in h['winners'].items() if v)
        deck = [get(p)[0] for p in order] + [get(p)[1] for p in order] + h['board']
        used = [c for c in deck if c[0] != '?']
        if len(used) != len(set(used)): no(n, '카드 중복', used)
        # 열리지 않은 보드는 기록에 없으므로 아무 카드나 이어지게 둔다.
        sim.start(dict(deck=deck))
        exp = dict(button=sim.pos['button'], smallBlind=sim.pos['smallBlind'], bigBlind=sim.pos['bigBlind']); got = {k: h.get(k) for k in exp}
        if exp != got: return no(n, '자리', exp, got)
        if [a['seq'] for a in acts] != list(range(1, len(acts) + 1)): no(n, '행동 번호', [a['seq'] for a in acts])
        for a in acts:
            stat['행동'] += 1; p = a['seat']
            if sim.actor != p: return no(n, '차례', sim.actor, a)
            before = sim.P[p]['stack']; L = sim.legal(p)
            if a['street'] != sim.h['street']: no(n, '라운드', sim.h['street'], a)
            if a['bot'] != (p in h['bots']): no(n, '봇 표시', a)
            tot0 = sim.h['tot'][p]; rnd0 = sim.h['rnd'][p]
            try: sim.do(p, a['action'], a['amount'])
            except Exception as x: return no(n, '할 수 없는 행동', repr(x), a, L)
            want = L['callTo'] - rnd0 if a['action'] == 'call' else a['amount'] - rnd0 if a['action'] in ('bet', 'raise') else 0
            if a['paid'] != want: no(n, '낸 금액', want, a)
            if a['action'] == 'call' and a['amount'] != L['callTo']: no(n, '콜 총액', L['callTo'], a)
        if not sim.h['over']: return no(n, '기록의 행동이 끝났는데 핸드가 안 끝남')
        rec = sim.hands[-1]; win = collections.Counter()
        for p in rec['pots']:
            for w in p['winners']: win[str(w['seat'])] += w['amount']
        stat['쇼다운' if rec['shown'] else '모두 폴드'] += 1; stat['팟 둘 이상'] += len(rec['pots']) > 1
        stat['모르는 손패가 있는 쇼다운'] += bool(rec['shown']) and any(p not in hole for p in live if p not in sim.h['folded'])
        stat['승자를 다시 정하지 못한 핸드'] += bool(rec['shown']) and any(len(p['eligible']) > 1 and p['winners'][0]['seat'] not in hole for p in rec['pots'])
        exp = dict(board=rec['board'], stacks={str(k): v for k, v in rec['stacks'].items()}, winners=dict(win), refunds={str(r['seat']): r['amount'] for r in rec['refunds']})
        for k, v in exp.items():
            g = h[k]; g = {a: b for a, b in g.items() if b or k == 'stacks'} if isinstance(g, dict) else g
            if k == 'stacks': v = {a: b for a, b in v.items() if a in g}
            if k == 'board' and not rec['shown']: v = g if len(v) == len(g) else v
            if v != g: no(n, k, '계산', v, '기록', g)
        ev = t['events'].get(n)
        if ev:
            stat['화면에 보낸 사건과도 비교'] += 1
            aw = sorted((e['pot'], e['amount'], tuple(sorted((w['seat'], w['amount']) for w in e['winners']))) for e in ev if e['type'] == 'award')
            ex = sorted((i, p['amount'], tuple(sorted((w['seat'], w['amount']) for w in p['winners']))) for i, p in enumerate(rec['pots']))
            if aw != ex: no(n, 'award', '계산', ex, '사건', aw)
            shown = [e['seat'] for e in ev if e['type'] == 'show'] or sorted(q['seat'] for e in ev if e['type'] == 'reveal' for q in e['hands'])
            if shown != (rec['shown'] if 'showOrder' not in rec else rec['showOrder']): no(n, '공개', rec['shown'], shown)
            if sorted(e['seat'] for e in ev if e['type'] == 'muck') != sorted(rec['mucked']): no(n, '버린 패', rec['mucked'])
            ea = [(e['seat'], e['action'], e['paid']) for e in ev if e['type'] == 'action']
            if ea != [(a['seat'], a['action'], a['paid']) for a in acts]: no(n, '행동 목록이 사건과 다름')
    if t.get('finished'):
        stat['끝난 토너먼트'] += 1
        if {str(k): v for k, v in sim.ranks.items()} != t['ranks']: no('순위', sim.ranks, t['ranks'])
        if {str(k): p['stack'] for k, p in sim.P.items()} != t['lastStacks']: no('마지막 스택')
if __name__ == '__main__':
    n = 0
    for line in open(sys.argv[1]):
        n += 1; check(json.loads(line))
    print('토너먼트', n, dict(stat)); print('어긋남', len(bad))
    for b in bad[:15]: print('  ', *b)
    sys.exit(bool(bad) or not stat['핸드'])   # 비교한 핸드가 없어도 실패
