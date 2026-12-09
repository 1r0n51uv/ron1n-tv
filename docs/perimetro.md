# ron1n-tv · perimetro deciso

## Cos'è
- App Android nuova, scritta da zero. Nome e repository: ron1n-tv (privato). Licenza GPL-3.
- Solo uso personale, installata a mano. Un solo profilo.
- TV: Xiaomi TV F Pro 75 (2026), Fire TV OS (Fire OS 8, Android 11, API 30), 2 GB di RAM, quad Cortex-A55, Mali-G52. Niente Google Play Services.
- Codice da riusare: solo ron1n-nuvio (la logica sì, l'interfaccia no). Da 1r0-iptv non si prende nulla.

## Nuvio
- Login con QR e registrazione del dispositivo come in ron1n-nuvio. Nome client registrato: "Nuvio TV".
- Account condiviso: libreria, Continua a guardare, progressi e visti. Niente Trakt né Simkl.
- Addon in stile Stremio letti dall'account; si gestiscono solo nell'app Nuvio (sola lettura qui).
- Plugin di Nuvio (raccolte di scraper JavaScript): le raccolte si leggono dall'account (tabella plugins), ogni scraper è acceso con le impostazioni predefinite, nessuna schermata di configurazione. Motore QuickJS con la logica di ron1n-nuvio (core/plugin); le estensioni DEX solo se servono. Si implementa con il blocco fonti e Play. (Decisione del 2026-12-08.)
- NUVIO_SUPABASE_URL e NUVIO_SUPABASE_ANON_KEY solo in local.properties sul mini PC.

## Contenuti
- On demand prima di tutto (film e serie).
- Catalogo unico: film e serie da addon e dal VOD del provider IPTV fusi, un titolo una volta.
- Al Play parte da sola la fonte migliore; elenco fonti a un tasto. Regola: audio italiano prima della qualità.
- Metadati: addon più TMDB in italiano (chiave gratuita dalla pagina QR).
- IPTV: una sola sorgente (Xtream o M3U); guida solo dal provider.
- TV in diretta: guida a griglia completa (stile TiviMate), catch-up, guida in sovrimpressione con Sinistra.
- Sport: fascia in Home con squadre seguite (Napoli, Serie A, Champions; configurabili) e su quale canale vederle. Dati ESPN senza chiave (codice in ron1n-nuvio).

## Home e navigazione
- Schede testuali in alto che spariscono scorrendo (niente barra laterale).
- Solo righe, niente Top Shelf: Continua a guardare, Nuovi episodi, In arrivo (settimana), fascia sport. Niente Suggeriti AI.
- Sotto le righe personali, le righe dei cataloghi degli addon come in Nuvio (Popolari, Più votati e i cataloghi degli addon dell'account, nell'ordine dell'account). Prima del login si usa Cinemeta pubblico. La Home non è mai vuota: le righe senza contenuti non si mostrano. (Decisione del 2026-12-08.)
- Schede con un'icona lineare in stile SF Symbols accanto al nome; Cerca e Impostazioni solo icona, come su tvOS.
- All'avvio riapre dove l'avevi lasciata; se eri nel player: scheda del titolo con Riprendi a fuoco (per un canale, la guida su quel canale), senza ripartire da sola.

## Player
- ExoPlayer (Media3, audio ffmpeg) con mpv solo come ripiego automatico quando ExoPlayer fallisce, ricordato per contenuto o canale.
- Sottotitoli in italiano solo se l'audio non è italiano.
- Fine episodio: parte il prossimo con conto alla rovescia; salta sigla quando il dato esiste (IntroDb, AniSkip, capitoli).
- Da ron1n-nuvio si copia la logica (core/player: regole di qualità, scelta automatica, ripiego fonte, frame rate, Dolby Vision/HDR10+, buffer; sottotitoli da addon con cache e codifica; skip intro). L'interfaccia del player (162 file, ~77.000 righe) si riscrive, piccola e veloce.

## Aspetto
- tvOS puro dal kit Apple tvOS UI, come c0n50le. Nessun rosso Ronin. Solo tema scuro. Vetro fisso al massimo, senza impostazione.
- Fire OS 8 non ha blur dal vivo (RenderEffect da API 31) né AGSL (API 33): vetro simulato con sfondo pre-sfocato in cache più luce in alto, bordo illuminato e riflesso.
- Card a fuoco: ingrandimento ~5%, riflesso e inclinazione che segue il D-pad (verificare la fluidità su 2 GB).
- Font Inter al posto di SF Pro. Nessun suono dell'interfaccia.

## Configurazione e aggiornamenti
- Dal telefono con la pagina QR di ron1n-nuvio (server locale nell'app), aperta sulla rete di casa senza codice: sorgente IPTV, chiave TMDB, squadre.
- Aggiornamenti dalle release GitHub del repository privato.

## Fuori dal perimetro
Registrazioni, VPN, download, Usenet, torrent, Stalker, Multiview, Suggeriti AI, profili multipli, Trakt/Simkl, suoni, temi chiari, tutto ciò che viene da 1r0-iptv.

## Ancora aperto
- Plugin Nuvio (motore QuickJS): decisi, non ancora implementati.
- Aggiornamenti dalle release GitHub: il repository è privato, quindi la TV per scaricarle avrebbe bisogno di un token; da decidere (token in sola lettura dalla pagina del telefono, o release pubblicate altrove).
- mpv come ripiego: per ora il ripiego è passare da soli alla fonte successiva.
- Ricerca vocale: Alexa non usabile. Proposta: pulsante microfono a schermo come in Nuvio (ui/screens/search/SearchScreen.kt, SpeechRecognizer, visibile solo se disponibile) più ricerca dal telefono come riserva.

## Note tecniche: login QR di Nuvio (da ron1n-nuvio)
File: core/auth/AuthManager.kt, core/auth/DeviceSessionRegistration.kt, ui/screens/account/AccountViewModel.kt, data/remote/supabase/SupabaseModels.kt.
1. POST {supabase}/rest/v1/rpc/start_device_login_session con p_device_nonce (24 byte casuali, base64url), p_redirect_base_url, p_device_type = tv, p_device_name. Risposta: device_code, user_code, verification_uri, verification_uri_complete (va nel QR), expires_at, poll_interval_seconds. Se la funzione non esiste, ripiego su start_tv_login_session.
   - Nota dal codice: nella build ufficiale di Nuvio le pagine di approvazione sono `https://nuvio.tv/link` e `https://nuvio.tv/tv-login` (BuildConfig DEVICE_LOGIN_WEB_BASE_URL / TV_LOGIN_WEB_BASE_URL); `{supabase}/link` vale solo per i server personalizzati. ron1n-tv usa i default di Nuvio, sovrascrivibili in local.properties.
2. Polling: POST /rest/v1/rpc/poll_tv_login_session con p_code = device_code e p_device_nonce. Stati: pending, approved, expired, used, cancelled.
3. Su approved: POST /functions/v1/tv-logins-exchange con code e device_nonce -> access_token, refresh_token, expires_in, user.
4. Rinnovo: POST /auth/v1/token?grant_type=refresh_token.
5. Registrazione: RPC register_current_device (con il token) con p_installation_id, p_client_name = Nuvio TV, p_client_version, p_platform = Android TV <versione>, p_device_name; al massimo ogni 15 minuti, forzata dopo il login.
Header: apikey: <anon key>, Authorization: Bearer <token> dove serve.
