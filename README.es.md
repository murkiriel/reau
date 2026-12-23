<p align="center">
  <img src="docs/assets/logo.svg" width="96" alt="REau logo">
</p>

<h1 align="center">REau</h1>

<p align="center">
  <b>El Android Auto de tu propio teléfono en el tablero TFT de la moto, por el Wi-Fi del tablero, con la pantalla del teléfono apagada.</b>
</p>

<p align="center">
  <a href="https://github.com/Murkiriel/reau/releases/latest"><img src="https://img.shields.io/github/v/release/Murkiriel/reau?label=descargar&color=E1AD01" alt="Última versión"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84" alt="Android 10 o más nuevo">
  <img src="https://img.shields.io/badge/licencia-AGPL--3.0-blue" alt="AGPL-3.0">
  <img src="https://img.shields.io/badge/idiomas-10-555" alt="10 idiomas">
</p>

<p align="center">
  <a href="https://murkiriel.github.io/reau/es/"><b>Sitio web</b></a> ·
  <a href="https://github.com/Murkiriel/reau/releases/latest"><b>Descargar el APK</b></a> ·
  <a href="https://www.instagram.com/reau.app/"><b>Instagram</b></a> ·
  <a href="README.md">English</a> ·
  <a href="README.pt-br.md">Português</a>
</p>

<p align="center">
  <img src="docs/assets/img/dash_route.jpg" height="320" alt="Navegación con el anillo de maniobra en el tablero">
  &nbsp;
  <img src="docs/assets/img/hero_painel_menu.jpg" height="320" alt="El menú de apps de Android Auto en el tablero, de noche">
</p>

REau no dibuja un mapa propio: repite en el tablero lo que la app de navegación (Waze, Google Maps) dibuja en Android Auto, y le envía al tablero la maniobra, la distancia, la música, las llamadas y el clima para sus tarjetas.

> **Compatibilidad:** hecho para el **Tripper Dash** (el tablero redondo) y, a partir de la 0.5.0, para el **Tripper Pod** (el visor pequeño de flechas); en otro tablero nada está garantizado. REau es un proyecto independiente, sin vínculo ni aval de Royal Enfield, Google, Waze o Meta.

## En el teléfono

<table>
  <tr>
    <th>Transmitiendo</th>
    <th>Modo de bloqueo</th>
    <th>Joystick</th>
  </tr>
  <tr>
    <td><img src="docs/assets/img/streaming_es.jpg" width="240" alt="REau transmitiendo: Android Auto activo, tablero listo"></td>
    <td><img src="docs/assets/img/lock_screen_es.jpg" width="240" alt="La pantalla de bloqueo de REau"></td>
    <td><img src="docs/assets/img/joystick_map_es.jpg" width="240" alt="Lo que hace cada dirección del joystick en el mapa"></td>
  </tr>
  <tr>
    <th>Clima y anillo de información</th>
    <th>Ajustes</th>
  </tr>
  <tr>
    <td><img src="docs/assets/img/weather_es.jpg" width="240" alt="Tarjetas del clima"></td>
    <td><img src="docs/assets/img/settings_es.jpg" width="240" alt="Ajustes"></td>
  </tr>
</table>

## Qué hace

- 🗺️ **Android Auto en el tablero**, con un encuadre para las apps de navegación y otro para las demás pantallas.
- ➡️ **Tripper Pod**: las flechas de Android Auto en el visor pequeño, por Bluetooth, con Android Auto a pantalla completa en el teléfono.
- 🧭 **Maniobra, distancia, hora de llegada** y tiempo restante, en las tarjetas del propio tablero.
- 🎵 **Música y llamadas**: canción, artista y botones en el tablero; contestar y colgar con el joystick.
- 🕹️ **Joystick del manillar** para el mapa, el menú, la música, las llamadas y Gemini, con tres perfiles listos.
- 🌦️ **Anillo de información**: lluvia, viento, UV, calidad del aire, el sol, batería, señal y GPS.
- 🖼️ **Fondo**: tus fotos en el tablero, una fija o varias por turnos, con un editor hecho para el cristal redondo; o la carretera REau, que sigue la hora del día y el clima.
- 🔒 **Modo de bloqueo propio**, para que el teléfono vaya en el bolsillo con la pantalla apagada.
- ❓ **Ayuda en las pantallas principales**, en el "?".
- 🌐 **10 idiomas**: español, inglés, portugués, italiano, alemán, francés, hindi, tailandés, indonesio y coreano.

## Cómo empezar

1. Un teléfono con **Android 10 o más nuevo** y **Android Auto**.
2. Activa el modo de desarrollador de Android Auto y su **servidor de unidad principal** (REau te abre esa pantalla).
3. Abre la [Release más nueva](https://github.com/Murkiriel/reau/releases/latest), descarga el `.apk` en **Assets** e instálalo (las notas y las otras versiones están en [Releases](https://github.com/Murkiriel/reau/releases)), toca **Encender** y elige el Wi-Fi del tablero. Con el Tripper Pod, elígelo cuando la app pregunte qué panel tiene tu moto (o después en **Ajustes → Tipo de panel**), toca **Encender** y escribe el PIN que muestra el Pod.

La guía paso a paso, con imágenes, está en el [sitio web](https://murkiriel.github.io/reau/es/).

## Privacidad

Sin cuenta, sin anuncios, sin recolección de datos. La pantalla **"REau y tus datos"** dice qué se queda en el teléfono y qué sale de él.

## Licencia

Software libre bajo la **GNU AGPL v3.0** ([LICENSE](LICENSE)); créditos en [NOTICE](NOTICE).
Cambios en [CHANGELOG.es.md](CHANGELOG.es.md) · cómo ayudar en [CONTRIBUTING.es.md](CONTRIBUTING.es.md) · [términos de uso](TERMS_OF_USE.es.md).

<sub>No manipules el teléfono mientras conduces. Royal Enfield, Tripper, Android Auto y Waze pertenecen a sus dueños.</sub>
