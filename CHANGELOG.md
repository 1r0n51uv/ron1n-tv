# Changelog

## 0.3.0 · 2026-12-09
- Righe personali dall'account Nuvio: Continua a guardare, Nuovi episodi, In arrivo questa settimana.
- Barra delle schede circolare; le schede si aprono solo spostandosi con le frecce.
- Login col QR con conto alla rovescia, Rigenera e Annulla.
- Scheda del titolo: immagine grande, trama, Riproduci/Riprendi (Play in arrivo), stagioni ed episodi.
- TV in diretta: categorie e canali Xtream con guida breve, player a schermo intero con cambio canale.
- Cerca con la tastiera di sistema: parte da sola dopo 3 lettere, risultati dagli addon.
- Configurazione dal telefono: pagina sulla rete di casa (QR in Impostazioni) per la sorgente IPTV.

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
