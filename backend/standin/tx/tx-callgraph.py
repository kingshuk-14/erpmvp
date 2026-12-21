"""Static check (wave 6): every path from a REST handler, ApplicationRunner or AI tool to PostingApi.post/reverse passes through a method that OPENS a
transaction (@Transactional REQUIRED/REQUIRES_NEW/NESTED). PostingService.post/reverse/postOpening are Propagation.MANDATORY: reached without one, real Spring throws
IllegalTransactionStateException, which the in-memory harness (no proxies, no transactions) can never show.
Call graph from `javap -c -p -v` (invoke instructions, lambda/method-reference bootstrap targets); interface calls are resolved to every implementer
(over-approximation, so a reported path may be unreachable in practice, but a missing report is reliable except for reflection).
"""
import re,sys,collections
import os
W=sys.argv[1]   # work directory holding meta.tsv and javapv.txt
meta=[l.rstrip('\n').split('\t') for l in open(W+'/meta.tsv')]
cls={}; meth=collections.defaultdict(dict)
for r in meta:
    if r[0]=='C': cls[r[1]]={'super':r[2],'ifs':[x for x in r[3].split(',') if x],'iface':r[4]=='true'}
    else: meth[r[1]][r[2]]={'tx':r[3],'map':r[4]=='true'}
# subtype closure
def supers(c,seen=None):
    seen=seen if seen is not None else set()
    if c in seen or c not in cls: return seen
    seen.add(c)
    s=cls[c]['super']
    if s!='-': supers(s,seen)
    for i in cls[c]['ifs']: supers(i,seen)
    return seen
subs=collections.defaultdict(set)
for c in cls:
    for s in supers(c): subs[s].add(c)
edges=collections.defaultdict(set)   # (cls,name)->set((cls,name))
cur=None; curcls=None
boot={}   # class -> idx -> [(owner,name)]
indy=[]
bi=None
for line in open(W+'/javapv.txt'):
    if line.startswith('BootstrapMethods:'): bi='open'; continue
    if bi is not None and (line.startswith('Classfile') or (line[:1] not in (' ','\n','') and not line.startswith('BootstrapMethods'))): bi=None
    if bi is not None and curcls is not None:
        mm=re.match(r'^  (\d+): #',line)
        if mm: bi=int(mm.group(1)); boot.setdefault(curcls,{})[bi]=[]; continue
        mm=re.search(r'#\d+ REF_\w+ ([\w/$.]+)\.([\w$<>]+):',line)
        if mm and isinstance(bi,int) and 'LambdaMetafactory' not in mm.group(1) and 'StringConcatFactory' not in mm.group(1) and 'ObjectMethods' not in mm.group(1): boot[curcls][bi].append((mm.group(1).replace('/','.'),mm.group(2)))
        if line.startswith(('InnerClasses','SourceFile','NestMembers','Record','Signature')) or line.strip()=='' : bi=None
        continue
    mm=re.search(r'invokedynamic\s+#\d+,\s+\d+\s+// InvokeDynamic #(\d+):',line)
    if mm and cur: indy.append((cur,curcls,int(mm.group(1)))); continue
    m=re.match(r'^(?:public |protected |private |final |abstract |static |sealed |non-sealed )*(?:class|interface|enum|record) ([\w.$]+)',line)
    if m and not line.startswith(' '): curcls=m.group(1); continue
    m=re.match(r'^  (?:public |protected |private |static |final |abstract |synchronized |native |default )*[\w<>\[\],.$? ]*?([\w$]+|<init>|<clinit>)\(.*\)(?: throws .*)?;$',line)
    if m and not line.startswith('   '): cur=(curcls,m.group(1) if not line.strip().startswith('static {}') else '<clinit>'); continue
    if line.startswith('  static {};'): cur=(curcls,'<clinit>'); continue
    m=re.search(r'(invoke(?:virtual|special|static|interface))\s+#\d+(?:,\s+\d+)?\s+// (?:Interface)?Method (?:([\w/$.]+)\.)?\"?([\w<>$]+)\"?:',line)
    if m and cur:
        owner=(m.group(2) or curcls).replace('/','.'); name=m.group(3)
        if owner in cls:
            for k in subs.get(owner,{owner}) | supers(owner):
                if k in meth and name in meth[k]: edges[cur].add((k,name))
        continue
    m=re.search(r'new\s+#\d+\s+// class ([\w/$.]+)',line)
    if m and cur:
        k=m.group(1).replace('/','.')
        if k in meth and '$' in k:
            for n in meth[k]: edges[cur].add((k,n))
for cur,c,i in indy:
    for (o,n) in boot.get(c,{}).get(i,[]):
        if o in cls:
            for k in subs.get(o,{o}) | supers(o):
                if k in meth and n in meth[k]: edges[cur].add((k,n))
SINKS={'posting':{('com.alphaxine.alphavyne.fi.api.PostingApi','post'),('com.alphaxine.alphavyne.fi.api.PostingApi','reverse'),('com.alphaxine.alphavyne.fi.api.PostingApi','postOpening')},
       'rowlock':{('com.alphaxine.alphavyne.platform.common.records.RecordStore','findForUpdate')}}
KIND=sys.argv[2] if len(sys.argv)>2 else 'posting'
SINK=SINKS[KIND]
def opens(n):
    t=meth.get(n[0],{}).get(n[1],{}).get('tx','none')
    return t in ('REQUIRED','REQUIRES_NEW','NESTED')
entries=[(c,n) for c,ms in meth.items() for n,i in ms.items() if i['map']]
entries+=[(c,n) for c in cls if any(i.endswith('.AiTool') for i in cls[c]['ifs']) for n in meth[c] if not n.startswith('lambda')]
entries+=[(c,'run') for c in cls if 'org.springframework.boot.ApplicationRunner' in cls[c]['ifs'] and 'run' in meth[c]]
bad=collections.defaultdict(list)
for e in entries:
    if opens(e): continue
    stack=[(e,[e])]; seen={e}
    while stack:
        n,path=stack.pop()
        for t in edges.get(n,()):
            if t in SINK: bad[e].append(path+[t]); continue
            if t in seen or opens(t): continue
            if KIND=='rowlock' and t[0].endswith('JdbcRecordStores') or KIND=='rowlock' and '$Store' in t[0] and 'JdbcRecordStores' in t[0]: continue   # store factory lambdas: the call-graph over-approximates through them
            seen.add(t); stack.append((t,path+[t]))
print("sink",KIND,"- entries:",len(entries),"entries that reach it without a transaction opener:",len(bad))
for e,ps in sorted(bad.items()):
    p=min(ps,key=len)
    print(e[0].split('.')[-1]+'.'+e[1],'->',' > '.join(x[0].split('.')[-1]+'.'+x[1] for x in p[1:]))
