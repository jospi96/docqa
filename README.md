# docqa

[![CI](https://github.com/jospi96/docqa/actions/workflows/ci.yml/badge.svg)](https://github.com/jospi96/docqa/actions/workflows/ci.yml)

Assistente per studiare dai propri PDF che gira **interamente in locale**: risponde alle domande citando la pagina,
interroga lo studente e ne valuta le risposte, collega i concetti di documenti diversi e disegna mappe concettuali.
Nessun documento lascia il computer: i modelli linguistici sono eseguiti da [Ollama](https://ollama.com).

![Rete dei concetti estratti da tre PDF](docs/screenshots/schema.png)

*Le schermate mostrano dati di esempio.*

## Che cosa fa

- **I miei PDF**: archivio personale, con lo stato di avanzamento dello studio di ogni documento.
- **Chiedi**: domande su un PDF o su tutti insieme. La risposta usa solo i passaggi trovati e li mostra accanto.
- **Interrogami**: genera domande dai passaggi ripassati meno, valuta la risposta e rimanda alla pagina da rileggere.
- **Schema neurale**: rete dei concetti estratti dai documenti (un *knowledge graph*). Lo stesso concetto trovato in
  due PDF diventa un nodo solo, che li collega.
- **Mappe**: mappe concettuali da un documento o da un argomento, salvate ed esportabili come immagine.
- **Account**: ogni utente vede solo i propri dati.

| Chiedi | Interrogami |
| --- | --- |
| ![Risposta con i passaggi usati](docs/screenshots/chiedi.png) | ![Domanda, valutazione e pagina da rileggere](docs/screenshots/interrogami.png) |

| Mappe concettuali | Archivio |
| --- | --- |
| ![Mappa sulla fotosintesi](docs/screenshots/mappa.png) | ![Archivio dei PDF](docs/screenshots/archivio.png) |

## Come funziona

```mermaid
flowchart LR
  PDF -->|PDFBox| Blocchi[Blocchi di testo]
  Blocchi -->|bge-m3| Vettori[(PostgreSQL + pgvector)]
  Blocchi -->|qwen2.5:3b| Fatti[Fatti: soggetto, verbo, oggetto]
  Fatti -->|verificati sul testo| Concetti[(Concetti e relazioni)]
  Domanda -->|bge-m3| Ricerca[Ricerca per somiglianza]
  Vettori --> Ricerca -->|passaggi| Modello[qwen2.5:3b] --> Risposta[Risposta con le fonti]
  Concetti --> Schema[Schema neurale]
  Concetti --> Mappe[Mappe concettuali]
```

1. Il testo del PDF viene diviso in blocchi da 800 caratteri, con 100 di sovrapposizione, conservando la pagina.
2. Un processo in background calcola gli embedding e poi estrae concetti e relazioni. L'avanzamento è nel database:
   dopo un riavvio riprende da dove era arrivato, e se Ollama è spento aspetta.
3. Le domande cercano i blocchi più vicini per distanza coseno e il modello risponde solo in base a quelli (RAG).

### Scelte tecniche

- **Fatti verificati invece di mappe generate**: chiedere una mappa intera a un modello da 3 miliardi di parametri dava
  risultati confusi. Ora il modello estrae un fatto alla volta ("ATP, diventa, ADP"), si tengono solo i concetti
  presenti nel passaggio e le mappe le compone il programma: sono immediate e non inventano concetti.
- **Ricerca esatta invece di un indice HNSW**: l'indice è approssimato e applica i filtri dopo la ricerca, quindi con
  molti documenti può restituire pochi risultati. Con qualche migliaio di blocchi la ricerca esatta è già veloce.
- **Risposte in JSON con schema**: domande, valutazioni e concetti sono vincolati a uno schema; se il modello produce
  comunque un risultato inutilizzabile si riprova una volta.
- **Sessione con cookie e protezione CSRF** (Spring Security): frontend e API hanno la stessa origine.
- **Frontend senza framework**: HTML, CSS e JavaScript serviti dal backend, senza passaggi di compilazione.

## Tecnologie

Java 21, Spring Boot 4.2, Spring Security, JdbcTemplate, Flyway, PostgreSQL 17 con pgvector, PDFBox, Ollama
(`qwen2.5:3b` e `bge-m3`), Cytoscape.js, Docker Compose, GitHub Actions.

## Avvio in locale

Servono Java 21, Maven, Docker e Ollama. Su Windows `scripts/setup-windows.ps1` installa tutto tranne Maven, che è già
incluso in IntelliJ IDEA.

```bash
ollama pull qwen2.5:3b
ollama pull bge-m3
docker compose up -d
mvn -f backend/pom.xml spring-boot:run
```

Poi apri <http://localhost:8080> e crea un account. In IntelliJ basta aprire `backend/pom.xml` ed eseguire
`DocqaApplication`.

I parametri (modelli, dimensione dei blocchi, registrazioni aperte) sono in
`backend/src/main/resources/application.yml`.

## Usarlo da fuori casa

Un pannello per Windows accende e spegne tutto e rende il server raggiungibile da internet, con un solo account: vedi [online/README.md](online/README.md).

## Test

```bash
mvn -f backend/pom.xml verify   # test unitari
scripts/smoke-test.sh           # con l'applicazione avviata e Ollama spento
```

La CI esegue entrambi a ogni push, con un database PostgreSQL vero.

`quality/evaluate.py` misura invece la qualità con i modelli veri, su due PDF di prova: domande con risposta nota,
domande a cui i documenti non rispondono, giudizi su risposte giuste e assurde, concetti e mappe. Si avvia dalla
scheda Actions, con *Qualità con i modelli veri*.

## Limiti attuali

- I PDF scansionati, senza testo, non vengono letti: manca l'OCR.
- Senza una GPU lo studio di un libro intero può richiedere ore, ma si può già fare domande appena è indicizzato.
- La qualità di concetti e valutazioni dipende dal modello: con 3 miliardi di parametri gli errori capitano.
- Il server è raggiungibile solo quando il computer che lo ospita è acceso.

## Prossimi passi

- [ ] Ripetizione a voce con trascrizione locale e commento del tutor
- [ ] Riassunto per capitoli
