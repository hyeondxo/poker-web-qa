"""같은 시나리오를 엔진(ReplayBatch)과 테스트 모드의 서버에 넣어 5절의 기록 전체를 비교한다.
사용법: python3 engine_vs_server.py <테스트 모드 서버 주소> @<classpath 파일> <qa 폴더> <무작위 시나리오 수> [--break]
엔진은 시간을 재지 않아 turnRemainingSec이 언제나 null이고, 서버는 봇이 아닌 자리에 값을 준다. 이 칸만 뺀다.
--break는 서버의 기록 하나를 틀리게 바꿔 비교가 잡는지 본다."""
import glob, json, random, subprocess, sys, urllib.request, urllib.error
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import fuzz
from compare import diff
base, cp, qa, n = sys.argv[1:5]; cp = open(cp[1:]).read().strip(); r = random.Random(77); items = []
for f in sorted(glob.glob(qa + '/cases/*.json')):
    c = json.load(open(f))
    if 'engine' in c['runsOn'] and c['scenario']: items.append((c['id'], json.load(open(f"{qa}/scenarios/{c['id']}.json"))))
cases = len(items)
for i in range(int(n)): items.append((f'무작위{i}', fuzz.make(r, 8, Counter())[0]))
jvm = subprocess.run(['java', '-cp', cp, 'ReplayBatch'], input='\n'.join(json.dumps(s) for _, s in items) + '\n', capture_output=True, text=True); eng = [json.loads(x) for x in jvm.stdout.splitlines()]
def send(s):
    q = urllib.request.Request(base + '/api/test/scenarios', data=json.dumps(s).encode(), method='POST')
    try: return json.load(urllib.request.urlopen(q, timeout=120))
    except urllib.error.HTTPError as e: return dict(error=e.read().decode()[:300])
send(items[0][1])
with ThreadPoolExecutor(8) as p: srv = list(p.map(lambda x: send(x[1]), items))
if '--break' in sys.argv: srv[0]['record']['marks']['end']['potTotal'] = 1
bad = Counter(); values = 0; hands = 0
for (name, _), e, s in zip(items, eng, srv):
    if 'error' in e or 'error' in s: bad[name] += 1; print(name, '엔진', e.get('error'), '서버', s.get('error')); continue
    e, s = e['record'], s['record']; hands += len(e['hands'])
    for m in list(e['marks'].values()) + list(s['marks'].values()): m.pop('turnRemainingSec', None)
    for a, b in ((e, s), (s, e)):
        k, d = diff(a, b); values += k
        if d: bad[name] += 1; print(name, d[:3])
print(f'케이스 {cases}개와 무작위 {n}개, 핸드 {hands}, 비교한 값(양쪽 방향) {values}, 다른 시나리오 {len(bad)}')
