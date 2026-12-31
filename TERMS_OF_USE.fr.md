# Conditions d'utilisation

Version 4, 25 novembre 2026

## En bref

- REau est une appli libre, gratuite et indépendante. Elle n'a aucun lien avec Royal Enfield, Google, Waze, Meta ni aucune autre entreprise citée ici. Les noms et les marques appartiennent à leurs propriétaires.
- Vous l'utilisez à vos risques. L'auteur ne donne aucune garantie, de quelque nature que ce soit, et n'est pas responsable, dans toute la mesure du possible, de tout ce que REau cause ou ne fait pas : à votre téléphone, à votre tableau de bord, à votre moto, à vos données, à vos comptes ou à quoi que ce soit d'autre, ni des accidents, des blessures ou des amendes.
- REau peut tomber en panne. L'image peut avoir du retard, se figer, devenir noire, afficher quelque chose de faux ou disparaître. Ne vous y fiez jamais pour rouler en sécurité.
- Ne manipulez pas le téléphone en roulant.

## 1. Ce qu'est REau

REau amène l'Android Auto de votre téléphone jusqu'au tableau de bord de la moto par le réseau Wi-Fi du tableau de bord. C'est un projet indépendant, créé par quelqu'un qui aime les motos et qui est passionné de logiciel libre. Il n'est pas fabriqué, approuvé, soutenu ni pris en charge par Royal Enfield, Google, Waze ni par quiconque fabrique le tableau de bord, le téléphone ou les applis qui apparaissent à l'écran.

## 2. Licence et code source

REau est un logiciel libre sous licence GNU Affero General Public License, version 3 (AGPL-3.0). Le texte intégral se trouve dans le fichier LICENSE du dépôt du projet, et l'appli affiche les crédits de chaque projet ouvert qu'elle intègre.

Ces conditions ne retirent ni ne limitent aucun droit que l'AGPL-3.0 vous donne : utiliser, étudier, copier, modifier et redistribuer REau, y compris à des fins commerciales, aux conditions de la licence. Si quoi que ce soit dans ces conditions contredit l'AGPL-3.0, l'AGPL-3.0 l'emporte. Le texte anglais de la licence est celui qui fait foi ; toute traduction n'est qu'une aide.

Toute personne qui reçoit REau peut demander le code source correspondant (« Corresponding Source »), qui se trouve dans le dépôt public du projet.

## 3. Acceptation

En touchant "J’ai lu et j’accepte", vous déclarez avoir lu et compris ces conditions et les accepter. Si vous ne les acceptez pas, n'utilisez pas REau. Si les conditions changent, l'appli affiche la nouvelle version et demande de nouveau l'acceptation.

## 4. Sécurité en roulant

- N'utilisez pas le téléphone, ni ne modifiez les réglages de REau, tant que la moto est en mouvement. Arrêtez-vous dans un endroit sûr.
- Le tableau de bord affiche ce qu'Android Auto envoie, avec quelques secondes de retard. L'image peut se figer, s'assombrir ou afficher une indication erronée (un virage déjà passé, une vitesse ou un avertissement faux). REau ne remplace ni votre attention ni votre jugement.
- Le conducteur est seul responsable de sa façon de conduire et de ce qu'il fait des informations du tableau de bord.
- Le joystick du guidon peut répondre aux appels, les refuser et raccrocher, et commander Android Auto. Une commande peut échouer ou arriver en retard. Ne vous y fiez pas dans une situation à risque.

## 5. Comment fonctionne REau et ce que cela implique

REau utilise des fonctions qui n'ont pas été conçues pour cet usage et que personne ne prend en charge :

- Il se présente à Android Auto comme l'unité principale d'une voiture, en utilisant le serveur de l'unité principale du mode développeur d'Android Auto et des identifiants de référence de tiers. Cela peut cesser de fonctionner à tout moment, après une mise à jour d'Android Auto, des services Google Play ou du téléphone, et peut aller à l'encontre des conditions d'utilisation de tiers.
- Il dialogue avec le tableau de bord par un protocole reconstitué par des projets ouverts de la communauté et par des essais de compatibilité. La compatibilité a été vérifiée avec le Tripper Dash. Sur un autre tableau de bord ou un autre micrologiciel, rien n'est garanti.
- Il utilise le réseau Wi-Fi du tableau de bord, le micro (pour Gemini, activé par défaut), les données d'appel et la position (également activée par défaut), chacun seulement une fois que vous en accordez l'autorisation.

Ainsi, utiliser REau peut, entre autres : décharger la batterie et chauffer le téléphone ; changer le réseau Wi-Fi auquel le téléphone est connecté ; gêner d'autres applis ; faire se comporter le tableau de bord de façon imprévue, le figer, lui faire afficher de fausses informations ou rien du tout ; affecter la garantie ou l'assistance du téléphone, du tableau de bord ou de la moto ; et amener des entreprises tierces à limiter ou suspendre des comptes, des applis ou des services. Ces risques sont les vôtres.

## 6. Vos données

REau n'a ni compte, ni publicité, ni collecte de données, et n'envoie rien à son auteur ; ce qui part sur internet (la météo et la vérification de version, ci-dessous) va à des tiers, pas à l'auteur. L'écran "REau et vos données" montre ce qui reste sur le téléphone et ce qui en sort, et pourquoi. En bref :

- Par défaut, REau envoie au tableau de bord, par le Wi-Fi du tableau de bord, l'image, la chanson en cours (avec sa pochette d'album), qui appelle et la batterie, le GPS et le signal du téléphone ; chacune de ces choses peut être désactivée dans les réglages.
- Le journal de diagnostic est activé par défaut, reste uniquement sur le téléphone et se supprime tout seul après le nombre de jours que vous choisissez (30 par défaut ; "Jamais" est l'une des options) ; vous pouvez le désactiver. Les enregistrements de la vidéo et des sessions sont facultatifs : désactivés par défaut dans l'appli que vous installez pour rouler et activés dans la version de test, ils restent uniquement sur le téléphone et sont supprimés selon les mêmes règles que le journal (les jours que vous choisissez, un plafond de taille). Ils contiennent ce que montre le tableau de bord (la carte, l'itinéraire et vos positions) et les messages d'Android Auto ; ne les partagez donc qu'en le sachant.
- La météo sur le tableau de bord et l'anneau d'infos sont activés par défaut ; chacun a un interrupteur et, une fois la position autorisée, la météo sur le tableau de bord, que l'anneau utilise aussi, interroge internet avec votre position arrondie.
- Une fois par jour, avec internet, REau demande à GitHub (où le projet est publié) s'il existe une nouvelle version ; le bouton "Vérifier maintenant" fait la même demande quand vous le touchez. La requête ne porte que la version de REau (dans le User-Agent) et aucune donnée de vous, sans compte, sans position et sans identifiant, et la réponse dit seulement quelle est la dernière version ; rien n'est téléchargé ni installé. GitHub, comme tout site web, voit l'adresse IP du téléphone. Pour désactiver la vérification quotidienne, désactivez "Prévenir quand il y a une mise à jour" dans Réglages, Mises à jour.
- L'enregistrement de vos trajets est facultatif : il est activé sur une nouvelle installation ; après une mise à jour, REau n'enregistre que si vous dites oui ou si vous l'activez ; vous pouvez le désactiver quand vous voulez. Activé, REau garde sur le téléphone, par le GPS, où vous roulez, les horaires et la vitesse ; rien de tout cela ne va à l'auteur ni sur internet, et rien ne quitte le téléphone sauf si vous partagez ou enregistrez un trajet dans un fichier. L’exception est « Où je me suis garé » : en le touchant, le dernier point enregistré avec le tableau de bord ou le Pod connecté, ou marqué par vous sur l’écran d’accueil, va à l’appli de cartes du téléphone, qui suit ses propres règles. Un fichier partagé peut révéler où vous habitez, travaillez ou vous êtes arrêté, même avec le départ et l'arrivée masqués, et à quelle vitesse vous rouliez : vérifiez avant l'envoi.
- "Activer le serveur réseau" est facultatif et désactivé par défaut. Activé, il montre votre Android Auto à d'autres appareils du même réseau, protégé par un PIN mais sans chiffrement. Ne l'activez pas sur le réseau d'inconnus.
- Ce que font Android Auto, Waze, Google Maps, Gemini et d'autres applis de vos données suit les conditions et les politiques de chacune, hors de portée de REau.

## 7. Aucune garantie

Le passage suivant est la section 15 de l'AGPL-3.0, mot pour mot, et fait partie de ces conditions :

> THERE IS NO WARRANTY FOR THE PROGRAM, TO THE EXTENT PERMITTED BY APPLICABLE LAW. EXCEPT WHEN OTHERWISE STATED IN WRITING THE COPYRIGHT HOLDERS AND/OR OTHER PARTIES PROVIDE THE PROGRAM "AS IS" WITHOUT WARRANTY OF ANY KIND, EITHER EXPRESSED OR IMPLIED, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE. THE ENTIRE RISK AS TO THE QUALITY AND PERFORMANCE OF THE PROGRAM IS WITH YOU. SHOULD THE PROGRAM PROVE DEFECTIVE, YOU ASSUME THE COST OF ALL NECESSARY SERVICING, REPAIR OR CORRECTION.

En termes simples : il n'y a aucune garantie sur le programme. Il est offert "en l'état", sans garantie d'aucune sorte, ni qu'il convienne à un usage particulier. Tout le risque quant à la qualité et au fonctionnement est le vôtre. Si le programme se révèle défectueux, le coût de toute réparation est à votre charge.

## 8. Limitation de responsabilité

Le passage suivant est la section 16 de l'AGPL-3.0, mot pour mot, et fait partie de ces conditions :

> IN NO EVENT UNLESS REQUIRED BY APPLICABLE LAW OR AGREED TO IN WRITING WILL ANY COPYRIGHT HOLDER, OR ANY OTHER PARTY WHO MODIFIES AND/OR CONVEYS THE PROGRAM AS PERMITTED ABOVE, BE LIABLE TO YOU FOR DAMAGES, INCLUDING ANY GENERAL, SPECIAL, INCIDENTAL OR CONSEQUENTIAL DAMAGES ARISING OUT OF THE USE OR INABILITY TO USE THE PROGRAM (INCLUDING BUT NOT LIMITED TO LOSS OF DATA OR DATA BEING RENDERED INACCURATE OR LOSSES SUSTAINED BY YOU OR THIRD PARTIES OR A FAILURE OF THE PROGRAM TO OPERATE WITH ANY OTHER PROGRAMS), EVEN IF SUCH HOLDER OR OTHER PARTY HAS BEEN ADVISED OF THE POSSIBILITY OF SUCH DAMAGES.

En termes simples : aucun auteur, titulaire de droits ni personne qui modifie ou distribue REau n'est responsable envers vous des dommages, qu'ils soient généraux, spéciaux, accessoires ou consécutifs, découlant de l'utilisation ou de l'impossibilité d'utiliser le programme. Cela comprend la perte de données, des données devenues fausses, des pertes subies par vous ou par des tiers et le fait que le programme ne fonctionne pas avec d'autres programmes, même si la possibilité de tels dommages a été signalée.

En outre, et dans toute la mesure du possible, l'auteur n'est pas non plus responsable des dommages au téléphone, au tableau de bord, à la moto, aux accessoires ou à tout autre équipement, de la perte de garantie, des actions de tiers sur vos comptes ou vos applis, des accidents, blessures, décès, amendes ou autres conséquences de l'utilisation de REau, ni de quoi que ce soit d'autre qui s'y rapporte.

## 9. Versions modifiées

Quiconque modifie et distribue REau est responsable de sa propre version et doit indiquer clairement qu'elle est modifiée, comme l'exige l'AGPL-3.0. L'auteur de ce projet n'est pas responsable des versions d'autrui, ni des programmes qui se font passer pour REau.

## 10. Changements et contact

Ces conditions peuvent changer. La version figure en haut, et l'appli demande de nouveau l'acceptation quand elle change. Les questions et les problèmes peuvent être portés sur le dépôt public du projet.

## 11. Si une partie ne s'applique pas

Si une partie de ces conditions ne peut pas s'appliquer, le reste continue de s'appliquer.
