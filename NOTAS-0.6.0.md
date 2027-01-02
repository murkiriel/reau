## Download

<a href="https://github.com/Murkiriel/reau/releases/download/v0.6.0/REau.apk"><img src="https://img.shields.io/badge/DOWNLOAD-REau%200.6.0-E1AD01?style=for-the-badge&logo=android&logoColor=white&labelColor=241E16" width="420" alt="Download REau 0.6.0 (REau.apk)"></a>

**[REau.apk](https://github.com/Murkiriel/reau/releases/download/v0.6.0/REau.apk)** · <<PREENCHER_MB>> MB · Android 10+

"Source code" below is the project's code, not the app. Step by step, with a video: [English](https://murkiriel.github.io/reau/en/install.html) · [Português](https://murkiriel.github.io/reau/pt/install.html) · [Español](https://murkiriel.github.io/reau/es/install.html) · [the other languages](https://murkiriel.github.io/reau/)

SHA-256 of `REau.apk`: `<<PREENCHER_SHA256>>`

Signing certificate (the same as every version since 0.1.0; check with `apksigner verify --print-certs`):
`63F5C3BA687699B0B4288A878BD8372BED2C9632222D7F673EA71073AA208970`

---

## English

**REau 0.6.0** keeps your trips, shows where you left the bike, takes a video as the wallpaper and tries harder to connect. The whole list is in [CHANGELOG.md](https://github.com/Murkiriel/reau/blob/v0.6.0/CHANGELOG.md).

### Highlights
- **Trips.** REau records where you rode with the dash or the Pod connected: the path in 2D or 3D, a replay, the speed and the altitude. You can name, join and separate trips, and keep a copy. When you share one as a picture, a video or a GPX file, the start and the end are already hidden. It all stays on the phone. On a new install it is on; after an update it records only once you accept the notice or turn on "Record trips".
- **Where I parked.** A card on the home screen shows how far away and in which direction the bike is, and opens the place in your maps app. It needs "Record trips" on.
- **Open GPX.** REau opens GPX files from other people or apps, and they do not count in your totals.
- **My motorcycles.** Each one has its own nickname, data and trips. One motorcycle with the Tripper Dash and another with the Tripper Pod stay paired at the same time; two with the same type of panel, not yet.
- **Video and GIF as the wallpaper.** Choose the part, up to 1 minute, and the framing; it repeats, with no sound.
- **Motorcycle or car.** Settings → Advanced → "Show REau to Android Auto as". With "Car" the routes are car routes, which may use roads that are banned or bad for motorcycles.
- **A broken picture on the dash is redrawn in about 1 second at every pace.** The full picture now goes out every 1.0 s on profile B of "Original+" and "REau" too.
- **REau insists when the dash does not answer on connecting.** It repeats the request instead of only waiting.
- **The "Original" pace is now called "Original+".** On profile A the map may show a little sooner on the dash.
- **Engine and Mode in "Bike data".** They show under "Bike status" when the dash reports them.
- **Tell a friend.** In "Support REau", it sends a ready-made message with the link to the app.
- **The default wallpaper follows the real sky more closely:** clouds, height of the sun and phase of the moon.

### Fixed
- **Android 10, 11 and 12: fewer "Connect" windows when the bike's Wi-Fi drops and comes back.** If Android has to ask, REau waits for you to unlock the phone.
- **On the first connection, a motorcycle switched on after "Turn on" is found,** and Android Auto does not cover the "Connect" window.
- **Android 17: the assistant hears you through the helmet microphone again.** It needs the "Nearby devices" permission, and REau tells you when it is missing. LE Audio headsets are not covered yet.
- **After the route is recalculated, the old arrow no longer stays** on the dash or on the Pod.
- **Miles and feet show as they do in Android Auto.**
- **An expired weather forecast no longer shows as the current one,** and with internet over Bluetooth or USB the notice says so.
- **The app's animations also run with the projection on** and with Android's animations off. Only the lock mode stops them.
- **With the bike off, REau says the dash's Wi-Fi went away,** no longer that it was not found nearby.
- **With the phone's Location off, the screen explains what to do** instead of searching forever.
- **Android Auto is woken sooner** after the phone has been idle for hours.
- **On slower phones, the picture no longer goes away for several seconds** on the first start after installing.
- **"Switch map and music" also works when REau reads the map as a menu.**
- **Updating REau while it is on no longer shows "The phone closed REau",** and the notification changes language with the app.
- **Choosing the "Phone’s" encoder on a phone with a MediaTek chip now shows a warning about the risk.**

### Updating from 0.5.0
- **Install it over the old one.** Your settings and the pairing stay, and nobody has to accept the terms of use again. They gained a paragraph about the trips.
- **Trips are recorded only if you want it.** A notice asks once; to change it later, use "Record trips".
- **The panel is now chosen in Settings → Motorcycle and panel.** Tap your motorcycle to open "My motorcycles".
- **Three switches left Settings → Advanced, and what they did is now always on:** "Recognize the map by Android Auto’s bar", "Stronger video (experimental)" and "Contain big frames (experimental)".
- **"Support REau" may open by itself now and then,** at least 15 days apart. Just close it.

### Known limits
- Two motorcycles with the same type of panel do not stay paired together: tap "Forget" before using the other one. The nickname and the trips stay saved.
- REau recognizes only Spotify as a music screen. The other apps play, but the joystick does not switch to media control by itself.

REau is an independent project, not made, approved, endorsed or supported by Royal Enfield, Google, Waze or anyone who makes the dash, the phone or the apps shown on the screen. Never operate your phone while riding. The terms of use are in [`TERMS_OF_USE.md`](https://github.com/Murkiriel/reau/blob/v0.6.0/TERMS_OF_USE.md), the credits and licenses (AGPL-3.0) in [`NOTICE`](https://github.com/Murkiriel/reau/blob/v0.6.0/NOTICE).

---

## Português

**O REau 0.6.0** guarda os seus trajetos, mostra onde a moto ficou, aceita vídeo no wallpaper e insiste mais para conectar. A lista completa está no [CHANGELOG.pt-br.md](https://github.com/Murkiriel/reau/blob/v0.6.0/CHANGELOG.pt-br.md).

### Destaques
- **Trajetos.** O REau grava por onde você andou com o painel ou o Pod conectado: o caminho em 2D ou 3D, o replay, a velocidade e a altitude. Dá para dar nome, juntar, separar e guardar uma cópia. Ao compartilhar como imagem, vídeo ou GPX, o começo e o fim já vêm escondidos. Tudo fica no celular. Numa instalação nova vem ligado; quem atualiza só grava depois de aceitar o aviso ou ligar "Gravar os trajetos".
- **Onde estacionei.** Um cartão na tela inicial mostra a distância e a direção até a moto e abre o lugar no seu app de mapas. Precisa de "Gravar os trajetos" ligado.
- **Abrir GPX.** O REau abre arquivos GPX de outras pessoas ou apps, e eles não somam nos seus totais.
- **Minhas motos.** Cada moto tem o seu apelido, os seus dados e os seus trajetos. Uma moto com Tripper Dash e outra com Tripper Pod ficam pareadas ao mesmo tempo; duas com o mesmo tipo de painel, ainda não.
- **Vídeo e GIF no wallpaper.** Escolha o trecho, de até 1 minuto, e o enquadramento; ele se repete, sem som.
- **Moto ou carro.** Ajustes → Avançado → "Como o REau se apresenta ao Android Auto". Com "Carro", as rotas são de carro e podem passar por vias proibidas ou ruins para moto.
- **Uma imagem quebrada no painel se refaz em cerca de 1 segundo em todos os ritmos.** A imagem completa agora sai a cada 1,0 s também no perfil B do "Original+" e do "REau".
- **O REau insiste quando o painel não responde ao conectar.** Ele repete o pedido em vez de só esperar.
- **O ritmo "Original" agora se chama "Original+".** No perfil A, o mapa pode aparecer um pouco antes no painel.
- **Motor e Modo em "Dados da moto".** Aparecem em "Estado da moto" quando o painel os informa.
- **Contar para um amigo.** Em "Apoie o REau", manda uma mensagem pronta com o link do app.
- **O wallpaper padrão acompanha melhor o céu de verdade:** nuvens, altura do sol e fase da lua.

### Corrigido
- **Android 10, 11 e 12: menos janelas "Conectar" quando o Wi-Fi da moto cai e volta.** Se o Android precisar perguntar, o REau espera você desbloquear o celular.
- **Na primeira conexão, a moto ligada depois do "Ligar" é encontrada,** e o Android Auto não cobre a janela "Conectar".
- **Android 17: o assistente volta a ouvir pelo microfone do capacete.** Precisa da permissão "Dispositivos por perto", e o REau avisa quando ela falta. Fones LE Audio ainda ficam de fora.
- **Depois de recalcular a rota, a seta antiga não fica mais** no painel nem no Pod.
- **Milhas e pés aparecem como no Android Auto.**
- **Uma previsão do tempo vencida não aparece mais como a de agora,** e com internet por Bluetooth ou USB o aviso diz isso.
- **As animações do app andam também com a projeção ligada** e com as animações do Android desligadas. Só o modo de bloqueio as para.
- **Com a moto desligada, o REau diz que o Wi-Fi do painel sumiu,** e não mais que ele não foi encontrado por perto.
- **Com a Localização do celular desligada, a tela explica o que fazer,** em vez de procurar sem fim.
- **O Android Auto é acordado mais cedo** depois de horas com o celular parado.
- **Em celulares mais lentos, a imagem não some mais por vários segundos** na primeira partida depois de instalar.
- **"Alternar mapa e música" funciona também quando o REau lê o mapa como menu.**
- **Atualizar o REau com ele ligado não mostra mais "O celular fechou o REau",** e a notificação muda de idioma junto com o app.
- **Ao escolher o codificador "Do celular" num aparelho com chip MediaTek, um aviso conta o risco.**

### Atualizando da 0.5.0
- **Instale por cima da antiga.** Os ajustes e o pareamento ficam, e ninguém precisa aceitar os termos de uso de novo. Eles ganharam um parágrafo sobre os trajetos.
- **Os trajetos só começam a ser gravados se você quiser.** Um aviso pergunta uma vez; para mudar depois, use "Gravar os trajetos".
- **O painel agora se escolhe em Ajustes → Moto e painel.** Toque na sua moto para abrir "Minhas motos".
- **Três chaves de Ajustes → Avançado saíram, e o que elas faziam agora fica sempre ligado:** "Reconhecer o mapa pela barra do Android Auto", "Vídeo mais forte (experimental)" e "Conter quadros grandes (experimental)".
- **"Apoie o REau" pode abrir sozinho de vez em quando,** com pelo menos 15 dias entre uma vez e outra. Basta fechar.

### Limites conhecidos
- Duas motos com o mesmo tipo de painel não ficam pareadas juntas: toque em "Esquecer" antes de usar a outra. O apelido e os trajetos continuam guardados.
- O REau só reconhece o Spotify como tela de música. Os outros apps tocam, mas o joystick não troca para o modo de mídia sozinho.

O REau é um projeto independente, não é feito, aprovado, endossado nem apoiado pela Royal Enfield, pelo Google, pelo Waze nem por quem faz o painel, o celular ou os apps mostrados na tela. Nunca use o celular enquanto pilota. Os termos de uso estão em [`TERMS_OF_USE.pt-br.md`](https://github.com/Murkiriel/reau/blob/v0.6.0/TERMS_OF_USE.pt-br.md), e os créditos e licenças (AGPL-3.0) no [`NOTICE`](https://github.com/Murkiriel/reau/blob/v0.6.0/NOTICE).

---

## Español

**REau 0.6.0** guarda tus trayectos, muestra dónde quedó la moto, acepta video en el fondo e insiste más para conectar. La lista completa está en [CHANGELOG.es.md](https://github.com/Murkiriel/reau/blob/v0.6.0/CHANGELOG.es.md).

### Lo más destacado
- **Trayectos.** REau graba por dónde anduviste con el tablero o el Pod conectado: el recorrido en 2D o 3D, la reproducción, la velocidad y la altitud. Puedes ponerles nombre, unirlos, separarlos y guardar una copia. Al compartir como imagen, video o GPX, el inicio y el final ya vienen ocultos. Todo queda en el teléfono. En una instalación nueva viene activado; quien actualiza solo graba después de aceptar el aviso o activar "Grabar los trayectos".
- **Dónde estacioné.** Una tarjeta en la pantalla de inicio muestra la distancia y la dirección hasta la moto y abre el lugar en tu app de mapas. Necesita "Grabar los trayectos" activado.
- **Abrir GPX.** REau abre archivos GPX de otras personas o apps, y no suman en tus totales.
- **Mis motos.** Cada moto tiene su apodo, sus datos y sus trayectos. Una moto con Tripper Dash y otra con Tripper Pod quedan emparejadas a la vez; dos con el mismo tipo de panel, todavía no.
- **Video y GIF en el fondo.** Elige el tramo, de hasta 1 minuto, y el encuadre; se repite, sin sonido.
- **Moto o coche.** Ajustes → Avanzado → "Cómo se presenta REau a Android Auto". Con "Coche", las rutas son de coche y pueden pasar por vías prohibidas o malas para motos.
- **Una imagen dañada en el tablero se rehace en cerca de 1 segundo en todos los ritmos.** La imagen completa ahora sale cada 1,0 s también en el perfil B de "Original+" y de "REau".
- **REau insiste cuando el tablero no responde al conectar.** Repite el pedido en lugar de solo esperar.
- **El ritmo "Original" ahora se llama "Original+".** En el perfil A, el mapa puede aparecer un poco antes en el tablero.
- **Motor y Modo en "Datos de la moto".** Aparecen en "Estado de la moto" cuando el tablero los informa.
- **Contarle a un amigo.** En "Apoya a REau", envía un mensaje listo con el enlace de la app.
- **El fondo predeterminado sigue mejor el cielo real:** nubes, altura del sol y fase de la luna.

### Corregido
- **Android 10, 11 y 12: menos ventanas "Conectar" cuando el Wi-Fi de la moto cae y vuelve.** Si Android tiene que preguntar, REau espera a que desbloquees el teléfono.
- **En la primera conexión, la moto encendida después de "Encender" se encuentra,** y Android Auto no cubre la ventana "Conectar".
- **Android 17: el asistente vuelve a oírte por el micrófono del casco.** Necesita el permiso "Dispositivos cercanos", y REau avisa cuando falta. Los auriculares LE Audio todavía quedan fuera.
- **Después de recalcular la ruta, la flecha antigua ya no se queda** en el tablero ni en el Pod.
- **Las millas y los pies aparecen como en Android Auto.**
- **Un pronóstico vencido ya no aparece como el de ahora,** y con internet por Bluetooth o USB el aviso lo dice.
- **Las animaciones de la app se mueven también con la proyección activada** y con las animaciones de Android desactivadas. Solo el modo de bloqueo las detiene.
- **Con la moto apagada, REau dice que el Wi-Fi del tablero desapareció,** y ya no que no se encontró cerca.
- **Con la Ubicación del teléfono desactivada, la pantalla explica qué hacer,** en lugar de buscar sin fin.
- **Android Auto se despierta antes** después de horas con el teléfono quieto.
- **En teléfonos más lentos, la imagen ya no desaparece por varios segundos** en el primer arranque después de instalar.
- **"Alternar mapa y música" funciona también cuando REau lee el mapa como menú.**
- **Actualizar REau mientras está activado ya no muestra "El teléfono cerró REau",** y la notificación cambia de idioma con la app.
- **Al elegir el codificador "Del teléfono" en un aparato con chip MediaTek, un aviso cuenta el riesgo.**

### Actualizando desde la 0.5.0
- **Instálala encima de la anterior.** Los ajustes y el emparejamiento quedan, y nadie tiene que aceptar los términos de uso otra vez. Ganaron un párrafo sobre los trayectos.
- **Los trayectos solo se graban si tú quieres.** Un aviso pregunta una vez; para cambiarlo después, usa "Grabar los trayectos".
- **El panel ahora se elige en Ajustes → Moto y panel.** Toca tu moto para abrir "Mis motos".
- **Tres interruptores de Ajustes → Avanzado se quitaron, y lo que hacían ahora queda siempre activado:** "Reconocer el mapa por la barra de Android Auto", "Video más fuerte (experimental)" y "Contener cuadros grandes (experimental)".
- **"Apoya a REau" puede abrirse solo de vez en cuando,** con al menos 15 días entre una vez y otra. Basta con cerrarlo.

### Límites conocidos
- Dos motos con el mismo tipo de panel no quedan emparejadas a la vez: toca "Olvidar" antes de usar la otra. El apodo y los trayectos siguen guardados.
- REau solo reconoce Spotify como pantalla de música. Las otras apps suenan, pero el joystick no pasa solo al control multimedia.

REau es un proyecto independiente, no está hecho, aprobado, respaldado ni apoyado por Royal Enfield, Google, Waze ni por quien hace el tablero, el teléfono o las apps que se ven en la pantalla. Nunca uses el teléfono mientras conduces. Los términos de uso están en [`TERMS_OF_USE.es.md`](https://github.com/Murkiriel/reau/blob/v0.6.0/TERMS_OF_USE.es.md), y los créditos y las licencias (AGPL-3.0) en el [`NOTICE`](https://github.com/Murkiriel/reau/blob/v0.6.0/NOTICE).
