"""재생 기록과 케이스의 기대값(expected.check)을 비교한다.

사용법: python3 compare.py <qa 폴더> <기록 폴더> [--target engine|server|screen] [--json 결과.json] [--expect 개수] [--set 케이스번호 경로 값]
기록 폴더에는 <케이스번호>.json이 있어야 한다. 기록은 docs/scenario-format.md 5절의 형식이다.
check의 ui, leaks, http를 비교하려면 기록의 맨 위에 같은 이름의 칸을 넣는다(서버와 화면 묶음용).
--set은 기대값 하나를 일부러 바꿔 비교 프로그램이 실패를 내는지 볼 때 쓴다. 케이스 파일은 바꾸지 않는다.
--expect를 주면 실제로 비교한 케이스가 그 개수가 아닐 때 실패한다(미실행으로 빠진 케이스를 잡는다).
"""
import argparse, glob, json, os

UNORDERED = {'shown', 'mucked', 'folded', 'away', 'connected', 'eligible'}  # 형식이 순서를 정하지 않은 목록
BY_SEAT = {'winners', 'refunds'}
MISSING = '(없음)'

def norm(value, key):
    if isinstance(value, list):
        if key in UNORDERED: return sorted(value)
        if key in BY_SEAT and all(isinstance(x, dict) for x in value): return sorted(value, key=lambda x: x['seat'])
    return value

def diff(exp, act, path='', key=''):
    """(비교한 값의 수, [(경로, 기대, 실제)])"""
    exp, act = norm(exp, key), norm(act, key)
    if isinstance(exp, dict) and exp:
        if not isinstance(act, dict): return 1, [(path, exp, act)]
        n, bad = 0, []
        for k, v in exp.items():
            m, b = diff(v, act.get(k, MISSING), f'{path}/{k}', k); n += m; bad += b
        return n, bad
    if isinstance(exp, list) and isinstance(act, list) and exp and isinstance(exp[0], dict) and len(exp) == len(act):
        n, bad = 0, []
        for i, (e, a) in enumerate(zip(exp, act)):
            m, b = diff(e, a, f'{path}[{i}]'); n += m; bad += b
        return n, bad
    same = type(exp) is type(act) and exp == act
    return 1, [] if same else [(path, exp, act)]

def check(expected, record):
    n, bad = 0, []
    for name, exp in expected.items():
        if name == 'hands':
            got = {h['number']: h for h in record.get('hands', [])}
            for h in exp:
                m, b = diff(h, got.get(h['number'], MISSING), f"hands/{h['number']}"); n += m; bad += b
        else:
            m, b = diff(exp, record.get(name, MISSING), name, name); n += m; bad += b
    return n, bad

def main():
    p = argparse.ArgumentParser(); p.add_argument('qa'); p.add_argument('records')
    p.add_argument('--target', default='engine'); p.add_argument('--json'); p.add_argument('--expect', type=int); p.add_argument('--set', nargs=3, metavar=('ID', 'PATH', 'VALUE'))
    a = p.parse_args(); rows = []
    for f in sorted(glob.glob(os.path.join(a.qa, 'cases', '*.json'))):
        c = json.load(open(f)); i = c['id']; exp = c['expected']['check']
        if a.set and a.set[0] == i:
            node = exp; *front, last = a.set[1].split('/')
            for k in front: node = node[int(k) if isinstance(node, list) else k]
            last = int(last) if isinstance(node, list) else last
            node[last]; node[last] = json.loads(a.set[2])
        if a.target not in c['runsOn']: rows.append(dict(id=i, title=c['title'], state='미실행', values=0, bad=[], why='대상 아님: ' + ', '.join(c['runsOn']))); continue
        r = os.path.join(a.records, i + '.json')
        if not os.path.exists(r): rows.append(dict(id=i, title=c['title'], state='실패', values=0, bad=[], why='재생 기록이 없음')); continue
        n, bad = check(exp, json.load(open(r)))
        state = '실패' if bad else '통과' if n else '확인 필요'
        rows.append(dict(id=i, title=c['title'], state=state, values=n, bad=bad, why='기대값이 없음' if not n else ''))
    for x in rows:
        if x['state'] in ('실패', '확인 필요'):
            print(x['state'], x['id'], x['title'], x['why'])
            for path, e, g in x['bad']: print(f'   {path}: 기대 {json.dumps(e, ensure_ascii=False)} / 실제 {json.dumps(g, ensure_ascii=False)}')
    count = {}
    for x in rows: count[x['state']] = count.get(x['state'], 0) + 1
    print('합계', len(rows), count, '비교한 값', sum(x['values'] for x in rows))
    if a.json: json.dump(rows, open(a.json, 'w'), ensure_ascii=False, indent=1)
    compared = sum(1 for x in rows if x['values'])
    if a.expect is not None and compared != a.expect:
        print(f'비교한 케이스 {compared}개, 기대 {a.expect}개'); return 1
    return 1 if count.get('실패') or count.get('확인 필요') else 0

if __name__ == '__main__': raise SystemExit(main())
