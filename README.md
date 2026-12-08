# ron1n-tv

App Android TV personale per la Xiaomi TV F Pro 75 (Fire OS 8, API 30): film, serie e TV in diretta
con l'account Nuvio, in stile tvOS scuro. Il perimetro deciso è in [docs/perimetro.md](docs/perimetro.md).

## Moduli
- `:core` — Kotlin puro, testabile sulla JVM: client Nuvio (OkHttp + kotlinx.serialization), login col QR,
  rinnovo della sessione, registrazione del dispositivo. Logica presa da ron1n-nuvio.
- `:app` — Compose for TV: tema tvOS con vetro simulato, schede in alto, Home a righe, Impostazioni → Account.

## Build (sul mini PC del lab)
Tutto gira nel container `ron1n/android-builder:36` (JDK 17 + Android SDK); sull'host serve solo Docker.

```sh
cp local.example.properties local.properties   # poi compila NUVIO_SUPABASE_URL e NUVIO_SUPABASE_ANON_KEY
tools/gradle.sh :core:test :app:assembleRelease
adb connect <IP-DELLA-TV>:5555
adb install -r app/build/outputs/apk/release/app-release.apk
```

`local.properties` non va mai in git. L'APK è firmato col `~/.android/debug.keystore` del mini PC,
così gli aggiornamenti si installano sopra senza disinstallare.

## Licenza
GPL-3.0, come ron1n-nuvio (vedi `LICENSE`). Font Inter: SIL Open Font License.
