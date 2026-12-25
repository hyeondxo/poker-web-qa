# 확인용 계산기 B. 룰북만 보고 계산기 A와 따로 작성했다.
import json,glob,os,sys
from itertools import combinations
from collections import Counter
D=sys.argv[1] if __name__=="__main__" else None; LV=[(25,50),(50,100),(75,150),(100,200),(150,300),(200,400),(300,600),(400,800),(600,1200),(800,1600),(1000,2000)]
RK='23456789TJQKA'; ALL=[r+s for r in RK for s in 'cdhs']
def five(c):
    v=sorted((RK.index(x[0])+2 for x in c),reverse=True); fl=len({x[1] for x in c})==1
    st=0
    if len(set(v))==5: st=v[0] if v[0]-v[4]==4 else (5 if v==[14,5,4,3,2] else 0)
    g=sorted(Counter(v).items(),key=lambda t:(-t[1],-t[0])); sh=tuple(n for _,n in g); k=tuple(a for a,_ in g)
    if fl and st: return (8,st)
    if sh==(4,1): return (7,)+k
    if sh==(3,2): return (6,)+k
    if fl: return (5,)+tuple(v)
    if st: return (4,st)
    return ({(3,1,1):3,(2,2,1):2,(2,1,1,1):1,(1,1,1,1,1):0}[sh],)+k
best=lambda c:max(five(x) for x in combinations(c,5))
class T:
    def __init__(s,d):
        s.st={x['seat']:x['stack'] for x in d['seats']}; s.order=sorted(s.st); s.d=d
        s.lv=d['level']; s.dur=d.get('levelDurationSec',180); s.rem=d.get('levelRemainingSec',s.dur)
        s.out={}; s.hands=[]; s.marks={}; s.att={}; s.pos=None; s.n=0; s.players=[p for p in s.order if s.st[p]>0]
    def nxt(s,a,ok): # a의 왼쪽(번호가 커지는 쪽)
        return min((p for p in ok if p!=a),key=lambda p:(p-a)%9) if any(p!=a for p in ok) else a
    def alive(s): return [p for p in s.order if s.st[p]>0]
    def deal(s,h):
        al=s.alive(); s.n+=1
        if s.pos is None:
            b=s.d['button']
            if len(al)==2: sb=b; bb=s.nxt(b,al)
            else: sb=s.nxt(b,al); bb=s.nxt(sb,al)
        else:
            _,psb,pbb=s.pos; bb=s.nxt(pbb,al)
            if len(al)==2: sb=b=[p for p in al if p!=bb][0]
            else: sb=pbb; b=psb
        s.pos=(b,sb,bb); s.sbLive=sb in al
        s.hl=s.lv; S,B=LV[s.lv-1]; s.BB=B
        s.start=dict(s.st); s.inh=al; s.fold=set(); s.tot={p:0 for p in al}; s.rd={p:0 for p in al}
        dk=list(h['deck']); dk+= [c for c in ALL if c not in dk]; assert len(set(dk))==52
        o=sorted(al,key=lambda p:((p-b-1)%9)); s.lorder=o
        s.hole={p:[dk[i],dk[i+len(o)]] for i,p in enumerate(o)}; s.rest=dk[2*len(o):]; s.board=[]
        if s.sbLive: s.put(sb,min(S,s.st[sb]))
        s.put(bb,min(B,s.st[bb]))
        s.cur=B; s.w=B; s.acted={}; s.street=0; s.over=False; s.agg=None; s.shown=[]; s.last=bb; s.go()
    def put(s,p,x): s.st[p]-=x; s.rd[p]+=x; s.tot[p]+=x
    live=lambda s:[p for p in s.inh if p not in s.fold]
    can=lambda s:[p for p in s.live() if s.st[p]>0]
    def tgt(s,p): # 맞춰야 할 금액
        ot=[q for q in s.live() if q!=p]
        if ot and all(s.st[q]==0 for q in ot): return max(s.rd[q] for q in ot)
        return s.cur
    def go(s):
        while True:
            if len(s.live())==1: return s.end(False)
            c=s.can()
            if len(c)==0 or (len(c)==1 and s.rd[c[0]]>=s.tgt(c[0])): return s.end(True)
            need=[p for p in c if p not in s.acted or s.rd[p]<s.cur]
            if need: s.act=min(need,key=lambda p:((p-s.last-1)%9)); return
            if s.street==3: return s.end(True)
            s.street+=1; s.openb(); s.rd={p:0 for p in s.inh}; s.cur=0; s.w=s.BB; s.acted={}; s.last=s.pos[0]; s.agg=None
    def openb(s):
        n=[0,3,4,5][s.street]; s.board=s.rest[:n]
    def legal(s):
        p=s.act; t=s.tgt(p); mx=s.rd[p]+s.st[p]; L=dict(fold=t>s.rd[p],check=t<=s.rd[p],callTo=min(t,mx) if t>s.rd[p] else None,bet=None,raiseTo=None)
        ot=[q for q in s.live() if q!=p]
        if all(s.st[q]==0 for q in ot): return L
        if s.cur==0: m=min(s.BB,mx); L['bet']=dict(min=m,max=mx); return L
        if p in s.acted and s.cur-s.rd[p]<s.w: return L
        if mx<=s.cur: return L
        L['raiseTo']=dict(min=min(s.cur+s.w,mx),max=mx); return L
    def try_(s,e):
        p=e['seat']; a=e['action']; m=e.get('amount')
        if e.get('token')=='invalid': return 'INVALID_TOKEN'
        if e.get('turn')=='last': return 'TOO_LATE'
        if s.over or p!=s.act: return 'NOT_YOUR_TURN'
        if e.get('from',p)!=p: return '?'
        L=s.legal()
        if a in('fold','check'):
            if not L[a]: return 'ILLEGAL_ACTION'
        elif a=='call':
            if L['callTo'] is None: return 'ILLEGAL_ACTION'
        else:
            k=L['bet' if a=='bet' else 'raiseTo']
            if k is None: return 'ILLEGAL_ACTION'
            if m<=0: return '?'
            if m>k['max']: return 'INSUFFICIENT_CHIPS'
            if m<k['min']: return 'BELOW_MINIMUM'
        if a=='fold': s.fold.add(p)
        elif a=='call': s.put(p,L['callTo']-s.rd[p])
        elif a in('bet','raise'):
            inc=m-s.cur
            s.put(p,m-s.rd[p])
            # R09: BB보다 적은 첫 올인은 폭을 바꾸지 않음(BB 유지)
            if inc>=s.w: s.w=inc
            s.cur=m; s.agg=p
        s.acted[p]=1; s.last=p; s.go(); return None
    def end(s,sd):
        live=s.live(); t=sorted(s.tot.values()); top=max(s.tot,key=s.tot.get); ref=[]
        d=t[-1]-t[-2]
        if d: s.tot[top]-=d; s.st[top]+=d; ref=[dict(seat=top,amount=d)]
        s.showOrder=None; muck=[]
        if sd:
            if any(s.st[p]==0 and p in live and not (ref and p==top) for p in live) or any(s.start[p]-s.tot[p]==0 for p in live): allin=True
            else: allin=False
            s.street=3; s.openb(); sc={p:best(s.hole[p]+s.board) for p in live}
            if allin: s.shown=sorted(live)
            else:
                f=s.agg if s.agg in live else None
                o=sorted(live,key=lambda p:((p-f)%9 if f else (p-s.pos[0]-1)%9)); s.showOrder=[]; hi=None
                for p in o:
                    if hi is None or sc[p]>=hi: s.showOrder.append(p); hi=sc[p]
                    else: muck.append(p)
                s.shown=sorted(s.showOrder)
        # 팟: 칩 한 개 단위로 층을 쌓는 방식(독립적인 계산)
        lay={}
        for lvl in range(1,max(s.tot.values())+1):
            el=tuple(sorted(p for p in live if s.tot[p]>=lvl)); lay[el]=lay.get(el,0)+sum(1 for p in s.tot if s.tot[p]>=lvl)
        assert () not in lay
        pots=[]
        for el,am in sorted(lay.items(),key=lambda x:-len(x[0])):
            if len(el)==1: w=list(el)
            else: mx=max(sc[p] for p in el); w=[p for p in el if sc[p]==mx]
            w.sort(key=lambda p:(p-s.pos[0]-1)%9); q,r=divmod(am,len(w))
            ws=[dict(seat=p,amount=q+(i<r)) for i,p in enumerate(w)]
            for x in ws: s.st[x['seat']]+=x['amount']
            pots.append(dict(amount=am,eligible=list(el),winners=ws))
        s.over=True; s.act=None
        assert sum(s.st.values())==sum(s.start.values())
        dead=[p for p in s.inh if s.st[p]==0]; left=len(s.alive())
        for p in dead: s.out[p]=left+1+sum(1 for q in dead if s.start[q]>s.start[p])
        if left==1: s.out[s.alive()[0]]=1
        s.hands.append(dict(number=s.n,refunds=ref,pots=pots,shown=s.shown,mucked=muck,showOrder=s.showOrder,board=s.board,stacks=dict(s.st)))
    def snap(s):
        return dict(status='finished' if len(s.alive())==1 and s.over else 'running',level=dict(number=s.lv,remainingSec=s.rem),handLevel=s.hl,
          positions=dict(button=s.pos[0],smallBlind=s.pos[1] if s.sbLive else None,bigBlind=s.pos[2]),street=['preflop','flop','turn','river'][s.street],
          board=list(s.board),hole=s.hole,stacks=dict(s.st),potTotal=0 if s.over else sum(s.tot.values()),toAct=s.act,legal=None if s.over else s.legal(),
          folded=sorted(s.fold),shown=s.shown,ranks=dict(s.out),handOver=s.over)
    def run(s):
        for h in s.d['hands']:
            s.deal(h)
            for e in h['events']:
                k=e['type']
                if k=='action':
                    r=s.try_(e); assert r is None,(e,r)
                elif k=='attempt':
                    r=s.try_(e); s.att[e['id']]=dict(accepted=r is None,reason=r)
                elif k=='mark': s.marks[e['name']]=json.loads(json.dumps(s.snap()))
                elif k=='advance':
                    x=e['seconds']
                    while x>=s.rem and s.lv<11: x-=s.rem; s.lv+=1; s.rem=s.dur
                    s.rem-=x
                else: raise NotImplementedError(k)
        s.marks['end']=json.loads(json.dumps(s.snap()))
def cmp(exp,got,path,out,skip):
    if isinstance(exp,dict):
        for k,v in exp.items():
            if k in skip: out['skip']+=1; continue
            if not isinstance(got,dict) or k not in got: out['bad'].append((path+'/'+k,v,'없음')); continue
            cmp(v,got[k],path+'/'+k,out,skip)
    elif path.endswith('winners'):
        f=lambda z:sorted((x['seat'],x['amount']) for x in z); out['n']+=1
        if f(exp)!=f(got): out['bad'].append((path,exp,got))
    elif isinstance(exp,list) and exp and isinstance(exp[0],dict):
        if len(exp)!=len(got): out['bad'].append((path,exp,got)); return
        for i,(a,b) in enumerate(zip(exp,got)): cmp(a,b,f'{path}[{i}]',out,skip)
    else:
        out['n']+=1
        if exp!=got: out['bad'].append((path,exp,got))
if __name__=='__main__':
    N=0;ok=0;bad=0;man=[]
    for f in sorted(glob.glob(D+'/qa/cases/*.json')):
        c=json.load(open(f)); 
        if not c['scenario']: man.append(c['id']+'(시나리오 없음)'); continue
        d=json.load(open(D+'/'+c['scenario'])); t=T(d)
        try: t.run()
        except NotImplementedError as e: man.append(f"{c['id']}({e})"); continue
        except AssertionError as e: man.append(f"{c['id']}(행동 불일치 {e})"); continue
        ck=c['expected']['check']; out=dict(n=0,bad=[],skip=0); sk={'ui','leaks','http','away','connected','extraTimeSec','turnRemainingSec'}
        cmp(json.loads(json.dumps(ck.get('attempts',{}))),t.att,'attempts',out,sk); cmp(ck.get('marks',{}),t.marks,'marks',out,sk)
        for h in ck.get('hands',[]): cmp(h,json.loads(json.dumps(t.hands[h['number']-1])),f"hand{h['number']}",out,sk)
        N+=out['n']; bad+=len(out['bad']); ok+=not out['bad']
        if out['bad']: print(c['id'],out['bad'][:4])
    print('재생해서 모두 같은 케이스',ok,'비교한 값',N,'다른 값',bad); print('재생하지 않은 것',man)
