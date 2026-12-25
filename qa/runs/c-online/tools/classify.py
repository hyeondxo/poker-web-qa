"""fuzz.py가 남긴 failures.json을 종류와 칸별로 센다. 사용법: python3 classify.py <failures.json>"""
import collections, json, re, sys
count = collections.Counter(); example = {}
for x in json.load(open(sys.argv[1])):
    for b in x['bad']:
        k = (b[0], re.sub(r'\d+', 'N', str(b[1]))); count[k] += 1; example.setdefault(k, (x['seed'], x['index'], b))
for k, n in count.most_common(30): print(n, *k, '| 예:', json.dumps(example[k], ensure_ascii=False)[:300])
