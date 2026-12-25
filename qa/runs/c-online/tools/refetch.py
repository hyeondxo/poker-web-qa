"""기록 파일의 방마다 핸드 목록과 행동을 지금 다시 조회해 빠진 핸드를 찾고, 다시 조회한 기록으로 바꿔 쓴다.  사용법: python3 refetch.py <서버 주소> <JSONL> <출력 JSONL>"""
import json,sys,urllib.request
b,f,o=sys.argv[1:]; g=lambda u: json.load(urllib.request.urlopen(b+u,timeout=15)); n=miss=0; w=open(o,'w')
for l in open(f):
    t=json.loads(l); t['hands']=g(f"/api/rooms/{t['code']}/hands")['hands']; no=[h['hand'] for h in t['hands']]; last=max(map(int,t['boards'])); gone=sorted(set(range(1,last+1))-set(no)); empty=[]
    t['actions']={}
    for k in no: t['actions'][str(k)]=g(f"/api/rooms/{t['code']}/hands/{k}/actions")['actions']; empty+=[k] if not t['actions'][str(k)] else []
    n+=len(no); miss+=len(gone)+len(empty); w.write(json.dumps(t)+'\n')
    if gone or empty: print(t['code'],'없는 핸드',gone[:9],'행동이 없는 핸드',empty[:9],'마지막',last)
print('핸드',n,'빠진 것',miss)
