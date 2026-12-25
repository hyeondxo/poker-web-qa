"""봇만 있는 판의 핸드 기록에서 칩을 다시 더하고, 자리와 버튼에 따른 승률의 치우침과 시간 초과를 센다. 표준 라이브러리만 쓴다.
사용법: python3 analyze_games.py <기준값> <결과.json> <JSONL...>"""
import collections, json, random, sys
from concurrent.futures import ProcessPoolExecutor
from chi2 import sf
SEATS = [1, 2, 3, 4, 5, 6]
def read(path):
    out = []
    for line in open(path):
        t = json.loads(line); hs = t['hands']; bad = []; g = dict(id=t['code'], button=t['button'], n=len(hs), finished=t['finished'])
        if [h['hand'] for h in hs] != list(range(1, t['lastHand'] + 1)): bad.append('빠지거나 겹친 핸드')
        prev = None; seat = {s: [0, 0] for s in SEATS}; dist = {d: [0, 0] for d in range(6)}; acts = auto = 0
        for h in hs:
            a = {int(k): v for k, v in h['startingStacks'].items()}; b = {int(k): v for k, v in h['stacks'].items()}
            if sum(a.values()) != t['total'] or sum(b.values()) != t['total']: bad.append(f"칩 합 {h['hand']}")
            if min(b.values()) < 0: bad.append(f"음수 {h['hand']}")
            if prev is not None and {k: v for k, v in a.items() if v} != {k: v for k, v in prev.items() if v}: bad.append(f"이어지지 않음 {h['hand']}")
            prev = b; live = [s for s in SEATS if a.get(s)]; won = {int(k) for k, v in h['winners'].items() if v}
            for s in live: seat[s][0] += 1; seat[s][1] += s in won
            if len(live) == 6:
                for s in live: d = (s - h['button']) % 6; dist[d][0] += 1; dist[d][1] += s in won
            for x in t['actions'][str(h['hand'])]: acts += 1; auto += bool(x['auto'])
        r = {int(k): v for k, v in t['ranks'].items() if int(k) in SEATS}
        if sorted(r) != SEATS or list(r.values()).count(1) != 1: bad.append(f'순위 {r}')
        g.update(rank=r, seat=seat, dist=dist, acts=acts, auto=auto, bad=bad); out.append(g)
    return out
def boot(job):
    seed, n, rows = job; r = random.Random(seed); m = len(rows); w = len(rows[0]); out = []
    for _ in range(n):
        tot = [0] * w
        for row in r.choices(rows, k=m):
            for i in range(w): tot[i] += row[i]
        out.append([tot[i + 1] / tot[i] for i in range(0, w, 2)])
    return out
def main():
    limit, dest, *paths = sys.argv[1:]; limit = float(limit)
    with ProcessPoolExecutor(12) as ex:
        games = [g for part in ex.map(read, paths) for g in part]; n = len(games)
        rows = [[v for s in SEATS for v in g['seat'][s]] + [v for d in range(6) for v in g['dist'][d]] + [v for s in SEATS for v in (1, int(g['rank'].get(s) == 1))] for g in games]
        sims = [x for part in ex.map(boot, [(20270112 + i, 100, rows) for i in range(20)]) for x in part]
    ci = lambda i: (lambda v: [round(v[49] * 100, 2), round(v[1949] * 100, 2)])(sorted(x[i] for x in sims)); tot = [sum(r[i] for r in rows) for i in range(36)]; rate = lambda i: round(tot[2 * i + 1] / tot[2 * i] * 100, 2)
    wins = [sum(g['rank'].get(s) == 1 for g in games) for s in SEATS]; chi = sum((w - n / 6) ** 2 / (n / 6) for w in wins)
    R = [0.0] * 6; sq = 0.0
    for g in games:
        v = [g['rank'][s] for s in SEATS]; avg = [sum(x < a for x in v) + (sum(x == a for x in v) + 1) / 2 for a in v]
        for i, a in enumerate(avg): R[i] += a; sq += a * a
    fr = 5 * sum((x - n * 3.5) ** 2 for x in R) / (sq - n * 6 * 49 / 4)
    bad = [(g['id'], g['bad'][:3]) for g in games if g['bad']]
    res = dict(games=n, finished=sum(g['finished'] for g in games), hands=sum(g['n'] for g in games), handsPerGame=dict(zip(('min', 'median', 'max'), (lambda v: (v[0], v[len(v) // 2], v[-1]))(sorted(g['n'] for g in games)))), firstButton=dict(sorted(collections.Counter(g['button'] for g in games).items())),
        chipProblems=sum(len(g['bad']) for g in games), problemGames=bad[:10], actions=sum(g['acts'] for g in games), autoActions=sum(g['auto'] for g in games), tiedGames=sum(len(set(g['rank'].values())) < 6 for g in games), limit=limit,
        winsBySeat=dict(zip(SEATS, wins)), winnerChi2=round(chi, 3), winnerP=round(sf(chi, 5), 4), meanRankBySeat={s: round(R[i] / n, 3) for i, s in enumerate(SEATS)}, friedman=round(fr, 3), friedmanP=round(sf(fr, 5), 4),
        gameWinRate={s: dict(rate=rate(12 + i), ci95=ci(12 + i)) for i, s in enumerate(SEATS)}, handWinRateBySeat={s: dict(hands=tot[2 * i], rate=rate(i), ci95=ci(i)) for i, s in enumerate(SEATS)},
        handWinRateByDistanceFromButton={d: dict(hands=tot[2 * (6 + d)], rate=rate(6 + d), ci95=ci(6 + d)) for d in range(6)})
    json.dump(res, open(dest, 'w'), ensure_ascii=False, indent=1); print(json.dumps(res, ensure_ascii=False, indent=1)); print('좌석 치우침:', '기준 안' if chi <= limit and fr <= limit else '기준을 넘음', '/ 칩과 기록:', '어긋남 없음' if not bad else '어긋남 있음')
if __name__ == '__main__': main()
