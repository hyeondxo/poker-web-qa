"""서버에서 진행한 판을 뽑아 엔진과 테스트 모드의 서버에서 재생하고, 원래의 핸드 기록과 비교한다. 핸드 번호를 준 뽑기와 진행 중인 핸드도 본다.
사용법: python3 export_compare.py <export_games.mjs나 play.mjs의 JSONL> <server.args> @<classpath 파일> <테스트 모드 서버 주소> <시나리오를 둘 폴더> [--break]"""
import json, os, subprocess, sys, urllib.request
from concurrent.futures import ThreadPoolExecutor
src, args, cp, base, out = sys.argv[1:6]; cp = open(cp[1:]).read().strip(); os.makedirs(out, exist_ok=True); T = [json.loads(x) for x in open(src)]
a = open(args).read(); main = 'poker.server.runServer'; assert main in a; open(out + '/export.args', 'w').write(a.replace(main, 'poker.server.exportScenario'))
def export(t):
    f = f"{out}/{t['code']}.json"; p = subprocess.run(['java', '@' + out + '/export.args', t['code'], f], capture_output=True, text=True)
    return f if p.returncode == 0 and os.path.exists(f) else (p.stdout + p.stderr)[-400:]
with ThreadPoolExecutor(3) as p: files = list(p.map(export, T))
def server(s):
    try: return json.load(urllib.request.urlopen(urllib.request.Request(base + '/api/test/scenarios', data=json.dumps(s).encode(), method='POST'), timeout=300))['record']
    except urllib.error.HTTPError as e: return dict(hands=[], error=e.read().decode()[:300])
total = dict(판=0, 핸드=0, 값=0, 어긋남=0)
for t, f in zip(T, files):
    if not f.endswith('.json'): print(t['code'], '뽑기 실패', f); total['어긋남'] += 1; continue
    s = json.load(open(f)); e = json.loads(subprocess.run(['java', '-cp', cp, 'ReplayBatch'], input=json.dumps(s) + '\n', capture_output=True, text=True).stdout); recs = dict(엔진=e.get('record', dict(hands=[], error=e.get('error'))), 서버=server(s)); total['판'] += 1
    if '--break' in sys.argv: t['hands'][0]['stacks'][next(iter(t['hands'][0]['stacks']))] += 1
    for who, r in recs.items():
        if r.get('error') or len(r['hands']) != len(t['hands']): print(t['code'], who, r.get('error'), '핸드 수', len(r['hands']), len(t['hands'])); total['어긋남'] += 1
        for h, g in zip(t['hands'], r['hands']):
            win = {}
            for p in g['pots']:
                for w in p['winners']: win[str(w['seat'])] = win.get(str(w['seat']), 0) + w['amount']
            pos = lambda d: {k: v for k, v in d.items() if v}
            want = dict(number=h['hand'], level=h['level'], button=h['button'], sb=h['smallBlind'], bb=h['bigBlind'], board=h['board'], stacks=pos(h['stacks']), win=pos(h['winners']), refunds=pos(h['refunds']))
            got = dict(number=g['number'], level=g['level'], button=g['positions']['button'], sb=g['positions']['smallBlind'], bb=g['positions']['bigBlind'], board=g['board'], stacks=pos(g['stacks']), win=win, refunds={str(x['seat']): x['amount'] for x in g['refunds']}); total['핸드'] += 1; total['값'] += len(want)
            if want != got: total['어긋남'] += 1; print(t['code'], who, h['hand'], [(k, want[k], got[k]) for k in want if want[k] != got[k]][:3])
        if t.get('finished') and r['hands'] and r['marks']['end']['ranks'] != t['ranks']: total['어긋남'] += 1; print(t['code'], who, '순위', t['ranks'], r['marks']['end']['ranks'])
print(json.dumps(total, ensure_ascii=False))
sys.exit(bool(total['어긋남']))
