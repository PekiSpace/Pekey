# Licence a původ kódu

Pekey keyboard je šířená pod licencí **GNU GPL v3** (soubor `LICENSE`).

Části převzaté z Blackline Keyboard (vychází z HeliBoard/LeanType a AOSP LatinIME):

- `app/src/main/kotlin/cz/pekey/GestureTrail.kt` – kreslení stopy gesta (AOSP, Apache-2.0 AND GPL-3.0-only)
- `app/src/main/kotlin/cz/pekey/Shortcuts.kt` – značky a úpravy textových zkratek (GPL-3.0-only)

Slovníky a jejich zdroje viz `tools/slovnik/`.

Přibalené jsou jen slovníky češtiny a angličtiny. Další jazyky (němčina, francouzština, italština, polština,
ukrajinština) mají rozložení kláves a slovník se k nim nahraje v nastavení (např. experimentální slovníky
z projektu Helium314/aosp-dictionaries).

Předpověď z celé věty používá malý jazykový model (`assets/lm/cs_lm.bin`) natrénovaný
v `tools/lm/` na korpusech Universal Dependencies: UD_Czech-PDT a UD_Czech-FicTree (CC BY-NC-SA 4.0),
UD_Czech-CAC, -CLTT a -PUD (CC BY-SA 4.0). Kvůli licenci NC se model nesmí použít komerčně.
Ze stejných korpusů jsou i dvojice slov ve slovníku (`tools/slovnik/`).

Hlasové zadávání používá knihovnu whisper.cpp (MIT, github.com/ggml-org/whisper.cpp); model Whisper si uživatel nahraje sám.

Návrhy, opravy a předpověď slov používají otevřený nativní kód AOSP LatinIME (Apache License 2.0,
`app/src/main/cpp/latinime`), převzatý z Blackline Keyboard. Uzavřená knihovna Googlu
`libjni_latinimegoogle.so` už v Pekey není.
