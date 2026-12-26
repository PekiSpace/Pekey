#!/bin/bash
# Testy klávesnice Pekey v emulátoru. Píše do polí v TestFieldsActivity (jen ladicí build),
# klávesy hledá podle cache/pekey_keys.txt (ladicí build tam zapisuje jejich polohu).
# Výstup: vysledky/ (screenshoty, výpisy obrazovky, logcat) a vysledky/report.txt.
# Spuštění: commit s [test] ve zprávě.
set +e
PKG=cz.pekey
IME=cz.pekey/.PekeyService
TEST=cz.pekey/.TestFieldsActivity
OUT="$(pwd)/vysledky"
mkdir -p "$OUT"
REPORT="$OUT/report.txt"
: > "$REPORT"
OK=0
BAD=0

log() { echo "$*" | tee -a "$REPORT"; }

shot() {
    adb exec-out screencap -p > "$OUT/$1.png"
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb pull /sdcard/ui.xml "$OUT/$1.xml" >/dev/null 2>&1
    adb exec-out run-as $PKG cat cache/pekey_keys.txt > "$OUT/$1.keys.txt" 2>/dev/null
}

keys() { adb exec-out run-as $PKG cat cache/pekey_keys.txt 2>/dev/null; }

# klepnutí na klávesu podle jména (C:a, K:Shift, K:Space, S:slovo …)
tapk() {
    local xy
    xy=$(keys | awk -F'\t' -v k="$1" '$1 == k { print $2, $3; exit }')
    if [ -z "$xy" ]; then log "    ! klávesa „$1“ není na klávesnici"; return 1; fi
    adb shell input tap $xy
    sleep 0.25
}

type_word() {
    local w=$1 i ch
    for ((i = 0; i < ${#w}; i++)); do
        ch="${w:i:1}"
        case "$ch" in
            " ") tapk "K:Space" ;;
            *) tapk "C:$ch" ;;
        esac
    done
}

# tah přes klávesy (psaní gesty): body mezi středy kláves, jeden příkaz v shellu emulátoru
glide() {
    local w=$1 pts="" i ch xy
    local K
    K=$(keys)
    for ((i = 0; i < ${#w}; i++)); do
        ch="${w:i:1}"
        xy=$(echo "$K" | awk -F'\t' -v k="C:$ch" '$1 == k { print $2, $3; exit }')
        [ -z "$xy" ] && { log "    ! pro gesto chybí klávesa $ch"; return 1; }
        pts="$pts $xy"
    done
    local cmd
    cmd=$(echo "$pts" | awk '{
        n = NF / 2
        printf "input motionevent DOWN %d %d;", $1, $2
        for (i = 1; i < n; i++) {
            x0 = $(2*i-1); y0 = $(2*i); x1 = $(2*i+1); y1 = $(2*i+2)
            for (s = 1; s <= 6; s++) printf " input motionevent MOVE %d %d;", x0 + (x1-x0)*s/6, y0 + (y1-y0)*s/6
        }
        printf " input motionevent UP %d %d", $(2*n-1), $(2*n)
    }')
    adb shell "$cmd"
    # gesta hledají v celém slovníku (od 1.49): na pomalém emulátoru chvíli trvá
    sleep 3
}

# poloha pole podle popisu (content-desc)
field_xy() {
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb exec-out cat /sdcard/ui.xml | tr '>' '\n' | grep -F "content-desc=\"$1\"" | head -1 \
        | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' \
        | awk '{ printf "%d %d", ($1+$3)/2, ($2+$4)/2 }'
}

field_text() {
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
    adb exec-out cat /sdcard/ui.xml | tr '>' '\n' | grep -F "content-desc=\"$1\"" | head -1 \
        | sed -n 's/.* text="\([^"]*\)".*/\1/p' | sed 's/&#10;/\\n/g; s/&amp;/\&/g' \
        | awk -v h="$1" '{ if ($0 == h) print ""; else print }'   # prázdné pole ukazuje nápovědu
}

# Okno „… nereaguje“ (pomalý emulátor, nejčastěji UI systému po restartu) zakryje pole:
# klepnout na „Počkat“ / „Wait“, dokud tam je.
dismiss_anr() {
    local i xml b
    for i in 1 2 3 4 5; do
        adb shell uiautomator dump /sdcard/anr.xml >/dev/null 2>&1
        xml=$(adb exec-out cat /sdcard/anr.xml 2>/dev/null)
        b=$(echo "$xml" | grep -o 'text="\(Počkat\|Wait\)"[^>]*bounds="\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]"' | head -1 \
            | sed 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/')
        [ -z "$b" ] && return 0
        log "    (okno „nereaguje“ – Počkat)"
        set -- $b
        adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
        sleep 3
    done
}

focus_field() {
    local xy
    dismiss_anr
    xy=$(field_xy "$1")
    [ -z "$xy" ] && { log "    ! pole $1 nenalezeno"; return 1; }
    adb shell input tap $xy
    sleep 1.5
}

clear_field() {
    adb shell input keyevent KEYCODE_MOVE_END
    adb shell "for i in \$(seq 1 40); do input keyevent 67; done"
    sleep 0.8
}

# porovnání: název, pole, očekávaný text
check() {
    local got
    sleep 0.8
    got=$(field_text "$2")
    if [ "$got" = "$3" ]; then
        log "  OK   $1: „$got“"
        OK=$((OK + 1))
    else
        log "  CHYBA $1: čekáno „$3“, je „$got“"
        BAD=$((BAD + 1))
    fi
}

# jen zápis výsledku (bez hodnocení) – u věcí, kde správná odpověď závisí na slovníku
note() {
    sleep 0.8
    log "  INFO $1: „$(field_text "$2")“"
}

# testovací obrazovka znovu a čistá (bez otevřené klávesnice, emoji…)
# (bez force-stop: to by systém přepnul na jinou klávesnici)
fresh() {
    adb shell input keyevent 111
    adb shell am start -W -n $TEST --activity-clear-task >/dev/null
    adb shell ime set $IME >/dev/null 2>&1
    sleep 2
}

sugs() { keys | awk -F'\t' '$1 ~ /^S:/ { sub(/^S:/, "", $1); printf "%s | ", $1 }'; }

adb wait-for-device
# telefon v češtině (jako doma): systémový jazyk cs-CZ, restart uživatelského prostoru
adb root >/dev/null 2>&1; sleep 3; adb wait-for-device
adb shell setprop persist.sys.locale cs-CZ
adb shell stop; sleep 2; adb shell start
for i in $(seq 1 60); do
    [ "$(adb shell getprop sys.boot_completed | tr -d '\r')" = "1" ] && break
    sleep 3
done
# Okno „Aplikace UI systému nereaguje“ by zakrylo testovací pole (pomalý emulátor bez GPU):
# hlášky o nereagujících aplikacích skrýt a nechat systém po restartu doběhnout.
adb shell settings put global hide_error_dialogs 1
sleep 40
adb shell input keyevent 82
dismiss_anr
log "Jazyk systému: $(adb shell getprop persist.sys.locale | tr -d '\r')"
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 0

APK=$(ls app/build/outputs/apk/debug/*.apk | head -1)
log "APK: $(basename "$APK")"
adb install -r -g "$APK" 2>&1 | tail -1 | tee -a "$REPORT"
# zapnout Pekey jako klávesnici (po instalaci to systém někdy chvíli nepozná)
for i in $(seq 1 15); do
    adb shell ime enable $IME 2>&1 | tail -1
    adb shell ime set $IME 2>&1 | tail -1
    CUR=$(adb shell settings get secure default_input_method | tr -d '\r')
    [ "$CUR" = "$IME" ] || [ "$CUR" = "cz.pekey/cz.pekey.PekeyService" ] && break
    sleep 2
done
if [ "$CUR" != "$IME" ] && [ "$CUR" != "cz.pekey/cz.pekey.PekeyService" ]; then
    adb shell ime list -a -s 2>&1 | tee -a "$REPORT"
    EN=$(adb shell settings get secure enabled_input_methods | tr -d '\r')
    adb shell settings put secure enabled_input_methods "$EN:cz.pekey/.PekeyService"
    adb shell settings put secure default_input_method cz.pekey/.PekeyService
    sleep 2
    CUR=$(adb shell settings get secure default_input_method | tr -d '\r')
fi
log "Aktivní klávesnice: $CUR"
adb logcat -c
adb logcat -v time > "$OUT/logcat.txt" 2>&1 &
LOGPID=$!

# ---------------------------------------------------------------- nastavení (aplikace)
adb shell am start -W -n $PKG/.MainActivity >/dev/null
sleep 4
shot 00-nastaveni-1
for i in 2 3 4 5; do
    adb shell input swipe 540 1800 540 500 300
    sleep 1.5
    shot "00-nastaveni-$i"
done

# ---------------------------------------------------------------- psaní
adb shell am start -W -n $TEST >/dev/null
sleep 3
log ""
log "== pole text"
focus_field text
shot 01-klavesnice
log "  klávesy: $(keys | grep -c .) (řádky v pekey_keys.txt)"

type_word "ahoj "
check "ahoj + mezera (velké písmeno na začátku pole je záměr)" text "Ahoj "
shot 02-ahoj

for w in dekuji dobry mel novy pekne cesky spatne zitra byt ze rad; do
    clear_field
    type_word "$w"
    sleep 1
    log "  návrhy pro „$w“: $(sugs)"
    tapk "K:Space"
    note "$w + mezera" text
done

clear_field
type_word "prah"
sleep 1
log "  návrhy pro „prah“: $(sugs)"
shot 03-navrhy-prah
FIRST=$(keys | awk -F'\t' '$1 ~ /^S:/ { print $1; exit }')
if [ -n "$FIRST" ]; then
    tapk "$FIRST"
    note "výběr návrhu ${FIRST#S:}" text
else
    log "  CHYBA žádné návrhy"
    BAD=$((BAD + 1))
fi

clear_field
type_word "ahoj "
tapk "K:Shift"
type_word "a"
check "Shift uprostřed věty" text "Ahoj A"

clear_field
type_word "abc"
tapk "K:Backspace"
check "abc + Backspace" text "Ab"

# psaní hned za slovem v poli (mezera smazaná): návrhy pro celé slovo
clear_field
type_word "ahoj "
tapk "K:Backspace"
type_word "k"
sleep 1
S=$(sugs)
log "  návrhy po „Ahoj“ ⌫ + k: $S"
# velké písmeno závisí na tom, jestli clear_field (klávesy z adb) obnoví Shift – nehodnotí se
case "$(echo "$S" | tr 'A' 'a')" in
    ahojk*) log "  OK   pokračování ve slově"; OK=$((OK + 1)) ;;
    *) log "  CHYBA pokračování ve slově: návrhy „$S“"; BAD=$((BAD + 1)) ;;
esac
note "Ahoj ⌫ k" text

clear_field
type_word "tak, "
note "čárka a mezera" text

clear_field
glide "ahoj"
note "gesto ahoj" text
shot "03-gesto-ahoj"
shot 04-gesto-ahoj

clear_field
glide "dobry"
note "gesto dobry" text
shot "03-gesto-dobry"

clear_field
glide "pekne"
note "gesto pekne" text
shot "03-gesto-pekne"

for w in dekuji zitra prosim jak mas mam jsi tak pak den; do
    clear_field
    glide "$w"
    note "gesto $w" text
    shot "03-gesto-$w"
done

# podržení klávesy (diakritika)
clear_field
XY=$(keys | awk -F'\t' '$1 == "C:e" { print $2, $3; exit }')
adb shell input swipe $XY $XY 900
note "podržení e" text
clear_field
adb shell "input motionevent DOWN $XY; sleep 0.9" ; sleep 0.3
shot 05-podrzeni-e
adb shell input motionevent UP $XY
sleep 0.5
clear_field

# vrstvy
tapk "K:Symbols" && { sleep 1; shot 06-symboly; tapk "K:Letters"; sleep 1; }
if tapk "B:Emoji"; then sleep 1.5; shot 07-emoji; adb shell input keyevent 4; sleep 1; fi

# ---------------------------------------------------------------- věty (velká písmena)
log ""
log "== pole veta (velká písmena po tečce)"
fresh
focus_field veta
type_word "ahoj. jak"
note "ahoj. jak" veta
shot 08-veta

# ---------------------------------------------------------------- typy polí
for f in email url cislo telefon heslo; do
    log ""
    log "== pole $f"
    fresh
    focus_field $f
    shot "09-$f"
    log "  klávesy: $(keys | awk -F'\t' '{ printf "%s ", $1 }' | cut -c1-400)"
done

log ""
log "== pole heslo – bez návrhů"
type_word "test"
sleep 1
S=$(sugs)
if [ -z "$S" ]; then log "  OK   žádné návrhy v hesle"; OK=$((OK + 1)); else log "  CHYBA návrhy v hesle: $S"; BAD=$((BAD + 1)); fi

log ""
log "== pole zprava (Enter = nový řádek)"
fresh
focus_field zprava
type_word "a"
tapk "K:Enter"
type_word "b"
note "a Enter b" zprava
shot 10-zprava

# ---------------------------------------------------------------- otočení
adb shell settings put system user_rotation 1
adb shell wm user-rotation lock 1 >/dev/null 2>&1
sleep 4
fresh
focus_field text
shot 11-nasirku
adb shell input keyevent 4
adb shell settings put system user_rotation 0
adb shell wm user-rotation lock 0 >/dev/null 2>&1
sleep 3

# ---------------------------------------------------------------- náhodné ťukání
log ""
log "== monkey"
: > "$OUT/monkey.txt"
for seed in 1 2 3 4 5 6; do
    if [ $((seed % 2)) -eq 0 ]; then adb shell am start -W -n $TEST >/dev/null; sleep 1; focus_field zprava; else adb shell am start -W -n $PKG/.MainActivity >/dev/null; fi
    sleep 1
    adb shell monkey -p $PKG -s $seed --throttle 150 --pct-syskeys 0 --pct-appswitch 0 --pct-anyevent 0 -v 300 \
        >> "$OUT/monkey.txt" 2>&1
done
log "  monkey: $(grep -cE '// CRASH' "$OUT/monkey.txt") pádů, $(grep -cE 'NOT RESPONDING' "$OUT/monkey.txt") zamrznutí"
log "  aktivní klávesnice po monkey: $(adb shell settings get secure default_input_method)"

sleep 2
kill $LOGPID 2>/dev/null
CR=$(grep -nE "FATAL EXCEPTION|ANR in|Fatal signal|Process $PKG.*has died" "$OUT/logcat.txt" | head -20)
log ""
if [ -n "$CR" ]; then
    log "! v logcatu:"
    echo "$CR" | sed 's/^/    /' | tee -a "$REPORT"
    grep -nE -A25 "FATAL EXCEPTION|Fatal signal" "$OUT/logcat.txt" | head -150 > "$OUT/pady.txt"
else
    log "logcat: bez pádů"
fi
log ""
log "Ladění diakritiky (PekeyAccent):"
grep "PekeyAccent" "$OUT/logcat.txt" | sed 's/^.*PekeyAccent[^:]*: /    /' | sort -u | head -40 | tee -a "$REPORT"
log ""
log "Výsledek: $OK OK, $BAD chyb"
exit 0
