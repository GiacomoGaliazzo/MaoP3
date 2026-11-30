# Verifica di MaoP3 1.1.0

Data: 30 novembre 2026.

| Verifica | Esito |
| --- | --- |
| APK Android API 36 | Compilato, allineato e firma v3 verificata |
| Nome e versione nell'APK | MaoP3, 1.1.0, versionCode 2 |
| Continuità dell'aggiornamento Android | Identificativo invariato; certificato identico alla versione 1.0 |
| Coda Android | 43 controlli superati con JDK 21 |
| Application ID personale | Compilazione aggiuntiva con `it.example.maop3`; componenti correttamente qualificati |
| Modelli e coda Swift | 6 test XCTest superati con Swift 6.2 su Linux |
| Sintassi di tutti i file Swift | Controllo del parser Swift 6.2 superato |
| Progetto Xcode e metadati | Formato OpenStep, schema, plist e cataloghi asset controllati |
| Workflow | YAML controllato; riferimenti alle action ufficiali verificati |
| GitHub CLI | Procedura di accesso annullata; nessun account autenticato nella sessione |

## Controlli ancora da eseguire

La nuova app iOS **non è stata compilata con l'SDK Apple né provata su iPhone** in
questa sessione Linux. I test Swift del core e la verifica di sintassi non
sostituiscono la compilazione Xcode. Dopo il caricamento manuale, avviare i workflow
`simulator` e `unsigned-device`, poi correggere eventuali errori segnalati da Xcode.
Una IPA firmata richiede i propri certificati e un profilo Apple: non è inclusa.

La versione Android originaria 1.0 aveva superato 14 controlli funzionali su
Android 16 emulato, compreso l'audio a schermo spento. Il relativo file storico è
in `android/tests/ULTIMA_VERIFICA_ANDROID.txt`; non viene presentato come un nuovo
collaudo della versione 1.1.0. Per la nuova versione sono state verificate la
compilazione, la firma, l'identificativo personalizzato e la coda. Restano utili
prove su dispositivi fisici per entrambi i sistemi.

## Integrità dell'APK consegnato

- File: `MaoP3_v1.1.0.apk`
- Dimensione: 332413 byte
- SHA-256: `e6e765886a210448834ace158d8fd9e56744262ea90efb44119ca39e0ab92a66`
- SHA-256 certificato Android: `91aee1210cdba32efbd223b5b8a270ecf603b0b3e139a8046955362db72b10a9`

I sorgenti pubblici vengono impacchettati soltanto dai file tracciati da Git.
Chiavi, credenziali locali, directory di compilazione e configurazioni di accesso
non devono comparire nell'archivio.
