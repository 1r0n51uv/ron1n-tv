<div align="center">

<img src="app/src/main/res/drawable-nodpi/ron1n_mark.png" width="112" alt="Logo di ron1n tv">

# ron1n tv

**Film, serie, TV in diretta e sport in un’unica app per Fire TV, Android TV e Google TV, tutta in italiano.**

[![Ultima release](https://img.shields.io/github/v/release/1r0n51uv/ron1n-tv?label=release&style=for-the-badge&color=FF2A2A)](https://github.com/1r0n51uv/ron1n-tv/releases/latest)
[![Data della release](https://img.shields.io/github/release-date/1r0n51uv/ron1n-tv?label=pubblicata&style=for-the-badge)](https://github.com/1r0n51uv/ron1n-tv/releases/latest)
[![Download](https://img.shields.io/github/downloads/1r0n51uv/ron1n-tv/total?label=download&style=for-the-badge)](https://github.com/1r0n51uv/ron1n-tv/releases)

[![Ultimo commit](https://img.shields.io/github/last-commit/1r0n51uv/ron1n-tv?label=ultimo%20commit&style=flat-square)](https://github.com/1r0n51uv/ron1n-tv/commits/main)
[![Licenza](https://img.shields.io/badge/Licenza-GPL--3.0-blue?style=flat-square)](LICENSE)
[![Basata su](https://img.shields.io/badge/Basata%20su-Nuvio%20%2B%20IPTV-8A2BE2?style=flat-square)](https://github.com/homelessbrian/NuvioPlusIPTV)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.3-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Android TV](https://img.shields.io/badge/Android%20TV-7.0%2B%20%28API%2024%29-3DDC84?style=flat-square&logo=androidtv&logoColor=white)](#installazione)
[![Fire TV](https://img.shields.io/badge/Fire%20TV-supportata-FF9900?style=flat-square&logo=amazonfiretv&logoColor=white)](#installazione)
[![ABI](https://img.shields.io/badge/ABI-armeabi--v7a-555?style=flat-square)](#installazione)
[![Lingua](https://img.shields.io/badge/Lingua-italiano-009246?style=flat-square)](#-cosa-cè)

📦 **[Scarica l’ultima versione](https://github.com/1r0n51uv/ron1n-tv/releases/latest)** · [Tutte le release](https://github.com/1r0n51uv/ron1n-tv/releases)

</div>

---

ron1n tv è un fork personale di [Nuvio + IPTV](https://github.com/homelessbrian/NuvioPlusIPTV), che a sua volta si basa su [NuvioTV](https://github.com/NuvioMedia/NuvioTV). Tiene il motore e il player di Nuvio e li adatta all'uso di tutti i giorni in Italia: lingua e cataloghi italiani, una Home pensata per quello che si guarda davvero, e solo le funzioni che servono.

Il fork segue gli aggiornamenti di Nuvio + IPTV: le novità di upstream vengono unite in `main`.

> [!TIP]
> Cerchi un'app più leggera, che faccia anche da home della TV? È [ron1n tvOS](https://github.com/1r0n51uv/ron1n-tvOS), dove si concentra lo sviluppo.

## ✨ Cosa c'è

- **Tutto in italiano**: interfaccia, Calendario, Sport e nomi dei cataloghi. Restano solo italiano e inglese.
- **Cataloghi italiani**: l'addon TMDB configurato in it-IT viene aggiunto e messo primo al primo avvio.
- **Home ordinata**: Continua a guardare, In arrivo, Preferiti, Canali preferiti, poi i cataloghi.
- **In arrivo**: le prossime puntate delle serie seguite, i programmi della guida TV (con il badge LIVE quando sono in onda, e OK apre il canale) e le partite delle squadre preferite della settimana.
- **Film e Serie**: due pagine con lo stesso aspetto della Home, filtrate per tipo.
- **Trailer** in alto a destra quando ci si ferma su un titolo.
- **Barra laterale** nera sfumata, con logo e nome, che non cambia sezione da sola.
- **Indietro non chiude mai l'app**: riporta alla Home, e riaprendo si torna dov'eri.
- **Impostazioni rapide** come prima voce, con le fonti torrent da attivare o spegnere.
- **Player completo**: salta intro, riepilogo e titoli di coda, episodio successivo in automatico con la stessa fonte e precaricato, sottotitoli OpenSubtitles anche per i titoli TMDB.
- **TV in diretta, Sport e Calendario** di Nuvio + IPTV, con lo Sport limitato al calcio europeo.
- Addon e plugin, P2P, accesso all'account Nuvio con QR, VPN integrata, aggiornamenti dall'app.

## ✂️ Cosa è stato tolto

Debrid, Usenet, profili multipli, Trakt e Simkl, watch party, lingue diverse da italiano e inglese, Sentry. La build è solo per `armeabi-v7a`.

## Installazione

1. Scarica `ron1n-tv-fork-X.Y.Z.apk` dall'[ultima release](https://github.com/1r0n51uv/ron1n-tv/releases/latest).
2. Installalo sulla TV, per esempio con adb:
   ```sh
   adb connect <ip-della-tv>:5555
   adb install -r ron1n-tv-fork-X.Y.Z.apk
   ```
3. Le versioni successive si installano dall'app.

**Requisiti**: Android TV, Google TV o Fire TV con Android 7.0 (API 24) o più recente, processore ARM (`armeabi-v7a`).

## Compilare

```sh
tools/gradle.sh :app:assembleFullDebug
```

Le chiavi (Supabase, TMDB, IntroDB e simili) vanno in `local.properties`, che non è nel repository.

## 🙌 Crediti

Tutto il lavoro di base è di [NuvioMedia](https://github.com/NuvioMedia/NuvioTV) e di [homelessbrian](https://github.com/homelessbrian/NuvioPlusIPTV) con i suoi collaboratori (VPN, Multiview e portali Stalker di [ghbarker](https://github.com/ghbarker)). Dati sportivi da ESPN e TheSportsDB, palinsesti da TVmaze, immagini da TMDB, rilevamento pubblicità con [Comskip](https://github.com/erikkaashoek/Comskip). ron1n tv non è affiliata a nessuno di loro.

## Note legali

L'app è un player lato client: non ospita né distribuisce contenuti e non include canali, playlist o fonti. Usa solo fonti che possiedi o a cui hai diritto di accedere.

Distribuita con licenza **GNU General Public License v3.0**, come Nuvio. Vedi [LICENSE](LICENSE).
