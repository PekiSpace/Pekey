import pickle,sys,math,torch
sys.argv=[sys.argv[0],'128','256']
exec(open('tools/lm/out/train.py').read().split('m=LM()')[0])
m=LM(); m.load_state_dict(torch.load('tools/lm/out/lm_128_256.pt')); m.eval()
sys.path.insert(0,'tools/slovnik'); sys.path.insert(0,'tools')
from eval_pred import load, prob
from sim_osobni import sentences
uni,big,byl=load('app/src/main/assets/dicts/main_cs.dict')
raw=[[t.lower() for t in ss if t.isalpha()] for ss in sentences('corpus/ud_FicTree/cs_fictree-ud-test.conllu')]
raw=[r for r in raw if r]
stoi={w:i for i,w in enumerate(itos)}
first={}
for i,w in enumerate(itos[2:],2): first.setdefault(w[0],[]).append(i)
first={k:torch.tensor(v) for k,v in first.items()}
R={'dict':0,'lm':0,'mix':0,'dict1':0,'lm1':0,'mix1':0}; tot=0
W=float(sys.argv[3]) if len(sys.argv)>3 else 1.0
with torch.no_grad():
    for k,s in enumerate(te):
        if len(s)<3: continue
        lo,_=m(torch.tensor([s[:-1]])); lp=torch.log_softmax(lo[0],-1)
        RAW=raw[k]
        for i in range(2,len(s)):   # pozice s předchozím slovem
            prev=RAW[i-2]; y=RAW[i-1]; tot+=1
            bl=big.get(prev,{})
            dl=[t.lower() for t,_ in sorted(((t,prob(uni[t],v)) for t,v in bl.items() if t[:1].isalpha()),key=lambda x:-x[1])]
            R['dict']+= y in dl[:3]
            row=lp[i-1]; row[0]=-1e9; row[1]=-1e9
            lt=[itos[j] for j in row.topk(3).indices.tolist()]
            R['lm']+= y in lt
            # mix: LM log p + bonus za pořadí ve slovníku
            cand=set(dl[:8])|set(itos[j] for j in row.topk(10).indices.tolist())
            def sc(w):
                a=row[stoi[w]].item() if w in stoi else -15.0
                b=(8-dl.index(w))*0.25 if w in dl[:8] else 0
                return a+W*b
            R['mix']+= y in sorted(cand,key=lambda w:-sc(w))[:3]
            # po prvním písmenu
            f=y[0]
            dc={w:f2 for w,f2 in byl.get(f,[])}
            for t,v in bl.items():
                if t[:1].lower()==f and t in uni: dc[t]=prob(uni[t],v)
            d1=[w.lower() for w,_ in sorted(dc.items(),key=lambda x:-x[1])[:3]]
            R['dict1']+= y in d1
            if f in first:
                ids=first[f]; sub=row[ids]; l1=[itos[ids[j]] for j in sub.topk(min(3,len(ids))).indices.tolist()]
                R['lm1']+= y in l1
                c1=set(d1)|set(itos[ids[j]] for j in sub.topk(min(10,len(ids))).indices.tolist())
                def sc1(w):
                    a=row[stoi[w]].item() if w in stoi else -15.0
                    return a+(W*0.75 if w in d1 else 0)
                R['mix1']+= y in sorted(c1,key=lambda w:-sc1(w))[:3]
print({k:round(100*v/tot,1) for k,v in R.items()}, tot)
