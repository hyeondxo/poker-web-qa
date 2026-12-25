"""확인용 계산기 A. 룰북만 보고 시나리오를 재생해 기록을 만든다. 엔진 코드와 관계없이 작성했다."""
import itertools
from collections import Counter
LV=[(25,50),(50,100),(75,150),(100,200),(150,300),(200,400),(300,600),(400,800),(600,1200),(800,1600),(1000,2000)]
RK='23456789TJQKA'; ALL=[r+s for r in RK for s in 'cdhs']
def rank5(cs):
    v=sorted((RK.index(c[0])+2 for c in cs),reverse=True); fl=len({c[1] for c in cs})==1
    cnt=sorted(Counter(v).items(),key=lambda x:(-x[1],-x[0])); sh=[n for _,n in cnt]; o=[r for r,_ in cnt]
    st=0
    if len(o)==5:
        if v[0]-v[4]==4: st=v[0]
        elif v==[14,5,4,3,2]: st=5
    if st and fl:return (8,st)
    if sh[0]==4:return (7,*o)
    if sh[:2]==[3,2]:return (6,*o)
    if fl:return (5,*v)
    if st:return (4,st)
    if sh[0]==3:return (3,*o)
    if sh[:2]==[2,2]:return (2,*o)
    if sh[0]==2:return (1,*o)
    return (0,*v)
def best(cs): return max(rank5(c) for c in itertools.combinations(cs,5))
class Bad(Exception): pass
class Rej(Exception): pass
class Sim:
    def __init__(s,sc):
        s.sc=sc; s.P={}
        for x in sc['seats']:
            h=x.get('kind','human')=='human'
            s.P[x['seat']]=dict(stack=x['stack'],human=h,conn=h and x.get('connected',True),tab='main',extra=x.get('extraTimeSec',60),away=x.get('away',False),miss=0,lost=None,out=x['stack']==0)
        s.lvl=sc['level']; s.dur=sc.get('levelDurationSec',180); s.lrem=sc.get('levelRemainingSec',s.dur)
        s.status='running'; s.pausedFor=0; s.ranks={}; s.marks={}; s.attempts={}; s.hands=[]; s.h=None; s.pos=None; s.last={}
        s.total=sum(p['stack'] for p in s.P.values())
    def alive(s): return [k for k in sorted(s.P) if s.P[k]['stack']>0]
    def after(s,seat,pool): return min(pool,key=lambda x:((x-seat-1)%10))
    def order(s,seat,pool): return sorted(pool,key=lambda x:((x-seat-1)%10))
    def place(s):
        a=s.alive()
        if s.pos is None:
            b=s.sc['button']; 
            if len(a)==2: bb=[x for x in a if x!=b][0]; s.pos=dict(button=b,smallBlind=b,bigBlind=bb)
            else:
                o=s.order(b,a); s.pos=dict(button=b,smallBlind=o[0],bigBlind=o[1])
            return
        bb=s.after(s.pos['bigBlind'],a)
        if len(a)==2:
            o=[x for x in a if x!=bb][0]; s.pos=dict(button=o,smallBlind=o,bigBlind=bb); return
        sb=s.pos['bigBlind']; bt=s.pos['_sbseat'] if '_sbseat' in s.pos else s.pos['smallBlind']
        s.pos=dict(button=bt,smallBlind=sb if sb in a else None,bigBlind=bb,_sbseat=sb)
    def start(s,hd):
        s.place(); a=s.alive(); s.settleLevel=s.lvl
        sb,bb=LV[s.lvl-1]
        d=list(hd.get('deck',[])); d+= [c for c in ALL if c not in d]
        bt=s.pos['button']; o=[s.pos['bigBlind'],bt] if len(a)==2 else s.order(bt,a)
        n=len(o); hole={p:[d[i],d[i+n]] for i,p in enumerate(o)}
        s.h=dict(number=len(s.hands)+1,level=s.lvl,sb=sb,bb=bb,order=a,hole=hole,rest=d[2*n:],board=[],street='preflop',folded=set(),tot={x:0 for x in a},rnd={x:0 for x in a},acted=set(),cur=bb,width=bb,start={x:s.P[x]['stack'] for x in a},over=False,aggr=None,shown=[],mucked=[],refunds=[],pots=[],open=False)
        if s.pos['smallBlind']: s.put(s.pos['smallBlind'],sb)
        s.put(s.pos['bigBlind'],bb); s.actor=None; s.prev=s.pos['bigBlind']; s.go()
    def put(s,p,n):
        n=min(n,s.P[p]['stack']); s.P[p]['stack']-=n; s.h['tot'][p]+=n; s.h['rnd'][p]+=n
    def live(s): return [x for x in s.h['order'] if x not in s.h['folded']]
    def allin(s,p): return s.P[p]['stack']==0
    def callto(s,p):
        opp=[x for x in s.live() if x!=p]
        if opp and all(s.allin(x) for x in opp): return min(s.h['cur'],max(s.h['rnd'][x] for x in opp))
        return s.h['cur']
    def owes(s,p): return max(0,s.callto(p)-s.h['rnd'][p])
    def go(s):
        """다음 차례를 정하거나 라운드와 핸드를 끝낸다"""
        while True:
            h=s.h; L=s.live(); s.actor=None
            if len(L)==1: return s.finish(False)
            ch=[x for x in L if not s.allin(x)]
            stop=len(ch)<=1 and all(s.owes(x)==0 for x in ch)
            if stop:
                h['open']=True; need=5-len(h['board']); h['board']+=h['rest'][:need]; h['rest']=h['rest'][need:]
                return s.finish(True)
            need=[x for x in ch if x not in h['acted'] or s.owes(x)>0]
            if need:
                s.actor=s.order(s.prev,need)[0]; s.elapsed=0; s.turnid=getattr(s,'turnid',0)+1; s.auto(); return
            if h['street']=='river': return s.finish(True)
            k=3 if h['street']=='preflop' else 1
            h['board']+=h['rest'][:k]; h['rest']=h['rest'][k:]
            h['street']={'preflop':'flop','flop':'turn','turn':'river'}[h['street']]
            h['rnd']={x:0 for x in h['rnd']}; h['acted']=set(); h['cur']=0; h['width']=h['bb']; h['aggr']=None; s.prev=s.pos['button']
    def auto(s):
        if s.status=='running' and s.actor and s.P[s.actor]['away']: s.do(s.actor,'check' if s.legal(s.actor)['check'] else 'fold',None,direct=False)
    def legal(s,p):
        h=s.h; ow=s.owes(p); st=s.P[p]['stack']; mx=h['rnd'][p]+st
        L=dict(fold=ow>0,check=ow==0,callTo=min(s.callto(p),mx) if ow>0 else None,bet=None,raiseTo=None)
        opp=[x for x in s.live() if x!=p]
        if all(s.allin(x) for x in opp): return L
        if h['cur']==0: L['bet']=dict(min=min(h['bb'],mx),max=mx); return L
        if p in h['acted'] and h['cur']-h['rnd'][p]<h['width']: return L
        if mx<=h['cur']: return L
        L['raiseTo']=dict(min=min(h['cur']+h['width'],mx),max=mx); return L
    def do(s,p,a,amt,direct=True):
        h=s.h; L=s.legal(p)
        if a in('fold','check'):
            if not L[a]: raise Rej('ILLEGAL_ACTION')
            if a=='fold': h['folded'].add(p)
        elif a=='call':
            if L['callTo'] is None: raise Rej('ILLEGAL_ACTION')
            s.put(p,s.owes(p))
        else:
            r=L['bet'] if a=='bet' else L['raiseTo']
            if r is None: raise Rej('ILLEGAL_ACTION')
            if amt>r['max']: raise Rej('INSUFFICIENT_CHIPS')
            if amt<r['min']: raise Rej('BELOW_MINIMUM')
            inc=amt-h['cur']; s.put(p,amt-h['rnd'][p]); h['cur']=amt; h['aggr']=p
            if inc>=h['width']: h['width']=inc
        h['acted'].add(p); s.last[p]=s.turnid; s.prev=p
        if direct: s.P[p]['miss']=0
        s.go()
    def finish(s,show):
        h=s.h; h['over']=True; s.actor=None; T=h['tot']; L=s.live()
        o=sorted(T.values(),reverse=True); top=max(T,key=T.get); ex=o[0]-o[1]
        if ex>0: s.P[top]['stack']+=ex; T[top]-=ex; h['refunds']=[dict(seat=top,amount=ex)]
        pots=[]; lo=0
        for hi in sorted({T[x] for x in L}):
            amt=sum(min(max(v-lo,0),hi-lo) for v in T.values()); el=[x for x in L if T[x]>=hi]
            if amt: pots.append([amt,el])
            lo=hi
        m=sum(max(v-lo,0) for v in T.values())
        if m: raise Bad('남은 칩')
        sc={x:best(h['hole'][x]+h['board']) for x in L} if show else {}
        for amt,el in pots:
            w=el if len(el)==1 else [x for x in el if sc[x]==max(sc[y] for y in el)]
            w=s.order(s.pos['button'],w); q,r=divmod(amt,len(w)); win=[]
            for i,x in enumerate(w): g=q+(i<r); s.P[x]['stack']+=g; win.append(dict(seat=x,amount=g))
            h['pots'].append(dict(amount=amt,eligible=el,winners=win))
        if show:
            if any(h['start'][x]==h['tot'][x]+sum(r['amount'] for r in h['refunds'] if r['seat']==x) for x in L): h['open']=True
            if h['open']: h['shown']=sorted(L)
            else:
                b=s.pos['button']; sq=s.order(b,L)
                if h['aggr']: i=sq.index(h['aggr']); sq=sq[i:]+sq[:i]
                bs=None
                for x in sq:
                    if bs is None or sc[x]>=bs: h['shown'].append(x); bs=sc[x]
                    else: h['mucked'].append(x)
        left=len(s.alive()); out=[x for x in h['order'] if s.P[x]['stack']==0]
        for x in out: s.ranks[x]=left+1+sum(h['start'][y]>h['start'][x] for y in out); s.P[x]['out']=True
        rec=dict(number=h['number'],level=h['level'],positions={k:v for k,v in s.pos.items() if k[0]!='_'},board=list(h['board']),refunds=h['refunds'],pots=h['pots'],shown=h['shown'],mucked=h['mucked'],stacks={k:p['stack'] for k,p in s.P.items()})
        if not h['open']: rec['showOrder']=h['shown']
        s.hands.append(rec)
        if sum(p['stack'] for p in s.P.values())!=s.total: raise Bad('칩 총합')
        if left==1: s.status='finished'; s.ranks[s.alive()[0]]=1
    def humans(s): return [p for k,p in s.P.items() if p['human'] and not p['out']]
    def chk(s):
        if s.status=='running' and s.humans() and not any(p['conn'] for p in s.humans()): s.status='paused'; s.pausedFor=0
        elif s.status=='paused' and any(p['conn'] for p in s.humans()): s.status='running'; s.elapsed=0; s.auto()
    def advance(s,n):
        for _ in range(n):
            for p in s.P.values():
                if p['lost'] is not None:
                    p['lost']+=1
                    if p['lost']==15: p['conn']=False; p['lost']=None
            if s.status=='paused':
                s.pausedFor+=1
                if s.pausedFor>=1800: s.status='aborted'
                continue
            if s.status!='running': continue
            s.lrem-=1
            if s.lrem==0 and s.lvl<11: s.lvl+=1; s.lrem=s.dur
            if s.actor:
                s.elapsed+=1; p=s.P[s.actor]
                if s.elapsed>30: p['extra']-=1
                if s.elapsed>=30 and p['extra']<=0:
                    a=s.actor; p['miss']+=1
                    if p['miss']>=2: p['away']=True
                    s.do(a,'check' if s.legal(a)['check'] else 'fold',None,direct=False)
            s.chk()
    def snap(s):
        h=s.h; r=dict(status=s.status,stacks={k:p['stack'] for k,p in s.P.items()},extraTimeSec={k:p['extra'] for k,p in s.P.items()},connected=[k for k,p in s.P.items() if p['conn']],away=[k for k,p in s.P.items() if p['away']],ranks=None if s.status=='aborted' else dict(s.ranks),level=dict(number=s.lvl,remainingSec=s.lrem),
          street=h['street'],handLevel=h['level'],positions={k:v for k,v in s.pos.items() if k[0]!='_'},board=list(h['board']),folded=sorted(h['folded']),hole=h['hole'],toAct=s.actor,potTotal=0 if h['over'] else sum(h['tot'].values()),shown=list(h['shown']),handOver=h['over'])
        if s.actor: r['legal']=s.legal(s.actor); r['turnRemainingSec']=max(0,30-s.elapsed)
        if sum(r['stacks'].values())+r['potTotal']!=s.total: raise Bad('칩 총합(중간)')
        return r
    def run(s):
        hs=s.sc['hands']
        for i,hd in enumerate(hs):
            if i and not s.h['over']: raise Bad(f'{i}번째 핸드가 끝나지 않음')
            if s.status!='running': raise Bad('진행할 수 없는 상태')
            s.start(hd)
            for e in hd['events']:
                t=e['type']
                if t in('action','attempt'):
                    p=e['seat']; why=None
                    try:
                        if e.get('token')=='invalid': raise Rej('INVALID_TOKEN')
                        if e.get('tab','main')!=s.P[p]['tab'] or e.get('from',p)!=p: raise Rej(None)
                        if e.get('turn')=='last' : raise Rej('TOO_LATE')
                        if s.actor!=p: raise Rej('NOT_YOUR_TURN')
                        s.do(p,e['action'],e.get('amount'))
                        ok=True
                    except Rej as x: ok=False; why=x.args[0]
                    if t=='action' and not ok: raise Bad(f'행동이 거절됨 {e} {why} {s.legal(p) if s.actor==p else s.actor}')
                    if t=='attempt': s.attempts[e['id']]=dict(accepted=ok,reason=why)
                elif t=='mark': s.marks[e['name']]=s.snap()
                elif t=='advance': s.advance(e['seconds'])
                elif t=='disconnect': s.P[e['seat']]['lost']=0
                elif t=='connect': s.P[e['seat']].update(conn=True,lost=None,away=False,miss=0,tab=e.get('tab','main')); s.chk()
                elif t=='leave': s.P[e['seat']].update(conn=False,away=True); s.chk(); s.auto() if s.actor==e['seat'] else None
                elif t=='return': s.P[e['seat']].update(away=False,miss=0)
                elif t=='serverRestart': [p.update(conn=False,lost=None) for p in s.P.values()]; s.chk()
                else: raise Bad(t)
        s.marks['end']=s.snap()
        return dict(attempts=s.attempts,marks=s.marks,hands=s.hands)
