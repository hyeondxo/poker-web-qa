"""docs/scenario-format.md의 경계를 하나씩 재생해 받아들였는지와 답을 보여 준다.

사용법: python3 format_probe.py @<classpath를 적은 파일>
want의 ok는 형식에 맞는 파일(재생돼야 함), bad는 형식에 어긋난 파일(오류로 끝나야 함), info는 형식이 정하지 않아 답만 보는 것.
"""
import copy, json, subprocess, sys
cp = open(sys.argv[1][1:]).read().strip()
C = lambda s, a, **k: dict(type='action', seat=s, action=a, **k)
T = lambda i, s, a, **k: dict(type='attempt', id=i, seat=s, action=a, **k)
M = lambda n: dict(type='mark', name=n)
def sc(events=(), seats=((1, 3000), (2, 500)), deck=(), hands=None, **k):
    seats = [x if isinstance(x, dict) else dict(seat=x[0], stack=x[1]) for x in seats]
    d = dict(formatVersion=1, name='probe', seats=seats, button=1, level=2, hands=hands or [dict(deck=list(deck), events=list(events))])
    d.update(k); return {a: b for a, b in d.items() if b is not None}
FOLD = [C(1, 'fold')]
P = [
 ('기본', 'ok', sc(FOLD), None),
 ('사건이 없음, 핸드 중간에서 끝남', 'ok', sc(), None),
 ('덱 0장', 'ok', sc([C(1, 'call'), C(2, 'check')]), lambda r: r['marks']['end']['board']),
 ('버전 2', 'bad', sc(formatVersion=2), None), ('버전 없음', 'bad', sc(formatVersion=None), None), ('이름 없음', 'bad', sc(name=None), None),
 ('이름 0자', 'bad', sc(name=''), None), ('이름 50자', 'ok', sc(name='가' * 50), None), ('이름 51자', 'bad', sc(name='가' * 51), None),
 ('한 자리', 'bad', sc(seats=[(1, 100)]), None), ('자리 번호 겹침', 'bad', sc(seats=[(1, 100), (1, 200)]), None), ('자리 0', 'bad', sc(seats=[(0, 100), (1, 200)]), None), ('자리 10', 'bad', sc(seats=[(10, 100), (1, 200)]), None),
 ('칩 있는 사람이 한 명', 'bad', sc(seats=[(1, 100), (2, 0)]), None), ('음수 칩', 'bad', sc(seats=[(1, 100), (2, -5), (3, 100)]), None), ('소수 칩', 'bad', sc(seats=[(1, 100.5), (2, 100)]), None),
 ('빈자리 버튼', 'bad', sc(button=5), None), ('칩이 0인 버튼', 'bad', sc(seats=[(1, 0), (2, 100), (3, 100)]), None),
 ('레벨 0', 'bad', sc(level=0), None), ('레벨 12', 'bad', sc(level=12), None), ('레벨 11', 'ok', sc(level=11), None),
 ('레벨 시간 0', 'bad', sc(levelDurationSec=0), None), ('남은 시간이 레벨 시간보다 큼', 'bad', sc(levelDurationSec=60, levelRemainingSec=61), None), ('남은 시간 0', 'bad', sc(levelRemainingSec=0), None),
 ('남은 시간의 기본값은 레벨 시간', 'ok', sc(levelDurationSec=77), lambda r: r['marks']['end']['level']),
 ('핸드 0개', 'bad', dict(sc(), hands=[]), None), ('카드 겹침', 'bad', sc(deck=['As', 'As']), None), ('없는 카드', 'bad', sc(deck=['1s']), None), ('10s로 적은 카드', 'bad', sc(deck=['10s']), None),
 ('끝나지 않은 핸드 다음에 핸드', 'bad', sc(hands=[dict(deck=[], events=[]), dict(deck=[], events=[])]), None),
 ('거절된 action', 'bad', sc([C(2, 'fold')]), None), ('금액 없는 raise', 'bad', sc([C(1, 'raise')]), None), ('action의 금액 0', 'bad', sc([C(1, 'raise', amount=0)]), None),
 ('attempt id 겹침', 'bad', sc([T('a', 2, 'fold'), T('a', 2, 'fold')]), None), ('attempt id 없음', 'bad', sc([dict(type='attempt', seat=2, action='fold')]), None),
 ('advance 0초', 'bad', sc([dict(type='advance', seconds=0)]), None), ('모르는 사건', 'bad', sc([dict(type='wait')]), None), ('모르는 행동', 'bad', sc([C(1, 'allin')]), None),
 ('금액이 붙은 call', 'info', sc([C(1, 'call', amount=100)]), None), ('mark 이름 겹침', 'info', sc([M('x'), M('x')]), None), ('mark 이름 end', 'info', sc([M('end')]), None),
 ('차례가 아닌 자리', 'ok', sc([T('a', 2, 'fold')]), lambda r: r['attempts']), ('빈자리의 attempt', 'info', sc([T('a', 7, 'fold')]), lambda r: r['attempts']), ('탈락한 자리의 attempt', 'ok', sc([T('a', 3, 'fold')], seats=[(1, 500), (2, 500), (3, 0)]), lambda r: r['attempts']),
 ('핸드가 끝난 뒤의 attempt', 'ok', sc(FOLD + [T('a', 2, 'check'), T('b', 1, 'fold')]), lambda r: r['attempts']),
 ('할 수 없고 칩도 넘는 금액', 'ok', sc([T('a', 1, 'bet', amount=9999)]), lambda r: r['attempts']),
 ('칩을 넘고 아주 큰 금액', 'ok', sc([T('a', 1, 'raise', amount=3_000_000_000), T('b', 1, 'raise', amount=2**53), T('c', 1, 'raise', amount=2**31 + 200)]), lambda r: r['attempts']),
 ('0과 음수 금액', 'ok', sc([T('a', 1, 'raise', amount=0), T('b', 1, 'raise', amount=-300), T('c', 1, 'raise', amount=-3_000_000_000)]), lambda r: r['attempts']),
 ('차례가 아니고 음수 금액', 'ok', sc([T('a', 2, 'raise', amount=-300)]), lambda r: r['attempts']),
 ('봇', 'ok', sc(FOLD, seats=[(1, 500), dict(seat=2, stack=500, kind='bot')]), lambda r: r['marks']['end']['connected']),
 ('사람이 탈락하고 봇만 남음', 'ok', sc(seats=[dict(seat=1, stack=300, kind='bot'), (2, 100), dict(seat=3, stack=300, kind='bot')], hands=[dict(deck=['2c', 'As', 'Ks', '7d', 'Ah', 'Kh', '3s', '4s', '9d', 'Jc', 'Qc'], events=[C(1, 'raise', amount=300), C(2, 'call'), C(3, 'fold')]), dict(deck=[], events=[M('next')])]), lambda r: (r['marks']['end']['status'], r['marks']['end']['ranks'], r['marks']['end']['connected'])),
 ('한 명만 접속', 'ok', sc(FOLD, seats=[(1, 500), dict(seat=2, stack=500, connected=False)]), lambda r: r['marks']['end']['connected']),
 ('탈락한 자리는 접속하고 한 명은 끊김', 'ok', sc(FOLD, seats=[(1, 500), dict(seat=2, stack=500, connected=False), (3, 0)]), lambda r: r['marks']['end']['connected']),
 ('추가 시간', 'ok', sc(FOLD, seats=[dict(seat=1, stack=500, extraTimeSec=7), (2, 500)]), lambda r: r['marks']['end']['extraTimeSec']), ('추가 시간 61', 'bad', sc(seats=[dict(seat=1, stack=500, extraTimeSec=61), (2, 500)]), None),
 ('away: true', 'info', sc(seats=[dict(seat=1, stack=500, away=True), (2, 500)]), None), ('away: false', 'ok', sc(seats=[dict(seat=1, stack=500, away=False), (2, 500)]), None),
 ('레벨 두 번 지남', 'ok', sc(FOLD + [dict(type='advance', seconds=200)], levelDurationSec=60, levelRemainingSec=30), lambda r: r['marks']['end']['level']),
 ('레벨이 정확히 끝나는 초', 'ok', sc(FOLD + [dict(type='advance', seconds=30)], levelDurationSec=60, levelRemainingSec=30), lambda r: r['marks']['end']['level']),
 ('마지막 레벨이 지남', 'info', sc(FOLD + [dict(type='advance', seconds=500)], seats=[(1, 90000), (2, 90000)], level=11, levelDurationSec=60), lambda r: r['marks']['end']['level']),
 ('큰 칩 10억씩 세 명 올인', 'info', sc([C(1, 'raise', amount=10**9), C(2, 'call'), C(3, 'call')], seats=[(1, 10**9), (2, 10**9), (3, 10**9)]), lambda r: (r['hands'][0]['pots'], r['hands'][0]['stacks'])),
 ('토너먼트가 끝난 뒤의 핸드', 'info', sc(seats=[(1, 100), (2, 100)], hands=[dict(deck=['As', '2c', 'Ah', '7d', 'Ks', 'Kd', '9h', '8h', '3c'], events=[C(1, 'call')]), dict(deck=[], events=[])]), None),
]
jvm = subprocess.run(['java', '-cp', cp, 'ReplayBatch'], input=''.join(json.dumps(p[2], ensure_ascii=False) + '\n' for p in P) * 2, capture_output=True, text=True)
out = jvm.stdout.splitlines(); n = len(P); wrong = 0
print('같은 입력을 두 번 재생한 답이 같음:', len(out) == 2 * n and out[:n] == out[n:])
for (name, want, _, look), line in zip(P, out):
    a = json.loads(line); ok = 'record' in a; mis = want != 'info' and ok != (want == 'ok'); wrong += mis
    note = a.get('error', '')[:170] if not ok else json.dumps(look(a['record']), ensure_ascii=False) if look else ''
    print('[다름]' if mis else '[ 같음]' if want != 'info' else '[정해지지 않음]', name, '→', '재생' if ok else '오류', note)
print('형식 문서와 다른 것', wrong, '/', n)
