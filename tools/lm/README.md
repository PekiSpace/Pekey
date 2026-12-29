# Model celé věty (NextWordModel)

Malý jazykový model (LSTM, 4,3 milionu parametrů, 30 000 nejčastějších slov) pro předpověď
dalšího slova v češtině. V aplikaci `app/src/main/kotlin/cz/pekey/NextWordModel.kt`,
soubor `app/src/main/assets/lm/cs_lm.bin` (8bitové váhy, 4,9 MB).

Spouští se z kořene repa; korpusy UD (git clone github.com/UniversalDependencies/UD_Czech-PDT,
-CAC, -CLTT, -PUD, -FicTree) do složky `corpus/`, výstupy do `tools/lm/out/`. Potřebuje PyTorch.

1. `python3 tools/lm/data.py` – věty z korpusů (`korpusy.txt`, test = cs_fictree-ud-test), slovník 30 000 slov
2. `python3 tools/lm/train.py 128 256 2` – trénink (2 epochy, na 2 jádrech asi 35 minut)
3. `python3 tools/lm/export.py` – 8bitový export do `out/cs_lm.bin`, kontrola přesnosti a referenční výstupy
   (řádky REF – stejné musí vrátit Kotlin)
4. `python3 tools/lm/eval2.py x x 1.0` – srovnání se slovníkem na testu

Výsledek (beletrie mimo trénink, další slovo mezi 3 návrhy): slovník 13,5 %, model 16,1 %,
model + slovník 17,0 %; po prvním písmenu 36,2 / 37,0 / 37,5 %. 8bitové váhy přesnost nemění.

Licence dat: UD_Czech-PDT a UD_Czech-FicTree jsou CC BY-NC-SA 4.0 (ne pro komerční použití),
CAC, CLTT a PUD CC BY-SA 4.0.
