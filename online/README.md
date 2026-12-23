# Usare docqa da fuori casa

Il pannello accende database, Ollama e docqa su questo computer e lo rende raggiungibile da internet con
[Tailscale Funnel](https://tailscale.com/docs/features/tailscale-funnel), a un indirizzo fisso in HTTPS.

## La prima volta (Windows)

1. Installa [Tailscale](https://tailscale.com/download) e fai l'accesso.
2. Doppio clic su `online\docqa.cmd`, poi **Accendi**. La prima volta Tailscale apre una pagina per autorizzare
   Funnel: approva e premi di nuovo **Accendi**.
3. Il pannello mostra nome utente e password. Salvali subito: non vengono conservati in chiaro da nessuna parte.
4. Apri l'indirizzo da qualunque dispositivo.

Il primo account registrato diventa quello del proprietario: cambia nome e password ma conserva i suoi PDF.

## Protezioni

- Un solo account: registrazioni chiuse, eventuali altri account sospesi.
- Le credenziali sono generate sul computer e non passano da GitHub. Nel database c'è solo l'impronta (bcrypt).
- Cinque accessi sbagliati bloccano l'indirizzo di provenienza per 15 minuti.
- docqa, database e Ollama ascoltano solo su `127.0.0.1`: dall'esterno si raggiunge solo docqa, attraverso Tailscale.
- **Spegni** chiude per prima cosa l'accesso da internet.

Il computer deve restare acceso. Finché il pannello è aperto e docqa è online, la sospensione automatica è bloccata.

## Se qualcosa non va

- Il messaggio in basso nel pannello dice che cosa manca. I dettagli di docqa sono in `online\.run\app.log`.
- Porta 8080 occupata: docqa è in esecuzione in IntelliJ, fermalo.
- Password persa: **Nuove credenziali**. Quelle vecchie smettono subito di funzionare.
