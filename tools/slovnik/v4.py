#!/usr/bin/env python3
"""
Slovník Pekey v4: hovorová slova zpět nahoru a dvojice slov (předpověď dalšího slova) znovu.

Použití:
  python3 tools/slovnik/v4.py VSTUP.dict VÝSTUP.dict cs_full.txt KORPUS.conllu[:VÁHA] ...

1) Četnosti: v3 smíchal četnosti s wordfreq, a tím stáhl dolů slova, která se píšou v chatu
   (ahoj, víš, děláš, promiň, počkej, čau). Časté slovo, které je v titulcích (hermitdave/FrequencyWords,
   OpenSubtitles 2018, cs_full.txt) o hodně častější, než říká slovník, se zvedne o W_SUB rozdílu,
   nejvýš o RAISE_MAX. Jen zvedá, nikdy nesnižuje; nová slova nepřidává.

2) Dvojice: nativní knihovna předpovídá další slovo JEN ze seznamu dvojic u předchozího slova
   (Dictionary::getPredictions). v3 bral jen dvojice s „lift“ ≥ 2, takže běžná navazující slova
   chyběla a většina slov měla 1–3 dvojice. Teď: až MAX_PER_WORD nejčastějších navazujících slov
   (podle počtu v korpusu) a hodnota 0–15 taková, aby výsledná pravděpodobnost v knihovně
   (u + (v+1)·(255−u)/16,5) odpovídala log P(slovo | předchozí) = log P(slovo) + log lift.
   Stávající dvojice, které korpus nezná, zůstanou, pokud se vejdou.
"""
import math
import os
import sys
from collections import Counter, defaultdict

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
from dict_bigrams import (  # noqa: E402
    F_NOT_A_WORD, F_OFFENSIVE, all_nodes, corpus_pairs, parse, serialize
)

# stupnice četností slovníku: f ≈ ICPT + SCALE·log2(p) (proložení slovníku proti titulkům,
# korelace 0,80; odpovídá kódování AOSP, kde 1 bit ≈ 8–9 bodů)
SCALE = 9.22
ICPT = 264.3
W_SUB = 0.5         # o kolik rozdílu se podhodnocené slovo zvedne
RAISE_MAX = 20      # nejvýš o tolik bodů (titulky přeceňují filmová slova: kapitáne, seržante)
EST_MIN = 130       # jen slova, která jsou v titulcích opravdu častá (zhruba prvních 5 000)
SUB_MIN = 20        # slovo musí být v titulcích aspoň tolikrát
RAISE_MIN = 6       # menší rozdíl se neřeší (šum)

MAX_PER_WORD = 24
SHOW = {"ahoj", "víš", "děláš", "promiň", "počkej", "čau", "musíš", "kapitáne", "pojď", "dobrej"}
MIN_RAW = 2         # dvojice musí být v korpusu aspoň dvakrát (bez ohledu na váhu)
MIN_RAW_NAME = 10   # navazující vlastní jméno (velké písmeno) aspoň tolikrát: ne „ahoj → Agáto“
MAX_BIGRAM = 15


def raise_spoken(words, sub_path):
    counts = {}
    total = 0
    for line in open(sub_path, encoding="utf-8"):
        p = line.split()
        if len(p) == 2 and p[1].isdigit():
            counts[p[0]] = int(p[1])
            total += int(p[1])
    raised = []
    for w, n in words.items():
        c = counts.get(w)
        if c is None or c < SUB_MIN or w != w.lower():
            continue
        est = ICPT + SCALE * math.log2(c / total)
        if est >= EST_MIN and est - n.freq >= RAISE_MIN:
            new = min(255, n.freq + min(RAISE_MAX, round(W_SUB * (est - n.freq))))
            raised.append((w, n.freq, new))
            n.freq = new
    return raised


def encode(u, lift):
    """Hodnota dvojice 0–15 pro cílovou pravděpodobnost u + SCALE·log2(lift)."""
    if u >= 255:
        return 0
    boost = SCALE * math.log2(lift) if lift > 0 else 0.0
    step = (255 - u) / 16.5
    return max(0, min(MAX_BIGRAM, round(boost / step - 1)))


def main():
    src, dst, sub_path, *corpora = sys.argv[1:]
    data = open(src, "rb").read()
    header, roots = parse(data)

    words = {}
    for n in all_nodes(roots):
        if n.freq is not None and not n.flags & (F_NOT_A_WORD | F_OFFENSIVE):
            words[n.word] = n

    raised = raise_spoken(words, sub_path)
    print(f"zvednuto {len(raised)} slov, např.:",
          ", ".join(f"{w} {a}→{b}" for w, a, b in sorted(raised, key=lambda x: -ICPT)[:0] + [r for r in raised if r[0] in SHOW]))

    # počty bez vah (kvůli MIN_RAW) a s vahami (pořadí a síla)
    raw, _, _ = corpus_pairs([c.partition(":")[0] for c in corpora])
    pairs, sentences, tokens = corpus_pairs(corpora)
    print(f"korpus: {sentences} vět, {tokens} tokenů, {len(pairs)} různých dvojic")

    def source(w):
        lw = w.lower()
        return words.get(lw) or words.get(w)

    def target(w):
        return words.get(w) or words.get(w.lower())

    grouped = defaultdict(Counter)
    tcount = Counter()
    for (p, w), c in pairs.items():
        if raw[(p, w)] < MIN_RAW:
            continue
        s, t = source(p), target(w)
        if s is None or t is None:
            continue
        if t.word[:1].isupper() and raw[(p, w)] < MIN_RAW_NAME:
            continue
        grouped[s][t] += c
        tcount[t] += c
    total = sum(tcount.values())

    old_total = sum(len(n.bigrams) for n in words.values())
    for n in words.values():
        succ = grouped.get(n)
        if not succ:
            continue
        n_s = sum(succ.values())
        top = succ.most_common(MAX_PER_WORD)
        new = {}
        for t, c in top:
            lift = (c / n_s) / (tcount[t] / total)
            new[t] = encode(t.freq, lift)
        # stávající dvojice, které korpus nezná, se doplní, pokud je místo
        for t, f in n.bigrams:
            if len(new) >= MAX_PER_WORD:
                break
            if t not in new:
                new[t] = f
        n.bigrams = sorted(new.items(), key=lambda x: -x[1])

    out = serialize(header, roots)
    _, r2 = parse(out)
    total_b = sum(len(n.bigrams) for n in all_nodes(r2))
    with_b = sum(1 for n in all_nodes(r2) if n.bigrams)
    open(dst, "wb").write(out)
    print(f"dvojic: {old_total} → {total_b}, slov s dvojicemi {with_b}, velikost {len(data)} → {len(out)} B")


if __name__ == "__main__":
    main()
