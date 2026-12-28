# Assicurazione Facile

App Android (Kotlin) che tiene i dati delle polizze, copia su Drive gli allegati delle mail della compagnia,
legge le comunicazioni e manda un avviso. Non passa da nessun server: parla solo con le API Google.

[Informativa sulla privacy](PRIVACY.md)

## Compilazione

A ogni push su `main` GitHub Actions esegue i test di logica, i test su un Android emulato e compila l'APK.
Se tutto passa, l'APK della versione in `app/build.gradle.kts` viene pubblicato nelle Releases.
In locale: `./gradlew testDebugUnitTest assembleDebug`.

Per pubblicare un aggiornamento aumenta `versionCode` e `versionName` in `app/build.gradle.kts` e fai push su `main`.
Nell'app "Cerca aggiornamenti" propone l'ultima release.

Gli APK pubblicati sono firmati con una chiave stabile, che non sta nel repo. La pipeline prepara una bozza privata
della release: l'APK va scaricato, firmato con `apksigner` e caricato come `firmato.apk` sul branch temporaneo
`apk-firmato`, creato da `main`. `pubblica.yml` controlla firma e contenuto, lo pubblica e cancella il branch. Se la chiave è nei secret di GitHub Actions
(`KEYSTORE_BASE64` e `KEYSTORE_PASSWORD`) firma e pubblicazione sono automatiche.
Conserva una copia della chiave: se si perde, non si può più aggiornare l'app già installata.

## Configurazione Google (una volta sola)

1. Su https://console.cloud.google.com crea un progetto.
2. In "API e servizi > Libreria" abilita **Gmail API** e **Google Drive API**.
3. Configura la schermata di consenso OAuth: tipo **Esterno**, e aggiungi il tuo indirizzo Gmail agli utenti di test.
4. Aggiungi gli ambiti `gmail.readonly` e `drive.file`.
5. Apri il progetto in Android Studio e, nel terminale, ricava lo SHA-1 della chiave di debug:
   `./gradlew signingReport` (Windows: `gradlew.bat signingReport`)
6. In "Credenziali > Crea credenziali > ID client OAuth" scegli **Android** e inserisci:
   - nome pacchetto: `it.andrea.polizzalinear`
   - per gli APK delle Releases: `2F:6A:57:69:81:D4:28:76:99:AC:9C:54:42:0F:4A:06:DB:BB:1A:E9`
   - per le prove da Android Studio: un secondo client con lo SHA-1 del punto 5

Non c'è nessuna chiave da copiare nel codice: Google riconosce l'app da pacchetto + SHA-1.
Se compili su un altro PC lo SHA-1 cambia e va aggiunto un altro client.

## Uso

1. Collega il telefono, premi Run e apri la polizza "Auto": completa i dati e controlla il filtro.
2. Premi "Controlla ora" e concedi entrambi i permessi. Google avvisa che l'app non è verificata: è normale, è la tua.
3. Attiva il controllo automatico (ogni 6 ore; Android può ritardarlo per risparmiare batteria).

## Come cerca

- **Documenti**: mittente + oggetto + allegato, senza limiti di data. Con la spunta "Solo mail che citano numero
  polizza o targa" aggiunge anche quei valori: serve se hai più polizze con la stessa compagnia.
- **Comunicazioni**: tutte le mail del mittente degli ultimi 30 giorni, qualunque sia l'oggetto. Le parole in
  "Avvisami solo se la mail contiene" riducono gli avvisi; una mail con nuovi allegati copiati avvisa sempre.
- L'indirizzo del mittente viene ricontrollato dall'app, perché la ricerca di Gmail è meno precisa.
- "In evidenza" sceglie le frasi con date, importi e parole come scadenza o rinnovo. È una regola semplice:
  per decisioni importanti leggi il testo completo.

## Sinistro

- Al controllo l'app scarica anche una copia dei documenti sul telefono, leggibile senza rete, e cerca nei PDF
  numero polizza, targa, veicolo, intestatario, codice fiscale, date e premio.
- I valori letti sono proposte: apri la polizza, tocca "Inserisci nei campi", controlla e salva. Se il PDF è una
  scansione, è protetto da password o contiene valori ambigui, il campo resta da compilare a mano.
- Quando arriva un certificato più recente della stessa polizza (stesso numero), scadenza, decorrenza e premio si
  aggiornano da soli e l'app avvisa. La scadenza è la fine del periodo pagato indicato nel certificato.
- "Sinistro" raccoglie numeri da chiamare, dati, documenti, scheda dell'incidente e foto, e prepara l'email di
  denuncia. L'invio lo fai tu dalla tua app di posta.
- I contatti Linear vengono dal set informativo auto 06/2026 di linear.it: verificali sulla tua polizza,
  si modificano nella scheda.
- L'email avvisa la compagnia, ma la richiesta formale di risarcimento diretto va fatta con raccomandata A/R o PEC.

## Widget di emergenza

Il widget per la schermata Home apre [112 Where ARE U](https://where.areu.lombardia.it), l'app ufficiale di AREU che
chiama il 112 inviando la posizione, oppure prepara la chiamata diretta al 112. Se Where ARE U non è installata apre la
sua pagina sul Play Store. La chiamata si avvia sempre nell'app aperta. Il widget non mostra dati e funziona anche con
il blocco attivo. Questa app non è collegata ad AREU.

Nella schermata Sinistro "Dove sono" mostra indirizzo e coordinate da leggere all'operatore, da inviare a qualcuno o da
inserire nella denuncia. L'app non può allegare la posizione alla telefonata al 112.

## Protezione

"Chiedi impronta o PIN all'apertura" blocca tutte le schermate, anche quelle aperte dalle notifiche. Il blocco torna
dopo un minuto fuori dall'app. Si usa l'identificazione del telefono: l'app non vede né impronta né PIN.

## Da sapere

- Con la schermata di consenso in stato "Test", l'autorizzazione scade dopo 7 giorni e l'app te la richiede.
  Per evitarlo passa lo stato a "In produzione"; per uso personale resta l'avviso di app non verificata.
- `gmail.readonly` permette di leggere tutta la posta: Gmail non offre un permesso più stretto per gli allegati.
  L'app usa solo le mail che corrispondono ai filtri.
- La cartella Drive si sceglie nella scheda di ogni polizza: incolla il link della cartella oppure scrivi un percorso,
  per esempio `Documenti/Assicurazioni/Auto`. Se la cambi, si spostano anche i documenti già copiati.
- Con un percorso l'app usa `drive.file`, cioè vede solo file e cartelle creati da lei. Con un link, o con la spunta
  "Usa le cartelle che ho già su Drive", serve invece l'ambito `drive`, che dà accesso a tutto il Drive.
  Se poi torni a un percorso, revoca l'accesso da myaccount.google.com e autorizza di nuovo.
- Un file cestinato non viene ricopiato; se svuoti il cestino, al controllo successivo torna.
- I documenti dietro un link all'area personale non vengono scaricati.
- Dati, documenti, foto e comunicazioni (le ultime 100) restano sul telefono, esclusi dal backup: disinstallando l'app si perdono.
