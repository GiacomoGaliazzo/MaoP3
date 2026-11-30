# Caricare MaoP3 su GitHub da Chrome

Questo percorso usa la sessione GitHub già aperta nel tuo browser. Non richiede
GitHub CLI, token da incollare nella chat o un collegamento dell'account alla chat.

## 1. Estrarre il pacchetto pubblico

1. Scarica `MaoP3_Sorgenti_Pubblici_v1.1.0.zip`.
2. In Esplora file fai clic destro → **Estrai tutto**.
3. Apri la cartella `MaoP3` estratta. Al suo interno devono esserci `README.md`,
   `version.json`, `.github`, `android`, `ios`, `scripts`, `docs` e `assets`.

Il pacchetto pubblico non include chiavi di firma, password, certificati Apple o
credenziali GitHub. Non utilizzare vecchi pacchetti privati contenenti la firma originale.
Per il caricamento usa un'estrazione nuova dello ZIP pubblico. Una cartella dove hai
già compilato Android può contenere chiavi locali: non trascinare quella cartella
di lavoro o i suoi backup nella pagina web.

## 2. Creare il repository pubblico

1. Nel Chrome già collegato apri <https://github.com/new>.
2. In **Owner** scegli il tuo account.
3. In **Repository name** scrivi `MaoP3`.
4. Seleziona **Public**.
5. Non aggiungere automaticamente README o `.gitignore`: sono già nel pacchetto.
6. Premi **Create repository**.

Se hai già creato un repository con quel nome, aprilo e usa il passaggio successivo;
non cancellare un repository esistente per seguire questa guida.

## 3. Caricare il contenuto

1. Nella pagina vuota premi **uploading an existing file**, oppure
   **Add file → Upload files**.
2. Torna in Esplora file, **entra nella cartella MaoP3** e seleziona il suo contenuto.
3. Trascina il contenuto nella pagina GitHub. Trascina i file e le sottocartelle
   interne, non la cartella esterna `MaoP3` e non il solo file ZIP.
4. Aspetta il completamento del caricamento.
5. Scrivi `Importazione MaoP3 Android e iOS` come messaggio.
6. Premi **Commit changes** sul ramo principale `main`.

Controlla che `README.md` e le cartelle `android` e `ios` siano direttamente nella
pagina principale. I file dei workflow devono trovarsi esattamente in:

```text
.github/workflows/android.yml
.github/workflows/ios.yml
```

Se tutto è finito dentro una sottocartella `MaoP3/MaoP3`, i workflow non appariranno
in Actions: carica il contenuto della cartella interna nella radice del repository.

## 4. Avviare una prima verifica

1. Apri **Actions**.
2. Se GitHub chiede di abilitare i workflow del repository, abilitali.
3. Seleziona **Android APK → Run workflow** per ottenere un APK di prova.
4. Seleziona **iOS 26 build → Run workflow → simulator** per compilare iOS senza
   certificati Apple. `unsigned-device` verifica la build per iPhone, senza firma.
5. Al termine apri l'esecuzione e scarica il relativo **Artifact**.

Il significato degli artifact e la procedura per una IPA firmata sono nella
[guida Windows 11](COMPILARE_DA_WINDOWS_11.md).

## 5. Lasciare il PC

Il repository resta sul tuo account GitHub. Le compilazioni già avviate continuano
sui runner di GitHub anche se chiudi Chrome o spegni il PC.

Su un PC condiviso, usa il menu del profilo GitHub → **Sign out** prima di lasciarlo.
Disconnettere soltanto il desktop non equivale necessariamente a uscire da GitHub.
Questo percorso non crea una nuova autorizzazione GitHub CLI o della chat da revocare.

Documentazione ufficiale: [creare un repository](https://docs.github.com/en/repositories/creating-and-managing-repositories/creating-a-new-repository)
e [aggiungere file](https://docs.github.com/en/repositories/working-with-files/managing-files/adding-a-file-to-a-repository).
