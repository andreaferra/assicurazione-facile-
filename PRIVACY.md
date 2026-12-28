# Informativa sulla privacy

Assicurazione Facile è un'app Android personale e senza scopo commerciale, usata dal suo autore per gestire le proprie
polizze auto. Non ha un server: i dati passano solo tra il telefono e i servizi Google dell'utente.

## Dati di Google usati dall'app

- **Gmail, in sola lettura** (`gmail.readonly`): cerca le mail che corrispondono ai filtri scelti dall'utente, ne legge
  il testo e scarica gli allegati. Non invia, modifica o cancella mail.
- **Google Drive**: copia gli allegati nella cartella scelta dall'utente. Di base (`drive.file`) vede solo i file creati
  dall'app. Se l'utente indica una cartella già esistente serve l'accesso a Drive (`drive`), usato solo per trovare
  quella cartella e per copiarci o spostarci i documenti dell'app.

## Posizione

L'app chiede la posizione solo quando l'utente tocca "Trova la mia posizione", mai in background. Per ricavare
l'indirizzo le coordinate passano al servizio di geocodifica di Android, di norma fornito da Google. La posizione parte
solo se l'utente sceglie di inviarla o la inserisce nella denuncia. Il 112 e l'app 112 Where ARE U non la ricevono da
questa app: Where ARE U usa la propria.

## Dove restano i dati

Dati di polizza, documenti, comunicazioni e foto restano nella memoria privata dell'app sul telefono e, per i documenti,
nel Drive dell'utente. Non vengono inviati all'autore, venduti, usati per pubblicità o per addestrare modelli di
intelligenza artificiale, né condivisi con terzi. Una denuncia di sinistro parte solo se l'utente la invia dalla propria
app di posta. L'uso dei dati ricevuti dalle API Google rispetta la
[Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy), compresi i
requisiti di uso limitato.

"Cerca aggiornamenti" chiede a GitHub l'elenco delle versioni, senza inviare dati di polizza o di Google.

## Cancellazione e revoca

Disinstallando l'app si cancellano i dati sul telefono. I file copiati su Drive si eliminano da Drive. L'accesso a
Google si revoca da [myaccount.google.com/connections](https://myaccount.google.com/connections).

## Contatti

Per domande: [segnalazioni del progetto](https://github.com/andreaferra/assicurazione-facile-/issues).
