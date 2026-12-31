# Condizioni d'Uso

Versione 4, 25 novembre 2026

## In breve

- REau è un'app libera, gratuita e indipendente. Non ha alcun legame con Royal Enfield, Google, Waze, Meta né con nessun'altra azienda citata qui. I nomi e i marchi appartengono ai rispettivi proprietari.
- La usi a tuo rischio. L'autore non offre garanzie di alcun tipo e, nella misura massima possibile, non risponde di nulla di ciò che REau causa o non fa: al tuo telefono, al tuo cruscotto, alla tua moto, ai tuoi dati, ai tuoi account o a qualsiasi altra cosa, né di incidenti, lesioni o multe.
- REau può non funzionare. L'immagine può andare in ritardo, bloccarsi, diventare nera, mostrare qualcosa di sbagliato o sparire. Non farci mai affidamento per guidare in sicurezza.
- Non usare il telefono mentre guidi.

## 1. Che cos'è REau

REau porta l'Android Auto del tuo telefono al cruscotto della moto attraverso la rete Wi-Fi del cruscotto. È un progetto indipendente, creato da una persona a cui piacciono le moto e che è appassionata di software libero. Non è realizzato, approvato, sostenuto né supportato da Royal Enfield, Google, Waze né da chiunque produca il cruscotto, il telefono o le app che compaiono sullo schermo.

## 2. Licenza e codice sorgente

REau è software libero, rilasciato con la GNU Affero General Public License, versione 3 (AGPL-3.0). Il testo integrale si trova nel file LICENSE del repository del progetto, e l'app mostra i crediti di ogni progetto aperto che incorpora.

Queste condizioni non tolgono né limitano alcun diritto che l'AGPL-3.0 ti dà: usare, studiare, copiare, modificare e ridistribuire REau, anche a fini commerciali, alle condizioni della licenza. Se qualcosa in queste condizioni è in contrasto con l'AGPL-3.0, prevale l'AGPL-3.0. Il testo inglese della licenza è quello che vale; qualsiasi traduzione è solo un aiuto.

Chiunque riceva REau può richiedere il Codice Sorgente Corrispondente, che si trova nel repository pubblico del progetto.

## 3. Accettazione

Toccando "Ho letto e accetto" dichiari di aver letto e compreso queste condizioni e di accettarle. Se non le accetti, non usare REau. Se le condizioni cambiano, l'app mostra la nuova versione e chiede di nuovo l'accettazione.

## 4. Sicurezza alla guida

- Non usare il telefono, né modificare le impostazioni di REau, mentre la moto è in movimento. Fermati in un luogo sicuro.
- Il cruscotto mostra ciò che invia Android Auto, con alcuni secondi di ritardo. L'immagine può bloccarsi, spegnersi o mostrare un'indicazione sbagliata (una svolta già passata, una velocità o un avviso errati). REau non sostituisce la tua attenzione né il tuo giudizio.
- Chi guida è l'unico responsabile di come guida e di ciò che fa con le informazioni del cruscotto.
- Il joystick del manubrio può rispondere, rifiutare e terminare le chiamate, e controllare Android Auto. Un comando può non funzionare o arrivare in ritardo. Non farci affidamento in una situazione di rischio.

## 5. Come funziona REau e che cosa comporta

REau usa funzioni che non sono nate per questo scopo e che nessuno supporta:

- Si presenta ad Android Auto come l'unità principale di un'auto, usando il server dell'unità principale della modalità sviluppatore di Android Auto e credenziali di riferimento di terzi. Può smettere di funzionare in qualsiasi momento, dopo un aggiornamento di Android Auto, di Google Play Services o del telefono, e può essere contrario ai termini d'uso di terzi.
- Dialoga con il cruscotto tramite un protocollo ricostruito da progetti aperti della comunità e da prove di compatibilità. La compatibilità è stata verificata con il Tripper Dash. Su un altro cruscotto o firmware non è garantito nulla.
- Usa la rete Wi-Fi del cruscotto, il microfono (per Gemini, che è attivo di default), i dati delle chiamate e la posizione (anch'essa attiva di default), ciascuno solo dopo che ne concedi l'autorizzazione.

Per questo, usare REau può, tra l'altro: scaricare la batteria e scaldare il telefono; cambiare la rete Wi-Fi a cui il telefono è collegato; interferire con altre app; far comportare il cruscotto in modo imprevisto, farlo bloccare, mostrare informazioni sbagliate o non mostrare nulla; incidere sulla garanzia o sull'assistenza del telefono, del cruscotto o della moto; e indurre aziende terze a limitare o sospendere account, app o servizi. Questi rischi te li assumi tu.

## 6. I tuoi dati

REau non ha account, pubblicità né raccolta di dati, e non invia nulla al suo autore; ciò che va su internet (il meteo e il controllo della versione, qui sotto) va a terzi, non all'autore. La schermata "REau e i tuoi dati" mostra che cosa resta sul telefono e che cosa ne esce, e perché. In breve:

- Di default REau invia al cruscotto, tramite il Wi-Fi del cruscotto, l'immagine, il brano in riproduzione (con la copertina dell'album), chi sta chiamando e la batteria, il GPS e il segnale del telefono; ciascuna di queste cose si può disattivare nelle impostazioni.
- Il registro diagnostico è attivo di default, resta solo sul telefono e si cancella da solo dopo il numero di giorni che scegli (30 di default; "Mai" è una delle opzioni); puoi disattivarlo. Le registrazioni del video e delle sessioni sono facoltative: di default sono disattivate nell'app che installi per guidare e attive nella versione di prova, restano solo sul telefono e vengono cancellate con le stesse regole del registro (i giorni che scegli e un limite di dimensione). Contengono ciò che mostra il cruscotto (la mappa, il percorso e le tue posizioni) e i messaggi di Android Auto, quindi condividile solo sapendolo.
- Il meteo sul cruscotto e l'anello informazioni sono attivi di default; ciascuno ha un interruttore e, con la posizione consentita, il meteo sul cruscotto, che usa anche l'anello, interroga internet con la tua posizione arrotondata.
- Una volta al giorno, con internet, REau chiede a GitHub (dove è pubblicato il progetto) se c'è una nuova versione; il pulsante "Controlla ora" fa la stessa richiesta quando lo tocchi. La richiesta contiene solo la versione di REau (nello User-Agent) e nessun tuo dato, senza account, senza posizione e senza identificativo, e la risposta dice soltanto qual è l'ultima versione; non viene scaricato né installato nulla. GitHub, come qualsiasi sito, vede l'indirizzo IP del telefono. Per disattivare il controllo giornaliero, disattiva "Avvisa quando c'è un aggiornamento" in Impostazioni, Aggiornamenti.
- La registrazione dei tragitti è facoltativa: in una nuova installazione è attiva; dopo un aggiornamento REau registra solo se dici di sì o se la attivi; puoi disattivarla quando vuoi. Quando è attiva, REau salva sul telefono, con il GPS, dove vai, gli orari e la velocità; nulla di tutto ciò va all'autore o su internet, ed esce dal telefono solo se condividi o salvi un tragitto. L'eccezione è “Dove ho parcheggiato”: toccandolo, l'ultimo punto registrato con il cruscotto o il Pod collegato, o segnato da te nella schermata iniziale, va all'app di mappe del telefono, che segue le proprie regole. Un file condiviso può rivelare dove abiti, lavori o ti sei fermato, anche con la partenza e l'arrivo nascosti, e a che velocità andavi: controlla prima di inviarlo.
- "Attiva il server di rete" è facoltativo e di default è spento. Quando è acceso, mostra il tuo Android Auto ad altri dispositivi della stessa rete, protetto da un PIN ma senza cifratura. Non attivarlo sulla rete di sconosciuti.
- Ciò che Android Auto, Waze, Google Maps, Gemini e altre app fanno con i tuoi dati segue i termini e le politiche di ciascuna, fuori dalla portata di REau.

## 7. Nessuna garanzia

Il seguente passaggio è la sezione 15 dell'AGPL-3.0, parola per parola, e fa parte di queste condizioni:

> THERE IS NO WARRANTY FOR THE PROGRAM, TO THE EXTENT PERMITTED BY APPLICABLE LAW. EXCEPT WHEN OTHERWISE STATED IN WRITING THE COPYRIGHT HOLDERS AND/OR OTHER PARTIES PROVIDE THE PROGRAM "AS IS" WITHOUT WARRANTY OF ANY KIND, EITHER EXPRESSED OR IMPLIED, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE. THE ENTIRE RISK AS TO THE QUALITY AND PERFORMANCE OF THE PROGRAM IS WITH YOU. SHOULD THE PROGRAM PROVE DEFECTIVE, YOU ASSUME THE COST OF ALL NECESSARY SERVICING, REPAIR OR CORRECTION.

In parole semplici: non c'è alcuna garanzia sul programma. Viene offerto "così com'è", senza garanzie di alcun tipo, nemmeno che sia adatto a uno scopo particolare. Tutto il rischio relativo alla qualità e al funzionamento è tuo. Se il programma si rivela difettoso, il costo di qualsiasi riparazione è tuo.

## 8. Limitazione di responsabilità

Il seguente passaggio è la sezione 16 dell'AGPL-3.0, parola per parola, e fa parte di queste condizioni:

> IN NO EVENT UNLESS REQUIRED BY APPLICABLE LAW OR AGREED TO IN WRITING WILL ANY COPYRIGHT HOLDER, OR ANY OTHER PARTY WHO MODIFIES AND/OR CONVEYS THE PROGRAM AS PERMITTED ABOVE, BE LIABLE TO YOU FOR DAMAGES, INCLUDING ANY GENERAL, SPECIAL, INCIDENTAL OR CONSEQUENTIAL DAMAGES ARISING OUT OF THE USE OR INABILITY TO USE THE PROGRAM (INCLUDING BUT NOT LIMITED TO LOSS OF DATA OR DATA BEING RENDERED INACCURATE OR LOSSES SUSTAINED BY YOU OR THIRD PARTIES OR A FAILURE OF THE PROGRAM TO OPERATE WITH ANY OTHER PROGRAMS), EVEN IF SUCH HOLDER OR OTHER PARTY HAS BEEN ADVISED OF THE POSSIBILITY OF SUCH DAMAGES.

In parole semplici: nessun autore, titolare di diritti o persona che modifica o distribuisce REau è responsabile verso di te di danni, siano essi generali, speciali, incidentali o consequenziali, derivanti dall'uso o dall'impossibilità di usare il programma. Ciò include la perdita di dati, dati che diventano errati, perdite tue o di terzi e il mancato funzionamento del programma con altri programmi, anche se la possibilità di tali danni era stata comunicata.

In aggiunta, e nella misura massima possibile, l'autore non risponde nemmeno di danni al telefono, al cruscotto, alla moto, agli accessori o a qualsiasi altra apparecchiatura, della perdita di garanzia, di azioni di terzi sui tuoi account o sulle tue app, di incidenti, lesioni, morti, multe o altre conseguenze dell'uso di REau, né di qualsiasi altra cosa ad esso collegata.

## 9. Versioni modificate

Chi modifica e distribuisce REau è responsabile della propria versione e deve chiarire che è modificata, come richiede l'AGPL-3.0. L'autore di questo progetto non è responsabile delle versioni altrui, né dei programmi che si spacciano per esso.

## 10. Modifiche e contatti

Queste condizioni possono cambiare. La versione è in alto, e l'app chiede di nuovo l'accettazione quando cambia. Domande e problemi si possono portare al repository pubblico del progetto.

## 11. Se una parte non regge

Se una parte di queste condizioni non può reggere, il resto resta valido.
