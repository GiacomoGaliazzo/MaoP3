# Compilare MaoP3 e creare il proprio installer da Windows 11

Versione del progetto: **1.1.0**. Destinazioni: Android 10–16 e iOS/iPadOS **26.0 o successivo**.

## Che cosa si può ottenere

| Percorso | Dove avviene la compilazione | Risultato | Si installa sul telefono? |
| --- | --- | --- | --- |
| Android locale | Il tuo Windows 11 | APK firmato con la tua chiave | Sì |
| Android Actions, `temporary` | GitHub, Linux | APK firmato di prova | Sì; la firma cambia a ogni esecuzione |
| Android Actions, `release` | GitHub, Linux | APK con firma persistente dai tuoi secret | Sì, anche come aggiornamento se la firma coincide |
| iOS Actions, `simulator` | GitHub, Mac con Xcode | ZIP con app per simulatore | No, serve il simulatore su Mac |
| iOS Actions, `unsigned-device` | GitHub, Mac con Xcode | ZIP con app iPhone non firmata | No |
| iOS Actions, `ipa` | GitHub, Mac con Xcode e firma Apple | IPA firmata | Tramite il canale consentito dal profilo Apple |

Windows permette di gestire tutti i sorgenti e avviare tutti i workflow. La parte
iOS viene compilata su macOS: installare Swift su Windows non fornisce gli SDK iOS
e Xcode. Apple indica i requisiti Mac nella [tabella ufficiale Xcode](https://developer.apple.com/xcode/system-requirements/).

La compilazione e l'installazione iniziale possono richiedere Internet. **La
riproduzione degli MP3 locali nell'app avviene offline.**

## A. Preparare Windows 11 per Android

Apri PowerShell. Se usi WinGet, questi comandi installano i componenti:

```powershell
winget install --exact --id Git.Git
winget install --exact --id Python.Python.3.12
winget install --exact --id EclipseAdoptium.Temurin.21.JDK
winget install --exact --id Google.AndroidStudio
```

GitHub CLI è facoltativa e non serve per caricare il progetto dal browser:

```powershell
winget install --exact --id GitHub.cli
```

In alternativa scarica i programmi dai siti ufficiali: [Git](https://git-scm.com/download/win),
[Python](https://www.python.org/downloads/windows/), [Temurin JDK](https://adoptium.net/temurin/releases/?version=21)
e [Android Studio](https://developer.android.com/studio).

Chiudi e riapri PowerShell dopo l'installazione. Controlla:

```powershell
git --version
py -3 --version
java -version
```

Il JDK deve includere il compilatore, non essere soltanto un JRE.

### Installare l'SDK Android

1. Avvia Android Studio e completa la configurazione iniziale.
2. Apri **More Actions → SDK Manager** (oppure **Settings → Android SDK**).
3. In **SDK Platforms** seleziona **Android 16 / API 36**.
4. In **SDK Tools**, abilita **Show Package Details** e installa
   **Android SDK Build-Tools 36.0.0**. Sono utili anche Platform-Tools e
   Android SDK Command-line Tools.
5. Accetta le licenze e attendi il completamento.
6. Annota **Android SDK Location**. Di solito è `%LOCALAPPDATA%\Android\Sdk`.

Il percorso di compilazione fornito usa Python e gli strumenti ufficiali dell'SDK:
non richiede di scaricare Gradle o configurare un progetto nell'editor Android Studio.

## B. Ottenere i sorgenti

Puoi estrarre il pacchetto pubblico oppure clonare il repository:

```powershell
git clone https://github.com/PROPRIETARIO/MaoP3.git
Set-Location .\MaoP3
```

Sostituisci `PROPRIETARIO` con l'account che ospita il repository. Se hai estratto
lo ZIP, entra invece nella cartella che contiene `README.md` e `version.json`.
Per esempio:

```powershell
Set-Location 'C:\Progetti\MaoP3'
$env:ANDROID_SDK_ROOT = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
```

Se l'SDK è in un'altra posizione, assegna a `ANDROID_SDK_ROOT` il percorso indicato
da Android Studio.

## C. Creare un APK personale

Per una copia indipendente da MaoP3 già installato, usa un tuo identificativo:

```powershell
py -3 scripts/test_android.py
py -3 android/build_apk.py --application-id it.mionome.maop3
```

Usa un identificativo univoco, senza spazi, con almeno tre parti. Il file è:

```text
dist/android/MaoP3_v1.1.0.apk
```

La prima compilazione genera una chiave in `android/.private-signing/` e salva lì
le credenziali locali. **Conserva un backup privato dell'intera cartella**: le
compilazioni successive riutilizzano quella firma. `.gitignore` esclude questi file.
Nessuna firma personale è distribuita nei sorgenti pubblici.

Il file JSON accanto all'APK riporta versione, identificativo e SHA-256.

### Aggiornare un'installazione esistente

Servono lo stesso identificativo e la stessa chiave della versione installata,
oltre a un `android_version_code` più alto in `version.json`. Con una chiave diversa
Android rifiuta l'aggiornamento; una copia indipendente con un nuovo application ID
evita di dover rimuovere l'app esistente.

La build ufficiale MaoP3 mantiene `it.paolo.mp3semplice` e la firma di MP3 Semplice
1.0 per preservare i dati. La chiave ufficiale è privata e non è nel repository.

### Installare sul telefono

1. Copia l'APK tramite Drive, USB o un altro mezzo.
2. Sul telefono scaricalo e aprilo.
3. Se richiesto, consenti l'installazione da questa origine e premi **Installa**.
4. Apri MaoP3, premi **Scansiona** e consenti **Musica e audio**.
5. Puoi anche usare **Aggiungi cartella**. Playlist e preferiti si salvano sul telefono.

## D. Android usando solo il browser e GitHub Actions

1. Nel tuo repository apri **Actions → Android APK → Run workflow**.
2. Per una copia personale cambia `application_id`, per esempio `it.mionome.maop3`.
3. Seleziona `temporary` per un APK di prova senza configurare secret.
4. Aspetta il segno verde, apri l'esecuzione e scarica l'artifact.

La chiave temporanea viene eliminata col runner e **cambia a ogni esecuzione**.
Per aggiornamenti ripetuti usa la compilazione locale oppure il modo `release`.
Quest'ultimo richiede, in **Settings → Secrets and variables → Actions**, tre secret:

| Secret | Contenuto |
| --- | --- |
| `MAOP3_ANDROID_KEYSTORE_B64` | File P12 della tua chiave, convertito in Base64 |
| `MAOP3_ANDROID_KEYSTORE_PASSWORD` | Password del P12 |
| `MAOP3_ANDROID_KEY_ALIAS` | Alias presente nel P12 |

Per copiare un file in Base64 negli appunti senza stamparlo nel terminale:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes('C:\MaoP3-private\maop3.p12')) | Set-Clipboard
```

Incolla il risultato nel campo del secret su GitHub, non in un file del repository.

## E. Compilare iOS 26 da Windows senza firma Apple

1. Crea il tuo repository con i sorgenti, oppure fai **Fork** del repository pubblico.
2. Apri **Actions → iOS 26 build → Run workflow**.
3. Scegli `simulator` e premi **Run workflow**.
4. Il runner macOS esegue i test Swift e compila il progetto Xcode.
5. Scarica l'artifact `MaoP3-iOS-simulator`.
6. Per controllare la build per il processore dell'iPhone ripeti con `unsigned-device`.

Questi file sono build di verifica. **Non sono IPA installabili su iPhone** e non
diventano installabili cambiando l'estensione del file.

Gli standard runner GitHub sono attualmente gratuiti per i repository pubblici;
vedi la [documentazione GitHub](https://docs.github.com/en/actions/reference/runners/github-hosted-runners).
I workflow partono soltanto quando vengono avviati manualmente.

## F. Creare una IPA firmata partendo da Windows

Per distribuire a dispositivi registrati o tramite TestFlight occorre l'iscrizione
ad **Apple Developer Program**, con i diritti necessari su certificati, profili e
App Store Connect. La [documentazione Apple](https://developer.apple.com/documentation/xcode/distributing-your-app-for-beta-testing-and-releases)
descrive i canali di distribuzione. Le eventuali quote Apple non sono incluse in GitHub.

### 1. Registrare l'app

In [Apple Developer](https://developer.apple.com/account/) registra un **App ID
esplicito**, ad esempio `it.mionome.maop3`, e annota il **Team ID** di dieci caratteri.
Usa i tuoi dati, non i valori dimostrativi della guida.

### 2. Ottenere certificato e chiave anche senza un Mac locale

Se hai già un P12 valido che include certificato e chiave privata, puoi usarlo.
Altrimenti puoi generare chiave e richiesta CSR in **Git Bash** su Windows
(OpenSSL è incluso in Git for Windows):

```sh
mkdir -p /c/MaoP3-private
cd /c/MaoP3-private
openssl genrsa -aes256 -out maop3-apple.key 2048
openssl req -new -key maop3-apple.key -out maop3-apple.csr
```

Inserisci una password per proteggere la chiave e completa i dati richiesti.
Sul sito Apple Developer vai in **Certificates → + → Apple Distribution**, carica
la CSR e scarica il certificato `.cer`. Non revocare altri certificati per seguire
questa procedura. Converti il certificato e crea il P12:

```sh
openssl x509 -inform DER -in distribution.cer -out distribution.pem
openssl pkcs12 -export -out maop3-apple.p12 -inkey maop3-apple.key -in distribution.pem -name "Apple Distribution"
```

Sostituisci `distribution.cer` con il nome effettivo scaricato. Il secondo comando
chiede la password della chiave e una password per il nuovo P12. Conserva questi
file fuori dalla cartella dei sorgenti pubblici.

### 3. Creare il provisioning profile

In **Profiles → +** sul sito Apple:

- scegli **App Store Connect** per TestFlight/App Store;
- scegli l'App ID esatto e il certificato Apple Distribution appena creato;
- scarica il file `.mobileprovision`.

Il workflow richiede un profilo per l'identificativo esatto, senza wildcard.
Sono supportati anche `release-testing` per un profilo Ad Hoc con dispositivi
registrati e `debugging` per un profilo di sviluppo con certificato Apple Development.
Il profilo deve corrispondere al metodo scelto.

### 4. Aggiungere i secret Apple al proprio repository

In **Settings → Secrets and variables → Actions → New repository secret**:

| Secret | Valore |
| --- | --- |
| `MAOP3_APPLE_CERTIFICATE_B64` | P12 completo, convertito in Base64 |
| `MAOP3_APPLE_CERTIFICATE_PASSWORD` | Password di esportazione del P12 |
| `MAOP3_APPLE_PROFILE_B64` | File `.mobileprovision` convertito in Base64 |

Esempio PowerShell per copiare un valore negli appunti:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes('C:\MaoP3-private\maop3-apple.p12')) | Set-Clipboard
```

Ripeti per il profilo. Non creare file contenenti questi valori nel repository.
Il workflow importa la firma in un portachiavi temporaneo e la rimuove al termine,
secondo il [modello documentato da GitHub](https://docs.github.com/en/actions/how-tos/deploy/deploy-to-third-party-platforms/sign-xcode-applications).

### 5. Generare la IPA

In **Actions → iOS 26 build → Run workflow** imposta:

| Campo | Valore |
| --- | --- |
| `mode` | `ipa` |
| `bundle_id` | Il tuo App ID esplicito |
| `team_id` | Il tuo Team ID Apple |
| `export_method` | `app-store-connect` per il percorso descritto |
| `upload_testflight` | `false` per generare soltanto il file |

Quando il workflow termina con successo, scarica l'artifact. Contiene `MaoP3.ipa`.
La firma e il profilo stabiliscono come può essere distribuito: un IPA esportato
per App Store Connect non si installa aprendolo da Drive.

### 6. Installare tramite TestFlight, gestendo tutto dal browser Windows

1. In [App Store Connect](https://appstoreconnect.apple.com/) crea la scheda dell'app
   con lo stesso Bundle ID; scegli un nome disponibile.
2. In **Users and Access → Integrations** crea una chiave API con ruolo adeguato
   (per esempio App Manager) e scarica il relativo `.p8`.
3. Aggiungi le **Variables** GitHub `APPSTORE_ISSUER_ID` e `APPSTORE_API_KEY_ID`.
4. Aggiungi il **Secret** `APPSTORE_API_PRIVATE_KEY`, con il testo del file `.p8`.
5. Avvia una nuova esecuzione `ipa`, `app-store-connect`, con `upload_testflight = true`.
   Questo selettore autorizza esplicitamente l'upload al tuo account Apple.
6. Aspetta l'elaborazione in App Store Connect. Completa i dati beta e gli eventuali
   adempimenti richiesti da Apple; configura i tester nella sezione TestFlight.
7. Sull'iPhone installa TestFlight, accetta l'invito e installa MaoP3.

Le build TestFlight sono utilizzabili per **un massimo di 90 giorni**; occorre
caricare una nuova build per continuare il test. Vedi [TestFlight overview](https://developer.apple.com/help/app-store-connect/test-a-beta-version/testflight-overview/).
L'installazione iniziale tramite Apple usa Internet; gli MP3 locali vengono poi
riprodotti offline. Per una distribuzione stabile si segue il percorso App Store.

Un Apple Account gratuito con **Personal Team** è un'altra modalità di prova con
Xcode su un Mac e profili che scadono dopo 7 giorni; non è il percorso automatico
Windows/GitHub qui descritto. [Dettagli Apple](https://developer.apple.com/help/account/basics/about-your-developer-account/).

## G. Uso su iPhone

1. Nel menu ⋯ scegli **Importa MP3** per copiare file locali nell'app, oppure
   **Aggiungi cartella** per collegare una cartella scelta in File.
2. Per uso senza connessione scegli **Su questo iPhone** e file già scaricati.
3. Puoi anche copiare MP3 in **File → Su questo iPhone → MaoP3 → MP3**, poi scansionare.
4. Cartelle, playlist, preferiti e controlli di riproduzione funzionano localmente.

iOS non permette a un'app di leggere indiscriminatamente tutte le directory delle
altre applicazioni. I collegamenti alle cartelle vengono conservati tramite i
[segnalibri di accesso documentati da Apple](https://developer.apple.com/documentation/uikit/providing-access-to-directories).
Se un collegamento perde validità, rimuovilo e selezionalo di nuovo.

## H. Aggiornare il progetto

Modifica `version.json`. Incrementa `android_version_code` per Android e il numero
build per ogni nuovo invio iOS. Il workflow iOS usa il numero dell'esecuzione come
build number. Mantieni identificativi e firme compatibili per gli aggiornamenti.
I sorgenti non includono un certificato Apple né la chiave Android ufficiale.

Se un workflow fallisce, apri il primo passaggio rosso e leggi l'errore. Un log con
`CODE_SIGN`, `profile` o `Team` riguarda la firma; un errore Swift riguarda il codice;
un artifact `Unsigned` non è un installer firmato.
