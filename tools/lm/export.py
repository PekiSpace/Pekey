# Export modelu: 8bitové váhy (měřítko po řádcích), slovník; ověření přesnosti po zaokrouhlení
import sys, struct, torch, pickle
sys.argv=[sys.argv[0],'128','256']
exec(open('tools/lm/out/train.py').read().split('m=LM()')[0])
m=LM(); m.load_state_dict(torch.load('tools/lm/out/lm_128_256.pt')); m.eval()
_t=open('tools/lm/out/train.py').read(); exec(_t[_t.index('def evaluate'):_t.index('opt=')])
def q8(w):
    s=w.abs().max(dim=1).values.clamp(min=1e-8)/127.0
    q=torch.round(w/s[:,None]).clamp(-127,127).to(torch.int8)
    return q,s
sd=m.state_dict()
# zaokrouhlený model pro kontrolu
mq=LM(); sq={k:v.clone() for k,v in sd.items()}
for k in ['emb.weight','rnn.weight_ih_l0','rnn.weight_hh_l0']:
    q,s=q8(sd[k]); sq[k]=q.float()*s[:,None]
mq.load_state_dict(sq); mq.eval()
m_orig=m
for name,mm in (('plná přesnost',m_orig),('8 bitů',mq)):
    m=mm; h,ppl=evaluate(2000); print(name,'top3',round(h,2),'perplexita',round(ppl,1))
out=open(sys.argv[3] if len(sys.argv)>3 else 'tools/lm/out/cs_lm.bin','wb')
V,E=sd['emb.weight'].shape; H=sd['rnn.weight_hh_l0'].shape[1]
out.write(b'PKLM'); out.write(struct.pack('<4i',1,V,E,H))
voc='\n'.join(itos).encode('utf-8'); out.write(struct.pack('<i',len(voc))); out.write(voc)
for k in ['emb.weight','rnn.weight_ih_l0','rnn.weight_hh_l0']:
    q,s=q8(sd[k]); out.write(s.float().numpy().astype('<f4').tobytes()); out.write(q.numpy().tobytes())
b=(sd['rnn.bias_ih_l0']+sd['rnn.bias_hh_l0']).float().numpy().astype('<f4'); out.write(b.tobytes())
out.write(sd['proj.weight'].float().numpy().astype('<f4').tobytes())   # E×H
out.write(sd['proj.bias'].float().numpy().astype('<f4').tobytes())
out.write(sd['out_bias'].float().numpy().astype('<f4').tobytes())
out.close()
import os; print('soubor',os.path.getsize('tools/lm/out/cs_lm.bin'),'B')
# referenční výstup pro kontrolu Kotlinu
m=mq
with torch.no_grad():
    for sent in ['jak se','dobrou','mám tě','zítra půjdeme do']:
        ids=[1]+[{w:i for i,w in enumerate(itos)}.get(w,0) for w in sent.split()]
        lo,_=m(torch.tensor([ids])); lp=torch.log_softmax(lo[0,-1],-1); lp[0]=-1e9; lp[1]=-1e9
        t=lp.topk(5); print('REF',sent,'|',' '.join(f'{itos[i]}:{v:.3f}' for v,i in zip(t.values.tolist(),t.indices.tolist())))
