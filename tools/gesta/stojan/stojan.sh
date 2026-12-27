#!/bin/bash
# Testovací stojan pro gesta se skutečným kódem aplikace.
#
#   tools/gesta/stojan/stojan.sh [MAX_SLOV] [ŠUM] [POKUSŮ] [@SOUBOR | slovo ...]
#   např.  tools/gesta/stojan/stojan.sh 150000 0.15 3 @tools/gesta/stojan/slova_dlouha.txt
#          CH=1 tools/gesta/stojan/stojan.sh 150000 0.15 5 vyskakovací velvyslanci
#
# Bez CH se pustí CH=0, 1, 2 (ostré, rychlý tah, víc zaoblený) a vypíše se průměr.
# Potřebuje java a kotlinc (KOTLINC=/cesta/k/kotlinc, výchozí kotlinc v PATH).
# slova_dlouha.txt: 80 slov z každé skupiny délek (vzácná i dlouhá), slova_bezny_text.txt:
# 400 slov z běžného textu (cs_fictree-ud-test.conllu, při stavbě slovníku nebyl).
set -e
HERE="$(cd "$(dirname "$0")" && pwd)"
ROOT="$(cd "$HERE/../../.." && pwd)"
SRC="$ROOT/app/src/main/kotlin/cz/pekey"
OUT="${TMPDIR:-/tmp}/pekey-stojan"
mkdir -p "$OUT"
python3 -I - "$SRC/GestureEngine.kt" "$OUT/GE.kt" <<'P'
import sys
src = open(sys.argv[1], encoding="utf-8").read()
start = src.index("    private class Index(")
comp = src.index("    private companion object {")
body = src[start:comp].replace("    private class Index(", "    class Index(")
consts = src[comp:].replace("    private companion object {", "    companion object {").rstrip()
assert consts.endswith("}")
head = "package cz.pekey\n" + "".join(l + "\n" for l in src.splitlines() if l.startswith("import kotlin.math"))
head += ("class KeyGeometry(val width: Int, val height: Int, val keyWidth: Int, val keyHeight: Int,\n"
         "    val codes: IntArray, val xs: IntArray, val ys: IntArray, val widths: IntArray, val heights: IntArray)\n\n")
open(sys.argv[2], "w", encoding="utf-8").write(head + "class GE {\n" + body + consts[:-1] + "}\n")
P
cp "$SRC/DictReader.kt" "$OUT/"
"${KOTLINC:-kotlinc}" -nowarn "$OUT/GE.kt" "$OUT/DictReader.kt" "$HERE/Stojan.kt" -include-runtime -d "$OUT/stojan.jar" 2>&1 | grep -v '^Picked' || true
DICT="$ROOT/app/src/main/assets/dicts/main_cs.dict"
run() { java -Xmx2g -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -jar "$OUT/stojan.jar" "$DICT" "${1:-150000}" "${2:-0.15}" "${3:-3}" "${@:4}" 2>&1 | grep -v '^Picked'; }
if [ -n "$CH" ]; then
    run "$@"
else
    for ch in 0 1 2; do echo "== CH=$ch"; CH=$ch run "$@" | grep -v '^index'; done
fi
