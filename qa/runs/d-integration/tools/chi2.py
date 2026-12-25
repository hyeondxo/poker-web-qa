"""카이제곱 분포의 위쪽 확률과 기준값. 표준 라이브러리만 쓴다.
사용법: python3 chi2.py <자유도> <유의수준>            기준값을 출력
        python3 chi2.py power <자유도> <유의수준> <비중심도>   검정력(모의실험 20만 번)을 출력"""
import math, random, sys
def sf(x, df):
    """P(X >= x). 불완전 감마 함수(급수와 연분수)."""
    a, z = df / 2, x / 2
    if z <= 0: return 1.0
    front = math.exp(-z + a * math.log(z) - math.lgamma(a))
    if z < a + 1:
        term = total = 1 / a; n = a
        while term > total * 1e-16: n += 1; term *= z / n; total += term
        return 1 - total * front
    b = z + 1 - a; c = 1e300; d = 1 / b; h = d
    for i in range(1, 100000):
        an = -i * (i - a); b += 2; d = an * d + b; d = 1 / (d or 1e-300); c = b + an / c or 1e-300; h *= d * c
        if abs(d * c - 1) < 1e-15: break
    return front * h
def critical(df, alpha):
    lo, hi = 0.0, df * 3 + 100.0
    for _ in range(200):
        mid = (lo + hi) / 2
        if sf(mid, df) > alpha: lo = mid
        else: hi = mid
    return hi
if __name__ == "__main__":
    if sys.argv[1] == "power":
        df, alpha, nc = int(sys.argv[2]), float(sys.argv[3]), float(sys.argv[4]); c = critical(df, alpha); r = random.Random(1); n = 200000; m = math.sqrt(nc)
        print(round(sum((r.gauss(m, 1) ** 2 + r.gammavariate((df - 1) / 2, 2)) >= c for _ in range(n)) / n, 3))
    else: print(round(critical(int(sys.argv[1]), float(sys.argv[2])), 3))
