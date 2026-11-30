# MaoP3

Un lettore MP3 locale preferito dai gatti soriani dagli occhi verdi: cartelle, playlist e preferiti.

![Icona MaoP3](assets/MaoP3_Gatto.png)

| Piattaforma | Versione minima | Sorgenti | File di installazione |
| --- | --- | --- | --- |
| Android | Android 10; target Android 16 / API 36 | Java, componenti nativi | APK firmato |
| iPhone / iPad | iOS / iPadOS 26.0 | SwiftUI e AVFoundation | IPA firmata con un profilo Apple compatibile; oppure TestFlight |

L'app non contiene pubblicità, account utente, tracciamento o servizi musicali online.
Android non dichiara il permesso Internet. La versione iOS riproduce URL di file locali
e non usa client di rete. Il selettore File di iOS può mostrare servizi cloud: per
l'uso offline scegliere **Su questo iPhone** e MP3 già scaricati.

## Compilare da Windows 11

Leggere la [guida completa, passo per passo](docs/COMPILARE_DA_WINDOWS_11.md).

- **Android:** JDK 21, Python 3 e Android SDK 36; la compilazione avviene sul PC.
- **iOS:** Windows avvia il workflow GitHub Actions; la compilazione avviene su un Mac
  di GitHub con Xcode 26 o successivo. Windows da solo non include il compilatore e
  l'SDK Apple necessari per produrre l'app iOS.
- `simulator` e `unsigned-device` verificano la compilazione senza certificati Apple,
  ma non producono un installer utilizzabile su iPhone.
- `ipa` richiede certificato, chiave privata e provisioning profile Apple. Un IPA non
  si installa aprendo un collegamento Drive come un APK.

Per caricare i sorgenti dal browser senza autorizzare CLI o collegare questa chat,
seguire [CARICARE_SU_GITHUB_DA_CHROME.md](docs/CARICARE_SU_GITHUB_DA_CHROME.md).

## Android: avvio rapido

Dalla cartella principale del progetto, in PowerShell:

```powershell
$env:ANDROID_SDK_ROOT = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
py -3 scripts/test_android.py
py -3 android/build_apk.py
```

Il risultato è `dist/android/MaoP3_v1.1.0.apk`. La prima compilazione personale crea
la firma in `android/.private-signing/`: conservarla privatamente per gli aggiornamenti.
Non è compresa nei sorgenti pubblici e non viene caricata negli artifact.

Per una copia indipendente da quella ufficiale:

```powershell
py -3 android/build_apk.py --application-id it.mionome.maop3
```

La versione ufficiale mantiene `it.paolo.mp3semplice` per aggiornare MP3 Semplice 1.0
senza cambiare contenitore dei dati. Il nome visibile e il progetto sono MaoP3.
Un aggiornamento compatibile richiede anche la stessa firma della versione installata.

## iOS: avvio rapido da Windows

Dal proprio repository: **Actions → iOS 26 build → Run workflow → simulator**.
Per controllare anche la compilazione per il processore dell'iPhone scegliere
`unsigned-device`. L'artifact indica esplicitamente che non è installabile.

Chi preferisce la CLI sul proprio PC può usare, dopo averla autenticata:

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\build_ios_from_windows.ps1 `
  -Repository TUO_UTENTE/MaoP3 -Mode simulator
```

Questo comando non compila iOS sul PC: invia la richiesta al runner macOS di GitHub.

## Utilizzo

**Android:** premere Scansiona e consentire Musica e audio. Aggiungi cartella permette
di scegliere anche directory non indicizzate. Toccare un MP3 per riprodurlo, la stella
per i preferiti e ⋮ per aggiungerlo a una playlist.

**iOS:** aprire il menu ⋯, scegliere Aggiungi cartella oppure Importa MP3. Gli importati
vengono copiati nella cartella dell'app; i file originali non vengono modificati.
La cartella dell'app è visibile in File → Su questo iPhone → MaoP3 → MP3.
iOS consente l'accesso alle cartelle scelte dall'utente e al contenitore dell'app,
quindi non viene eseguita una scansione indiscriminata della memoria del telefono.

Entrambe le versioni includono ricerca, pausa, precedente/successivo, avanzamento,
casuale, ripetizione e salvataggio locale degli elenchi. La riproduzione usa il
servizio multimediale Android o la sessione audio in background di iOS.

## Struttura

| Percorso | Contenuto |
| --- | --- |
| `android/` | App nativa Android e compilatore APK portabile |
| `ios/MaoP3/` | App nativa iOS e modelli condivisi con i test Swift |
| `ios/MaoP3.xcodeproj/` | Progetto Xcode e schema condiviso |
| `scripts/` | Compilazione, test e configurazione della firma nel runner |
| `.github/workflows/` | Workflow manuali Android e iOS |
| `docs/` | Guide per Windows, pubblicazione e verifica |
| `assets/` | Gatto utilizzato come icona |
| `version.json` | Versione, identificativi e deployment target |

## Verifica

I test eseguibili senza telefono sono:

```powershell
py -3 scripts/test_android.py
```

Su un sistema con Swift installato:

```sh
swift test --package-path ios
```

Lo stato effettivo dei controlli è in [VERIFICA.md](docs/VERIFICA.md).
Il caricamento del codice non equivale alla pubblicazione su App Store o TestFlight:
il workflow di upload Apple è disattivato finché non viene selezionato esplicitamente.
