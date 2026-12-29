# Malý jazykový model (LSTM) pro předpověď dalšího slova
import pickle, time, math, random, sys, torch, torch.nn as nn
torch.set_num_threads(2); torch.manual_seed(0); random.seed(0)
itos,tr,te=pickle.load(open('tools/lm/out/data.pkl','rb'))
V=len(itos); E=int(sys.argv[1]) if len(sys.argv)>1 else 128; H=int(sys.argv[2]) if len(sys.argv)>2 else 256
EPOCHS=float(sys.argv[3]) if len(sys.argv)>3 else 2
class LM(nn.Module):
    def __init__(s):
        super().__init__()
        s.emb=nn.Embedding(V,E); s.rnn=nn.LSTM(E,H,batch_first=True); s.proj=nn.Linear(H,E)
        s.out_bias=nn.Parameter(torch.zeros(V))
    def forward(s,x,h=None):
        y,h=s.rnn(s.emb(x),h)
        return s.proj(y)@s.emb.weight.T+s.out_bias, h
m=LM(); print('parametrů',sum(p.numel() for p in m.parameters()),flush=True)
# trénink po větách seskupených podle délky
def batches(data,bs=64,maxlen=40):
    ss=[s[:maxlen+1] for s in data if len(s)>=2]
    ss.sort(key=len); bl=[ss[i:i+bs] for i in range(0,len(ss),bs)]; random.shuffle(bl); return bl
def pad(b):
    L=max(len(s) for s in b); x=torch.zeros(len(b),L,dtype=torch.long); 
    for i,s in enumerate(b): x[i,:len(s)]=torch.tensor(s)
    mask=torch.zeros(len(b),L,dtype=torch.bool)
    for i,s in enumerate(b): mask[i,1:len(s)]=True
    return x,mask
def evaluate(n=600):
    m.eval(); hit=tot=0; nll=0; cnt=0
    with torch.no_grad():
        for s in te[:n]:
            if len(s)<2: continue
            x=torch.tensor([s]); lo,_=m(x[:, :-1]); y=x[0,1:]
            top=lo[0].topk(4,dim=-1).indices   # bez <unk>
            for i in range(len(y)):
                t=[k for k in top[i].tolist() if k!=0][:3]
                tot+=1; hit+= y[i].item()!=0 and y[i].item() in t
            lp=torch.log_softmax(lo[0],-1); nll+=-lp[range(len(y)),y].sum().item(); cnt+=len(y)
    m.train(); return 100*hit/tot, math.exp(nll/cnt)
opt=torch.optim.Adam(m.parameters(),lr=2e-3); lossf=nn.CrossEntropyLoss()
step=0; t0=time.time(); bl=batches(tr); total=int(len(bl)*EPOCHS)
print('dávek na epochu',len(bl),flush=True)
while step<total:
    for b in batches(tr):
        x,mask=pad(b); lo,_=m(x[:,:-1]); tgt=x[:,1:]; mk=mask[:,1:]
        loss=lossf(lo[mk],tgt[mk]); opt.zero_grad(); loss.backward(); nn.utils.clip_grad_norm_(m.parameters(),1.0); opt.step()
        step+=1
        for g in opt.param_groups: g['lr']=2e-3*max(0.1,1-step/total)
        if step%200==0: print(f'krok {step}/{total} ztráta {loss.item():.3f} {time.time()-t0:.0f}s',flush=True)
        if step%2000==0 or step==total:
            h,ppl=evaluate(); print(f'  TEST top3 {h:.1f} % perplexita {ppl:.0f}',flush=True)
            torch.save(m.state_dict(),f'tools/lm/out/lm_{E}_{H}.pt')
        if step>=total: break
