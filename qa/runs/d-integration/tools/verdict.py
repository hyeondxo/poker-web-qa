#!/usr/bin/env python3
"""판정 표(verdict.html)를 만든다. 표준 라이브러리만 쓴다.

python3 verdict.py import <results.md> <절 제목> <커밋> <증거의 앞 경로> <ai-results.json>
    결과 글의 "| 번호 | 상태 | 증거 | 이유 |" 표를 읽어 AI 결과 파일을 새로 만든다. 케이스가 51개가 아니면 멈춘다.
python3 verdict.py note <ai-results.json> <글> <케이스 번호...>
    케이스에 한 줄을 덧붙인다(예: 화면에서 따라가 본 결과).
python3 verdict.py build <qa 폴더> <ai-results.json> <verdict.html>
    케이스와 AI 결과로 표를 만든다. 고른 것은 브라우저에 케이스 번호로 저장되므로 다시 만들어도 남는다.
"""
import json, re, sys
from pathlib import Path

TOTAL = 51

def load_results(path, heading, commit, prefix, out):
    text = Path(path).read_text(); at = text.index(heading); cases = {}
    for line in text[at:].splitlines()[1:]:
        if cases and not line.startswith('|'): break
        cell = [c.strip() for c in line.strip().strip('|').split('|')]
        if len(cell) != 4 or not re.fullmatch(r'(R|ON)\d\d-\d\d|(SEC|UI)-\d\d', cell[0]): continue
        cases[cell[0]] = dict(status=cell[1], reason=re.sub(r'\[([^\]]+)\]\([^)]+\)', r'\1', cell[3]), evidence=[prefix + p for p in re.findall(r'\]\(([^)]+)\)', cell[2])], notes=[])
    assert len(cases) == TOTAL, f'케이스가 {len(cases)}개'
    Path(out).write_text(json.dumps(dict(commit=commit, cases=cases), ensure_ascii=False, indent=1) + '\n')

def add_note(path, note, ids):
    data = json.loads(Path(path).read_text())
    for i in ids: data['cases'][i]['notes'].append(note)
    Path(path).write_text(json.dumps(data, ensure_ascii=False, indent=1) + '\n')

def build(qa, results, out):
    qa = Path(qa); ai = json.loads(Path(results).read_text()); rows = []
    for line in (qa / 'review.md').read_text().splitlines():
        m = re.match(r'\| (★ )?\[([A-Z0-9-]+)\]\(cases/', line)
        if not m: continue
        cell = [c.strip() for c in line.strip().strip('|').split('|')]; case = json.loads((qa / 'cases' / f'{m[2]}.json').read_text()); first = len(cell) == 7
        rows.append(dict(id=m[2], star=bool(m[1]), first=first, title=case['title'], priority=case['priority'], rules=case['rules'], situation=cell[1], why=cell[3] if first else '',
                         pre=case['preconditions'], steps=case['steps'], expected=case['expected']['text'], ai=ai['cases'][m[2]]))
    ids = [r['id'] for r in rows]; files = sorted(p.stem for p in (qa / 'cases').glob('*.json'))
    assert len(ids) == TOTAL and sorted(ids) == files == sorted(ai['cases']), '케이스가 빠지거나 겹침'
    data = json.dumps(dict(commit=ai['commit'], rows=rows), ensure_ascii=False).replace('<', '\\u003c')
    Path(out).write_text((Path(__file__).parent / 'verdict-template.html').read_text().replace('/*DATA*/null', data))
    print(f'{out}: 케이스 {len(ids)}개')

if __name__ == '__main__':
    a = sys.argv[1:]
    if a[0] == 'import': load_results(*a[1:])
    elif a[0] == 'note': add_note(a[1], a[2], a[3:])
    elif a[0] == 'build': build(*a[1:])
