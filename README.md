# Ascolta

App Android per ascoltare: **musica** (YouTube Music in una pagina dell'app), **podcast** e **radio**, con un lettore unico.

- **Per te**: quello che stavi ascoltando, la ripresa della musica, le playlist fissate, i brani recenti, le puntate nuove, la coda, le radio preferite
- **Musica**: YouTube Music, con audio in background, salto delle pubblicità (con contatore del tempo risparmiato), scorciatoie a Libreria, Playlist, Brani piaciuti, Cronologia ed Esplora, ricerca nativa anche a voce, notifica e comandi da blocco schermo, cuffie e Bluetooth, testo sincronizzato delle canzoni (LRCLIB). I link `music.youtube.com` si aprono qui dentro; ricerche, brani recenti e fissati restano sul telefono
- **Podcast**: cerca (Apple Podcasts), segui, ascolta, coda («Ascolta dopo»), velocità per ogni podcast, scarica le puntate (anche in automatico col wifi), salta i silenzi
- **Radio**: le più ascoltate in Italia, per regione, ricerca, preferite (radio-browser.info), **sveglia con la radio**
- **Lettore** a schermo intero con orologio, velocità, **timer del sonno**, notifica e tasti sul blocco schermo; per la musica anche mi piace, casuale, ripeti, coda, radio dal brano, condivisione e «fissa in Per te»
- Esporta / importa i tuoi dati; importa ed esporta i podcast in **OPML**
- **Aggiornamenti dall'app**: controllo automatico ogni 12 ore (disattivabile) e «Controlla aggiornamenti» nelle impostazioni; scarica e installa la nuova versione da GitHub, senza passare dal browser
- Tema chiaro, scuro o come il telefono
- **Android Auto**: podcast e radio sullo schermo dell'auto (continua ad ascoltare, coda, podcast seguiti, radio preferite e più ascoltate, ricerca a voce, ripresa dal punto salvato). La musica di YouTube Music resta sul telefono: è una pagina web e in auto non può andare.

I libri ePub con la lettura ad alta voce restano in Web Launcher.

## Costruzione

```
gradle testDebugUnitTest assembleDebug
```

Su GitHub la costruzione parte a ogni modifica; sul ramo `main` crea la release con l'APK.
Per aggiornamenti installabili sopra la versione precedente servono i secret
`ASCOLTA_KEYSTORE_BASE64` e `ASCOLTA_KEYSTORE_PASSWORD` (alias `weblauncher`).

## Limiti

- La musica è la pagina web di YouTube Music: se YouTube la cambia, qualche tasto del lettore (avanti/indietro, mi piace, casuale, ripeti, coda) può smettere di funzionare. Lo stato di mi piace/casuale/ripeti si mostra solo quando la pagina lo espone.
- Il salto delle pubblicità lascia caricare l'annuncio e lo salta (muto, avanti veloce, «Salta»): gli annunci brevi non saltabili restano qualche secondo, muti e accelerati. Il tempo risparmiato è una stima.
- La musica in background dipende da Android: se si ferma con lo schermo spento, va controllato il risparmio batteria.
- La ricerca vocale della musica usa il riconoscimento del telefono; in Android Auto la ricerca a voce cerca tra podcast e radio.

## Android Auto

Collega il telefono all'auto: Ascolta compare tra le app multimediali con podcast e radio.
Se l'APK è stato installato fuori dal Play Store e Ascolta non compare, Android Auto la
nasconde finché non consenti le origini sconosciute: impostazioni di Android Auto →
tocca 10 volte «Versione» in fondo per sbloccare le impostazioni sviluppatore →
menu ⋮ → Impostazioni sviluppatore → attiva «Origini sconosciute», poi ricollega l'auto.

<!-- build di rilascio 1.4.0: secondo tentativo dopo disservizio GitHub -->
