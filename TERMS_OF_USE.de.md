# Nutzungsbedingungen

Version 4, 25. November 2026

## Kurz gesagt

- REau ist eine freie, unabhängige App. Sie hat keine Verbindung zu Royal Enfield, Google, Waze, Meta oder einem anderen hier genannten Unternehmen. Die Namen und Marken gehören ihren Inhabern.
- Du nutzt sie auf eigenes Risiko. Der Autor gibt keinerlei Garantie und ist, soweit irgend möglich, für nichts verantwortlich, was REau verursacht oder unterlässt: weder für dein Handy, dein Dashboard, dein Motorrad, deine Daten, deine Konten oder irgendetwas anderes noch für Unfälle, Verletzungen oder Bußgelder.
- REau kann ausfallen. Das Bild kann verzögert sein, einfrieren, schwarz werden, etwas Falsches zeigen oder verschwinden. Verlasse dich nie darauf, um sicher zu fahren.
- Bediene das Handy nicht während der Fahrt.

## 1. Was REau ist

REau bringt das Android Auto deines Handys über das WLAN des Dashboards auf das Dashboard des Motorrads. Es ist ein unabhängiges Projekt, geschaffen von jemandem, der Motorräder mag und ein Fan freier Software ist. Es wird nicht von Royal Enfield, Google, Waze oder irgendjemandem hergestellt, genehmigt, unterstützt oder betreut, der das Dashboard, das Handy oder die auf dem Bildschirm erscheinenden Apps herstellt.

## 2. Lizenz und Quellcode

REau ist freie Software unter der GNU Affero General Public License, Version 3 (AGPL-3.0). Der vollständige Text steht in der Datei LICENSE im Repository des Projekts, und die App zeigt die Danksagungen jedes offenen Projekts, das sie einbindet.

Diese Bedingungen nehmen dir kein Recht, das dir die AGPL-3.0 gibt, und schränken es nicht ein: REau zu nutzen, zu studieren, zu kopieren, zu verändern und weiterzugeben, auch zu kommerziellen Zwecken, unter den Bedingungen der Lizenz. Steht etwas in diesen Bedingungen im Widerspruch zur AGPL-3.0, hat die AGPL-3.0 Vorrang. Maßgeblich ist der englische Text der Lizenz; jede Übersetzung ist nur eine Hilfe.

Wer REau erhält, kann den zugehörigen Quellcode („Corresponding Source“) anfordern, der im öffentlichen Repository des Projekts liegt.

## 3. Zustimmung

Mit dem Tippen auf "Gelesen und akzeptiert" erklärst du, diese Bedingungen gelesen und verstanden zu haben und sie anzunehmen. Wenn du sie nicht annimmst, nutze REau nicht. Ändern sich die Bedingungen, zeigt die App die neue Version und bittet erneut um Zustimmung.

## 4. Sicherheit beim Fahren

- Nutze das Handy nicht und ändere die Einstellungen von REau nicht, während das Motorrad in Bewegung ist. Halte an einem sicheren Ort an.
- Das Dashboard zeigt, was Android Auto sendet, einige Sekunden verspätet. Das Bild kann einfrieren, dunkel werden oder eine falsche Anweisung zeigen (eine schon vorbeigefahrene Abbiegung, eine falsche Geschwindigkeit oder eine falsche Warnung). REau ersetzt weder deine Aufmerksamkeit noch dein Urteilsvermögen.
- Allein der Fahrer ist dafür verantwortlich, wie er fährt und was er mit den Informationen auf dem Dashboard macht.
- Der Lenker-Joystick kann Anrufe annehmen, ablehnen und beenden sowie Android Auto steuern. Ein Befehl kann ausfallen oder verspätet ankommen. Verlasse dich in einer riskanten Situation nicht darauf.

## 5. Wie REau funktioniert und was das bedeutet

REau nutzt Funktionen, die nicht für diesen Zweck gemacht wurden und die niemand unterstützt:

- Es gibt sich gegenüber Android Auto als Head Unit eines Autos aus und nutzt dafür den Head-Unit-Server des Entwicklermodus von Android Auto und Referenz-Zugangsdaten Dritter. Das kann jederzeit aufhören zu funktionieren, nach einem Update von Android Auto, den Google Play-Diensten oder dem Handy, und kann gegen die Nutzungsbedingungen Dritter verstoßen.
- Es spricht mit dem Dashboard über ein Protokoll, das offene Community-Projekte und Kompatibilitätstests rekonstruiert haben. Die Kompatibilität wurde mit dem Tripper Dash geprüft. Bei einem anderen Dashboard oder einer anderen Firmware ist nichts garantiert.
- Es nutzt das WLAN des Dashboards, das Mikrofon (für Gemini, das standardmäßig an ist), Anrufdaten und den Standort (ebenfalls standardmäßig an), jeweils erst, nachdem du die Berechtigung erteilt hast.

Deshalb kann die Nutzung von REau unter anderem: den Akku entladen und das Handy erhitzen; das WLAN wechseln, mit dem das Handy verbunden ist; andere Apps stören; das Dashboard unerwartet reagieren, einfrieren, falsche Informationen oder gar nichts anzeigen lassen; die Garantie oder den Support von Handy, Dashboard oder Motorrad beeinträchtigen; und Drittunternehmen dazu bringen, Konten, Apps oder Dienste einzuschränken oder zu sperren. Diese Risiken trägst du.

## 6. Deine Daten

REau hat kein Konto, keine Werbung und keine Datenerhebung und sendet nichts an seinen Autor; was ins Internet geht (das Wetter und die Versionsprüfung, siehe unten), geht an Dritte, nicht an den Autor. Der Bildschirm "REau und deine Daten" zeigt, was auf dem Handy bleibt und was es verlässt, und warum. Kurz gesagt:

- Standardmäßig sendet REau dem Dashboard über dessen WLAN das Bild, den laufenden Song (mit seinem Albumcover), wer anruft sowie Akku, GPS und Netzempfang des Handys; jedes davon lässt sich in den Einstellungen ausschalten.
- Das Diagnoseprotokoll ist standardmäßig an, bleibt nur auf dem Handy und löscht sich nach der von dir gewählten Zahl von Tagen selbst (standardmäßig 30; "Nie" ist eine der Optionen); du kannst es ausschalten. Die Aufnahmen des Videos und der Sitzungen sind optional: Sie sind in der App, die du zum Fahren installierst, standardmäßig aus und in der Testversion an, bleiben nur auf dem Handy und werden nach denselben Regeln wie das Protokoll gelöscht (die von dir gewählten Tage, eine Größenobergrenze). Sie enthalten, was das Dashboard zeigt (die Karte, die Route und deine Positionen), und die Nachrichten von Android Auto; teile sie also nur im Wissen darum.
- Das Wetter auf dem Dashboard und der Info-Ring sind standardmäßig an; jedes hat einen Schalter, und sobald der Standort erlaubt ist, fragt das Wetter auf dem Dashboard, das auch der Info-Ring nutzt, das Internet mit deiner gerundeten Position ab.
- Einmal am Tag fragt REau mit Internet GitHub (wo das Projekt veröffentlicht ist), ob es eine neue Version gibt; der Button "Jetzt prüfen" stellt dieselbe Anfrage, wenn du ihn antippst. Die Anfrage enthält nur die REau-Version (im User-Agent) und keine Daten von dir, ohne Konto, ohne Position und ohne Kennung, und die Antwort sagt nur, welche Version die neueste ist; nichts wird heruntergeladen oder installiert. GitHub sieht, wie jede Website, die IP-Adresse des Handys. Um die tägliche Prüfung auszuschalten, schalte in den Einstellungen unter Updates "Benachrichtigen, wenn es ein Update gibt" aus.
- Das Aufzeichnen deiner Fahrten ist optional: Bei einer Neuinstallation ist es eingeschaltet; nach einem Update zeichnet REau nur auf, wenn du zustimmst oder es einschaltest; du kannst es jederzeit ausschalten. Ist es an, speichert REau mit dem GPS auf dem Handy, wo du fährst, die Zeiten und das Tempo; nichts davon geht an den Autor oder ins Internet, und es verlässt das Handy nur, wenn du eine Fahrt teilst oder speicherst. Die Ausnahme ist „Wo ich geparkt habe“: Beim Antippen geht der letzte Punkt, der mit verbundenem Dashboard oder Pod aufgezeichnet oder von dir auf dem Startbildschirm markiert wurde, an die Karten-App deines Handys, für die ihre eigenen Regeln gelten. Eine geteilte Datei kann verraten, wo du wohnst, arbeitest oder angehalten hast, auch wenn Start und Ziel ausgeblendet sind, und wie schnell du gefahren bist: Prüfe sie vor dem Senden.
- "Netzwerkserver einschalten" ist optional und standardmäßig aus. Ist er an, zeigt er dein Android Auto anderen Geräten im selben Netzwerk, geschützt durch eine PIN, aber ohne Verschlüsselung. Schalte ihn nicht in einem fremden Netzwerk ein.
- Was Android Auto, Waze, Google Maps, Gemini und andere Apps mit deinen Daten tun, richtet sich nach den Bedingungen und Richtlinien der jeweiligen App, außerhalb des Einflusses von REau.

## 7. Keine Gewährleistung

Die folgende Passage ist Abschnitt 15 der AGPL-3.0, Wort für Wort, und Teil dieser Bedingungen:

> THERE IS NO WARRANTY FOR THE PROGRAM, TO THE EXTENT PERMITTED BY APPLICABLE LAW. EXCEPT WHEN OTHERWISE STATED IN WRITING THE COPYRIGHT HOLDERS AND/OR OTHER PARTIES PROVIDE THE PROGRAM "AS IS" WITHOUT WARRANTY OF ANY KIND, EITHER EXPRESSED OR IMPLIED, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE. THE ENTIRE RISK AS TO THE QUALITY AND PERFORMANCE OF THE PROGRAM IS WITH YOU. SHOULD THE PROGRAM PROVE DEFECTIVE, YOU ASSUME THE COST OF ALL NECESSARY SERVICING, REPAIR OR CORRECTION.

In einfachen Worten: Auf das Programm gibt es überhaupt keine Gewährleistung. Es wird "wie besehen" angeboten, ohne Gewährleistung jeder Art und ohne dass es für einen bestimmten Zweck geeignet wäre. Das gesamte Risiko hinsichtlich Qualität und Funktion liegt bei dir. Erweist sich das Programm als fehlerhaft, trägst du die Kosten jeder Reparatur.

## 8. Haftungsbeschränkung

Die folgende Passage ist Abschnitt 16 der AGPL-3.0, Wort für Wort, und Teil dieser Bedingungen:

> IN NO EVENT UNLESS REQUIRED BY APPLICABLE LAW OR AGREED TO IN WRITING WILL ANY COPYRIGHT HOLDER, OR ANY OTHER PARTY WHO MODIFIES AND/OR CONVEYS THE PROGRAM AS PERMITTED ABOVE, BE LIABLE TO YOU FOR DAMAGES, INCLUDING ANY GENERAL, SPECIAL, INCIDENTAL OR CONSEQUENTIAL DAMAGES ARISING OUT OF THE USE OR INABILITY TO USE THE PROGRAM (INCLUDING BUT NOT LIMITED TO LOSS OF DATA OR DATA BEING RENDERED INACCURATE OR LOSSES SUSTAINED BY YOU OR THIRD PARTIES OR A FAILURE OF THE PROGRAM TO OPERATE WITH ANY OTHER PROGRAMS), EVEN IF SUCH HOLDER OR OTHER PARTY HAS BEEN ADVISED OF THE POSSIBILITY OF SUCH DAMAGES.

In einfachen Worten: Kein Autor oder Rechteinhaber und niemand, der REau verändert oder weitergibt, haftet dir gegenüber für Schäden, seien sie allgemein, besonders, zufällig oder Folgeschäden, die aus der Nutzung oder der Unmöglichkeit der Nutzung des Programms entstehen. Dazu gehören Datenverlust, falsch gewordene Daten, Verluste von dir oder von Dritten und dass das Programm nicht mit anderen Programmen zusammenarbeitet, selbst wenn auf die Möglichkeit solcher Schäden hingewiesen wurde.

Darüber hinaus ist der Autor, soweit irgend möglich, auch nicht verantwortlich für Schäden am Handy, am Dashboard, am Motorrad, an Zubehör oder an anderen Geräten, für den Verlust der Garantie, für Handlungen Dritter an deinen Konten oder Apps, für Unfälle, Verletzungen, Todesfälle, Bußgelder oder andere Folgen der Nutzung von REau noch für irgendetwas anderes, das damit zusammenhängt.

## 9. Veränderte Versionen

Wer REau verändert und weitergibt, ist für seine eigene Version verantwortlich und muss deutlich machen, dass sie verändert ist, wie es die AGPL-3.0 verlangt. Der Autor dieses Projekts ist nicht verantwortlich für Versionen anderer Personen und nicht für Programme, die sich als REau ausgeben.

## 10. Änderungen und Kontakt

Diese Bedingungen können sich ändern. Die Version steht oben, und die App bittet erneut um Zustimmung, wenn sie sich ändert. Fragen und Probleme kannst du im öffentlichen Repository des Projekts vorbringen.

## 11. Wenn ein Teil nicht gilt

Kann ein Teil dieser Bedingungen nicht gelten, gilt der Rest weiter.
