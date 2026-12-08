# Changelog

## 0.2.0 · 2026-12-08
- Home con le righe dei cataloghi degli addon, a copertine: Cinemeta prima del login, gli addon dell'account dopo.
- Le righe vuote non si mostrano più.
- Icone lineari in stile SF Symbols nelle schede; Cerca e Impostazioni solo icona.
- Copertine con cache in memoria e su disco.
- Fluidità sulla TV: sfondo disegnato una volta in una bitmap piccola, niente sfondo della finestra, niente vetro sotto le copertine (prima ~18 fps, collo di bottiglia la GPU).

## 0.1.0 · 2026-12-08
- Prime fondamenta: progetto Kotlin/Compose for TV con moduli `:core` e `:app`, minSdk 30.
- Tema tvOS scuro con vetro simulato (tinta, luce in alto, bordo illuminato), font Inter.
- Card a fuoco: +5%, ombra, riflesso e inclinazione che segue le frecce del telecomando.
- Schede in alto (Home, Film, Serie, TV, Cerca, Impostazioni) che spariscono scorrendo; Home a righe vuote.
- Login col QR all'account Nuvio e registrazione della TV come "Nuvio TV", con test su `:core`.
