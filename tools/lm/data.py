# korpus → posloupnosti id slov (malá písmena, jen slova; věta začíná <s>)
import sys, collections, pickle
sys.path.insert(0,'tools/slovnik'); sys.path.insert(0,'tools')
from sim_osobni import sentences
train=[l.split(':')[0] for l in open('tools/lm/korpusy.txt').read().split()]
def sents(paths):
    out=[]
    for p in paths:
        for s in sentences(p):
            ws=[]
            for t in s:
                if t.isalpha(): ws.append(t.lower())
            if ws: out.append(ws)
    return out
tr=sents(train); te=sents(['corpus/ud_FicTree/cs_fictree-ud-test.conllu'])
cnt=collections.Counter(w for s in tr for w in s)
V=30000
itos=['<unk>','<s>']+[w for w,_ in cnt.most_common(V-2)]
stoi={w:i for i,w in enumerate(itos)}
enc=lambda ss:[[1]+[stoi.get(w,0) for w in s] for s in ss]
pickle.dump((itos,enc(tr),enc(te)),open('tools/lm/out/data.pkl','wb'))
ntok=sum(len(s) for s in tr); cov=sum(c for w,c in cnt.items() if w in stoi)/sum(cnt.values())
print(len(tr),'vět',ntok,'tokenů, pokrytí slovníkem',round(cov,3), 'test vět',len(te))
