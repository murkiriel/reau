# Contribuir a REau

English: [CONTRIBUTING.md](CONTRIBUTING.md) · Português (pt-BR): [CONTRIBUTING.pt-br.md](CONTRIBUTING.pt-br.md)

REau tiene un único mantenedor y es un proyecto de tiempo libre: no hay contrato de soporte ni un plazo fijo de respuesta. Un
informe corto y claro, o un cambio pequeño y probado, es lo que más ayuda.

## Licencia

REau está bajo la **GNU Affero General Public License v3.0** ([LICENSE](LICENSE)). Todo lo que aportes queda bajo la
misma licencia. Si un cambio trae código, datos o hechos de otro proyecto, di de dónde vienen, para que el
[NOTICE](NOTICE) y la pantalla Créditos (`app/src/main/java/com/reau/app/settings/Credits.kt`) puedan nombrarlo con su licencia.

## Qué se puede y qué no se puede traer

Una contribución es una idea, o código bajo la AGPL-3.0 o una licencia compatible con ella (Apache-2.0, MIT, BSD y
similares), con su origen citado: el proyecto, el archivo, el commit y la licencia, en el pull request y en la
cabecera del archivo copiado. Nunca pegues en un issue, un pull request, una prueba, un comentario o un archivo:

- nada de apps de terceros ni del firmware del tablero: código descompilado o desensamblado, imágenes, iconos, diseños, fuentes,
  textos y traducciones, claves, certificados y tokens, firmware o archivos de actualización, ni capturas de pantalla de ellos;
- código, texto o imágenes de un proyecto sin licencia (sin licencia significa todos los derechos reservados) o cuya
  licencia no es compatible con la AGPL-3.0 (por ejemplo una licencia no comercial, o GPL-2.0-only);
- nada que venga de una filtración, de un repositorio privado o de una fuente que pide que no se copie.

Lo que se acepta de esas fuentes es la idea, dicha con tus palabras y escrita como código tuyo, y hechos que tú mismo
observaste en tu propio tablero (qué byte hace qué, y en qué firmware). Un pull request que traiga material de los dos
primeros tipos se cierra, y el material sale de la historia. Si dudas, pregunta en un issue antes de enviar código.

## Ejecutar las pruebas

Con JDK 21 y el Android SDK instalados, desde esta carpeta:

```
./gradlew :app:testDebugUnitTest --console=plain
./gradlew :app:detekt :app:lintDebug --console=plain
```

La primera línea ejecuta las pruebas unitarias; la segunda ejecuta el análisis de código (detekt) y el lint. Corrige lo
que informen en el código que escribiste, y no agregues nada al baseline de detekt. Una advertencia del compilador de Kotlin también rompe la compilación (`allWarningsAsErrors`): corrígela o, en una llamada obsoleta que no se puede evitar, pon al lado un `@Suppress` que diga el motivo. Algunas pruebas leen archivos del
repositorio (`docs/`, `NOTICE`, los README, los historiales de cambios, `app/src/main/res/`): Gradle sabe que leen esos archivos, así que
se ejecutan de nuevo solas cuando cambia un texto. Las pruebas instrumentadas (`app/src/androidTest`) necesitan un
emulador, como dice el README; `scripts/emu/` tiene los scripts. Algunos cambian el sistema del teléfono (Wi-Fi, ubicación, simulación de batería, doze, pantalla) y se omiten en un teléfono real, salvo que la ejecución diga `-e allowDeviceChanges true`: véase `app/src/androidTest/README.md`.
Los scripts en Python tienen sus propias pruebas (`python3 -B -m unittest discover -p "test_*.py"` dentro de `scripts/`, `scripts/registro/`,
`scripts/dev/`, `scripts/emu/`, `scripts/painel_falso/` y `bench/`; el último necesita Pillow, fijado en `scripts/requirements.txt`), y la
integración continua también las ejecuta. También revisa su estilo: `ruff check .` en la raíz (reglas en `ruff.toml`), `mypy --ignore-missing-imports *.py` dentro de cada carpeta de scripts y `shellcheck -S warning` en los `.sh`; las versiones de ruff y mypy están en `scripts/requirements-estilo.txt`.

Para ver la navegación llegar al panel sin salir de casa, `scripts/emu/rota_falsa.py` es un GPS falso: recorre una ruta (un GPX, o una lista JSON `[[lat, lon], ...]`; hay dos sintéticas en `scripts/emu/rotas/`) e inyecta la posición cada segundo. En el emulador (lo predeterminado): `python3 scripts/emu/rota_falsa.py scripts/emu/rotas/volta_central.gpx` (`--nmea` envía GPGGA y GPRMC en vez de `geo fix`; `--serial` o `ANDROID_SERIAL` eligen otro emulador distinto de `emulator-5554`). En el celular, una vez por dispositivo, con el cable o la depuración inalámbrica: `adb shell appops set --uid 2000 MOCK_LOCATION allow`, y luego `--alvo celular`; al terminar (o con Ctrl+C) se quita el proveedor de prueba, y `--alvo celular --limpar` también devuelve el appop a `default`. Google Maps tiene que estar navegando (destino elegido, "Iniciar") para que el REau reciba la ruta: el script solo mueve la posición. Otras opciones: `--kmh`, `--intervalo`, `--inicio` (metros o `p12`, un punto de la ruta), `--repetir`, `--acelerar N` y `--seco`, que solo imprime los comandos de adb. Las coordenadas solo van al stdout y a la línea de comandos de adb, nunca a un archivo.

La compilación de debug (`./gradlew :app:assembleDebug`) es una segunda app, **REau Dev** (`com.reau.app.dev`, con icono propio y sello "DEV"), instalada junto a la publicada: no la reemplaza ni comparte con ella ajustes, emparejamiento ni registros. El código conserva el namespace `com.reau.app` (así `R`, `BuildConfig` y los nombres de las clases no cambian); solo cambia el paquete que el teléfono conoce, por eso un comando que nombra la app instalada lleva el id del Dev (`adb exec-out run-as com.reau.app.dev ...`; `scripts/coletar_do_celular.sh` recibe el paquete como tercer argumento o en `REAU_PACOTE`, y elige por sí solo el Dev cuando está instalado). Las dos no proyectan a la vez: la que se enciende en segundo lugar se niega a empezar (`ProjectionLock`, un socket en la dirección local del propio teléfono que solo una de las dos puede tener). La traba solo protege contra las versiones que la tienen: la publicada 0.4.0 y las anteriores no la toman, así que un Dev junto a una de ellas no queda impedido (ni la impide); hasta la próxima versión publicada, no proyectes con las dos a la vez. El REau Dev más nuevo tiene un enlace fijo que es el propio APK, `https://github.com/Murkiriel/reau/releases/download/dev-build/REau-Dev.apk`, para poner en el sitio, en las notas o mandar a quien prueba: el Dev vive en UN solo pre-release del repositorio, de título "REau Dev" y etiqueta `dev-build`, que es mutable (los Releases publicados siguen inmutables) y guarda UN solo archivo, `REau-Dev.apk`, con el commit con que se hizo en su etiqueta de archivo (el `label` del archivo en GitHub, exactamente `REau-Dev.apk (<hash8>)`: la app lo lee para saber cuál es). La opción "immutable releases" del repositorio queda APAGADA en el día a día, porque un release hecho inmutable no puede volver a cambiar archivo ni etiqueta (así quedó congelada para siempre la primera etiqueta fija, `dev-latest`: ya no se lee, y un Dev instalado hasta el commit 71fff794 necesita la primera instalación del nuevo a mano); solo se enciende mientras se publica un release de producción, con `scripts/publicar_release.sh` (abajo), que la apaga de nuevo al salir. El release `dev-build` se crea una vez, a mano, como pre-release y con la opción apagada: `gh api -X DELETE repos/Murkiriel/reau/immutable-releases` (apaga la opción; no hace falta si `gh api repos/Murkiriel/reau/immutable-releases --jq .enabled` ya dice `false`) y luego `gh release create dev-build --prerelease --title "REau Dev" --notes "..." --target <el commit de la dev>` (la etiqueta nace en el commit de `dev`; `publicar_dev.sh` la mueve después). Cada Dev nuevo se pone allí con `scripts/dev/publicar_dev.sh <hash> <apk> --notas ARCHIVO` (`--ensaio` solo comprueba): antes de escribir nada comprueba que la opción del repositorio está apagada (`gh api repos/Murkiriel/reau/immutable-releases --jq .enabled` tiene que dar `false`; si está encendida, o no se puede leer, se detiene) y que `dev-build` existe, es pre-release y no es inmutable (`gh release view --json isImmutable`; si lo es, se detiene), luego sube `REau-Dev.apk` con la etiqueta de archivo (`gh release upload dev-build "REau-Dev.apk#REau-Dev.apk (<hash8>)" --clobber`), borra cualquier otro `REau-Dev-<hash>.apk` que quede, mueve la etiqueta al commit con un push forzado solo de la etiqueta (no se toca ninguna rama), cambia las notas desde el archivo con una línea invisible más al final (`<!-- reau-dev-commit: <commit> <su hora en ms> -->`, un comentario que la página no muestra: es con ella que la app compara el commit publicado con el instalado) y comprueba que el release tiene exactamente un `.apk`, `REau-Dev.apk`, con esa etiqueta de archivo, que la línea está en el texto y que sigue sin ser inmutable; nunca crea el release. El commit ya tiene que estar en alguna rama del remoto, y ese remoto (`REMOTO`, `origin` por defecto) tiene que ser el mismo repositorio que usa `gh`; si un paso de la escritura falla a medias, ejecuta el script de nuevo (es idempotente). Los pre-releases antiguos `reau-dev-<hash>` y el `dev-latest` congelado ya no se leen: un Dev instalado antes de `dev-build` no encuentra el nuevo, así que el primero se instala a mano.

El APK también se audita: `python3 -B scripts/apk_audit.py <apk>` compara los permisos, las bibliotecas, las bibliotecas nativas y los hosts de URL que trae un APK con `scripts/apk_audit_baseline.json`, y comprueba que un APK de release tenga la forma de release (no depurable, sin clases de debug, solo los componentes de la lista). La integración continua monta el release (`-PreauDebugSigned=true`, ya que el repositorio no tiene clave de firma) y lo ejecuta; cuando algo nuevo deba entrar en el APK, mira qué es y acéptalo con `--gravar`.

Todo cambio de código viene con una prueba nueva o ajustada. El proyecto tiene tres idiomas: los textos que lee la gente van en inglés
(el predeterminado), portugués (pt-BR) y español, en los `strings.xml` de `values`, `values-pt` y `values-es`, y los documentos tienen un archivo
por idioma. El texto detrás de un (i) da la idea general en como máximo 3 frases y 100 palabras, sin abreviaturas que terminen en punto
(`InfoTextsTest` lo comprueba en los tres idiomas).

## Fuzzing y la prueba de mutación

Los lectores de bytes que vienen de fuera (los paquetes del tablero, las tramas WebSocket y la cabecera HTTP de un navegador, y los mensajes, las unidades de video, la cabecera de tamaño del video y los mensajes de navegación de Android Auto) tienen
objetivos de fuzzing en `app/src/test/java/com/reau/app/fuzz/ParserFuzzTargets.kt`, escritos con [Jazzer](https://github.com/CodeIntelligenceTesting/jazzer)
(Apache-2.0, solo dependencia de prueba: nunca entra en un APK). En la prueba unitaria normal cada objetivo solo repite sus semillas, los
archivos de `app/src/test/resources/com/reau/app/fuzz/ParserFuzzTargetsInputs/<objetivo>/`, como prueba de regresión. Para hacer fuzzing de
verdad, guiado por el código que alcanza cada entrada, define la variable de entorno (20 segundos por objetivo; `JAZZER_MAX_DURATION` lo cambia):

```
JAZZER_FUZZ=1 ./gradlew :app:testDebugUnitTest --tests '*ParserFuzzTargets*' --console=plain
```

Con `JAZZER_MAX_DURATION` definida (por ejemplo `5m`), solo el primer objetivo de la ejecución hace fuzz durante ese tiempo y los demás solo repiten sus semillas: ejecuta un objetivo por vez (`--tests '*ParserFuzzTargets.dashPacket'`). La ejecución deja su corpus de trabajo en `app/.cifuzz-corpus/` y, si una entrada rompió un lector, un archivo `crash-<hash>` en `app/` (los dos
quedan fuera de git). Tras corregir el error, copia ese archivo a la carpeta de semillas del objetivo, para que la misma entrada se pruebe en
cada ejecución desde entonces. Un objetivo nuevo es un método con `@FuzzTest` que recibe un `ByteArray`, con unas pocas semillas pequeñas
propias (nunca capturas reales: mira "Datos personales"). Para esto las pruebas unitarias corren en la JUnit Platform (el motor vintage corre las de JUnit 4).

`python3 scripts/dev/mutacoes.py` es la prueba de mutación: cambia una decisión del código cada vez y comprueba que una prueba unitaria falla.
`--lista` cuenta las mutaciones y `--fatia I/N` ejecuta una porción (el workflow semanal ejecuta decenas de ellas, mira `qualidade.yml` para el número, y `mutacao-mensal.yml` ejecuta una de doce cada mes, la del número del mes); una mutación que sobrevive es una prueba
que no guarda esa decisión.

## Benchmark, dispositivos gestionados y la verificación de dependencias

**Benchmark de arranque y perfil base (`macrobenchmark/`).** El módulo compila sin dispositivo (`./gradlew :macrobenchmark:assemble`) pero solo SE EJECUTA en un teléfono con depuración USB
o en un emulador, y mide el tipo de build `benchmark` de la app (el código de la release, firmado con la clave de debug, y por eso sin necesitar la clave de release). Con un dispositivo conectado:

```
./gradlew :macrobenchmark:connectedBenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.reau.app.macrobenchmark.StartupBenchmark
```

`StartupBenchmark` mide el arranque en frío dos veces, sin perfil base y con el de la app; los números son `timeToInitialDisplayMs` en la salida. Acepta antes los términos de uso en el dispositivo,
o medirá la pantalla de los términos. En un emulador añade `-Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR`
(los números de un emulador no dicen nada sobre un teléfono). `BaselineProfileGenerator` (el mismo comando, con `class=com.reau.app.macrobenchmark.BaselineProfileGenerator`) anota lo que se ejecuta
mientras la app abre e imprime dónde dejó el archivo en el dispositivo. El build no usa ese archivo: el perfil de la app, `app/src/main/baseline-prof.txt`, se escribe a mano, y se comparan los dos y se añade a mano
lo que valga la pena. El plugin `androidx.baselineprofile` de Gradle no se usa: crearía tipos de build y carpetas de perfil generado que se superponen al escrito a mano.

**Dispositivos que Gradle gestiona.** `pixel6Api34` está declarado en `app/build.gradle.kts` (la imagen ligera `aosp-atd`, para las pruebas instrumentadas) y en `macrobenchmark/build.gradle.kts` (la imagen `aosp`, que puede ser root).
Declararlos no descarga nada. La primera ejecución de uno de ellos descarga una imagen de sistema de algunos cientos de MB y crea sola el dispositivo virtual:

```
./gradlew :app:pixel6Api34DebugAndroidTest
./gradlew :macrobenchmark:pixel6Api34BenchmarkAndroidTest -Pandroid.testInstrumentationRunnerArguments.androidx.benchmark.suppressErrors=EMULATOR
```

Necesitan virtualización por hardware (KVM). No usan, no cambian y no borran los dispositivos virtuales que hayas creado tú.

**Una dependencia nueva y la verificación PGP.** `gradle/verification-metadata.xml` comprueba cada artefacto que el build descarga: por la firma PGP, contra las claves de `gradle/verification-keyring.keys`,
cuando quien publica firma, y por el sha256 en los demás (muchos artefactos del Maven de Google no están firmados). Un build con una dependencia que no está en el archivo falla con
"Dependency verification failed". Los servidores de claves están desactivados (`<key-servers enabled="false"/>`), así que ningún build pide una clave a la red; para añadir una dependencia,
pon `enabled="true"` solo durante este comando y vuelve a `"false"` antes del commit (una prueba lo comprueba). Para añadirla, ejecuta, con red y en la carpeta del repositorio:

```
./gradlew --write-verification-metadata pgp,sha256 --export-keys help testDebugUnitTest detekt lintDebug assembleDebug assembleAndroidTest assembleRelease -PreauDebugSigned=true :macrobenchmark:assemble
```

Gradle mantiene los sha256 que ya están en el archivo, añade los nuevos y pone un `trusted-key` para cada clave que firma los artefactos nuevos (y la exporta al llavero). Después LEE la diferencia: de quién es la clave
y para qué grupo es de confianza; que no se quitó ningún sha256; y que ningún `ignored-key` (una clave que no se pudo descargar) esconde un artefacto que antes tenía sha256, lo que lo dejaría
sin ninguna comprobación. Haz el commit de los metadatos y del llavero juntos (`gradle/verification-keyring.gpg`, la copia binaria que Gradle también escribe, no se guarda). Después ejecuta el build otra vez con `--offline`.

## El tablero falso de banco

`scripts/painel_falso/painel_falso.py` hace el papel del tablero de la moto en un ordenador, para que un teléfono de verdad con REau se conecte y
transmita sin la moto. Solo usa la biblioteca estándar de Python. Escucha en los puertos UDP del tablero (2000 para el control, 5000 para el
vídeo; las respuestas van al 2002 del teléfono), responde al saludo con una clave pública RSA-1024 generada en el momento (la clave privada
se queda en la memoria y nunca se graba), recibe la clave de sesión AES-256, envía el latido del tablero, responde a cada cuadro de vídeo con
el aviso del tablero, vuelve a montar el vídeo RTP en un archivo `.h264` y pulsa el joystick por la entrada estándar (`press left`; `help`
lista los comandos). Lo que llega, lo que se responde y todo error de protocolo van al terminal y a un archivo de registro, los dos en
`painel_falso_saida/` (`--out` cambia la carpeta; `.log` y `.h264` nunca se versionan). El título de la ruta, la canción y el nombre de quien
llama solo aparecen por su tamaño, salvo con `--show-text`: no compartas un registro hecho con él.

El teléfono encuentra el ordenador cuando el ordenador es lo que la app busca: un punto de acceso Wi-Fi con WPA2, un nombre que empiece por
`RE_` (por ejemplo `RE_BENCH_0001`) y la contraseña que la app tiene para el tablero (la de fábrica, `12345678`, si no la cambiaste), con el
ordenador en `192.168.1.1` (máscara `255.255.255.0`) y un servidor DHCP que entregue al teléfono una dirección `192.168.1.x`. La app envía
los paquetes de control a `192.168.1.255` y el vídeo a `192.168.1.1`. En Linux con NetworkManager, `scripts/painel_falso/ponto_de_acesso.py`
crea ese punto de acceso sin sacar el ordenador del Wi-Fi en el que está:

1. `python3 scripts/painel_falso/ponto_de_acesso.py check` solo lee, y dice si el punto de acceso puede levantarse ahí y por qué. La
   tarjeta Wi-Fi tiene que aceptar una estación y un punto de acceso a la vez (`iw list` muestra `managed` y `AP` en una misma
   combinación). La mayoría de las tarjetas que lo aceptan solo permiten un canal para los dos, así que el punto de acceso se levanta en el
   canal en el que está la red del ordenador, también en 5 GHz; ese canal no puede ser uno en el que nada puede empezar a transmitir
   (`no IR`, detección de radar), y un ordenador cuya red ya es `192.168.1.x` se rechaza. Donde no pueda levantarse, pon el ordenador en
   internet por cable o usa un adaptador Wi-Fi USB, y haz a mano el punto de acceso descrito arriba.
2. `sudo python3 scripts/painel_falso/ponto_de_acesso.py up` lo crea (`--ssid` y `--password` cambian el nombre y la contraseña;
   `--dry-run` escribe los comandos y no ejecuta ninguno). Por debajo, añade en la misma tarjeta una interfaz virtual de tipo punto de
   acceso (`reauap0`, con una dirección aleatoria administrada localmente) y, en ella, una conexión de NetworkManager en modo punto de
   acceso con el método IPv4 "shared", que da la dirección y el servidor DHCP. Nunca llama a `sudo` por sí mismo. `down` en lugar de `up`
   lo deshace todo, también después de un `up` que se quedó a medias.
3. Haz lo que `up` dice al final: con una VPN activa, activa su "Local network sharing", o lo que envía el teléfono nunca llega al tablero
   falso; con un cortafuegos activo, permite la entrada de UDP en los puertos 2000 y 5000 (para `ufw` escribe el comando).
4. Arranca el tablero falso: `python3 scripts/painel_falso/painel_falso.py --ssid RE_BENCH_0001`. Con `--ssid`, una clave de sesión enviada
   con otro nombre se rechaza, como el tablero comprueba su propio nombre; sin él, se acepta cualquier nombre. `--ver` también muestra el
   vídeo en directo, en una ventana de `ffplay` para cada sesión; sin `ffplay`, o una vez cerrada la ventana, el vídeo se sigue grabando
   en el archivo.
5. En el teléfono, con la moto apagada o fuera de alcance, olvida el tablero en REau (para que vuelva a buscar uno por el nombre), elige el
   punto de acceso y conecta como lo harías con la moto.

`--selftest` prueba el tablero falso contra un lado del teléfono mínimo en el loopback del propio ordenador, sin red, y las pruebas están en la
misma carpeta. El tablero falso se escribió a partir del código de la propia app y solo responde lo que ese código muestra que el tablero
responde; lo demás que envía el teléfono solo se registra. Prueba el lado del teléfono, no que un tablero lo acepte: para eso, mira la sección
siguiente. `test_sincronia.py` lee los puertos, los códigos de los botones, los paquetes y la secuencia de salida del código Kotlin, así que
un cambio en la app falla ahí hasta que el tablero falso lo siga.

## Publicar una versión

Solo el mantenedor publica una versión, y una regla manda sobre todo: **el código de la etiqueta es el código del APK**. El APK de un Release sale de un árbol
limpio, en el commit al que apunta la etiqueta `v<versión>`, y nada cambia después de la etiqueta: una corrección es una versión nueva con una etiqueta nueva.

1. Suba `appVersionName` y `releaseVersionCode` en `app/build.gradle.kts` (el comentario de allí explica la numeración, y `VersionCodeSchemeTest` la comprueba).
2. Escriba la sección de la versión, `## [0.3.1] - AAAA-MM-DD`, al principio de los tres changelogs (`CHANGELOG.md`, `CHANGELOG.pt-br.md` y `CHANGELOG.es.md`), con
   las mismas entradas en cada uno: lo que cambió para quien usa la app, agrupado en Añadido, Cambiado y Corregido, y con "aún no probado en la moto" en lo que no lo fue.
   Antes del commit, el **botón de descarga** del sitio (`docs/`: la página de inicio y la de instalación de cada idioma) descarga el APK del Release más nuevo, `https://github.com/Murkiriel/reau/releases/latest/download/REau.apk`, y los tres READMEs llevan a su página, `https://github.com/Murkiriel/reau/releases/latest`; ninguno de los dos necesita ajuste en cada versión. Los Releases de GitHub son inmutables (lo publicado no cambia, y una etiqueta borrada no se puede rehacer), así que un enlace pegado a una versión queda viejo: `scripts/release.sh` se detiene (paso 2c) cuando un README no trae el enlace de la página del Release o trae el enlace directo del archivo, cuando el botón de una página de inicio o de instalación no es el enlace directo, ante cualquier enlace `.../releases/download/vX.Y.Z/...` en `docs/` o en los READMEs (el enlace del REau Dev, `.../releases/download/dev-build/REau-Dev.apk`, no es de una versión y pasa), y ante el nombre de un APK con la versión en su texto (`REau-0.5.0.apk`: el archivo del Release se llama `REau.apk`), e imprime el `sed` que cambia los enlaces. Los enlaces para LEER (la lista de Releases, las notas de una versión, el changelog) se quedan como están.
3. Haga en `dev` el commit de los pasos 1 y 2 (solo lo que está commiteado allí entra en el release). `main` tiene un commit por versión, así que cree ese commit con el árbol de `dev`, encima de la `main` actual (ejecute antes `git fetch origin`): `git commit-tree dev^{tree} -p origin/main -m "REau 0.3.1"` muestra su hash. Haga checkout de él y cree la etiqueta ahí: `git tag -a v0.3.1 -m "REau 0.3.1"`. El script nunca crea la etiqueta.
4. Defina las cuatro variables de la clave de release (la clave nunca está en el repositorio): `REAU_KEYSTORE` (la ruta absoluta del archivo), `REAU_KEY_ALIAS`,
   `REAU_KEYSTORE_PASSWORD` y `REAU_KEY_PASSWORD`. Escriba el texto del Release (lo que dice la sección del changelog, para quien no conoce el proyecto) en un archivo.
5. Ejecute `scripts/release.sh 0.3.1` (con `--notas NOTAS.md`, comprueba también el texto del Release). Esta primera ronda compila y comprueba el APK, guarda el archivo y no envía nada a GitHub. Se detiene en el primer problema; hace estos pasos, en este orden:

- comprueba que el árbol está limpio y que la etiqueta existe y apunta al HEAD;
- comprueba que el `versionName` del build es esa versión y que la sección, con al menos un ítem, está en los tres changelogs;
- con `--notas`, comprueba que las notas nombran la versión y que los enlaces que hacen a archivos de la etiqueta (`.../blob/v0.3.1/ARCHIVO`) apuntan a esa etiqueta y a un archivo que existe en ella;
- comprueba (paso 2c) que los READMEs traen el enlace de la página del Release y no el enlace directo de `REau.apk`, que el botón de las páginas de inicio e instalación es el enlace directo, que ningún enlace de descarga de `docs/` o de los READMEs esté pegado a una versión (`.../releases/download/vX.Y.Z/...`) y que ningún texto de ellos nombre un APK con la versión;
- comprueba que las cuatro variables de la clave están definidas y que `REAU_KEYSTORE` es un archivo (dice el nombre de las que faltan, nunca los valores);
- compila desde cero, con `./gradlew --no-build-cache clean :app:assembleRelease` (una carpeta de build reutilizada ya generó un APK distinto del de una compilación limpia);
- ejecuta `apksigner verify` (la firma v2 debe verificarse, y el SHA-256 del certificado debe ser `63f5c3ba687699b0b4288a878bd8372bed2c9632222d7f673ea71073aa208970`, el de todos los Releases hasta hoy, que `ApkAttestationTest` y la página de instalación también guardan);
- lee el commit que el build grabó en el APK (`BuildConfig.GIT_COMMIT`, en el dex, y el `revision` de `META-INF/version-control-info.textproto`, con `scripts/apk_commit.py`) y se detiene si no es el commit de la etiqueta: monte la release en un clon, no en un worktree (allí el build no graba el `revision`);
- comprueba que el `versionName` del APK es la versión (`aapt2 dump badging`) y ejecuta `scripts/apk_audit.py` (nada nuevo respecto de la línea base);
- copia el APK como `REau.apk` (el nombre fijo que necesitan los botones de descarga de la app y del sitio, por el enlace `releases/latest/download/REau.apk`; el único APK del Release desde la versión posterior a la 0.5.0), con su `SHA256SUMS`, a `build/release-0.3.1/` (`--saida` cambia la carpeta). Un `REau.apk` distinto que ya esté allí no se reemplaza, porque puede ser el que usted probó: borre la carpeta para compilar otro.

6. Instale `build/release-0.3.1/REau.apk` en el teléfono y pruébelo. Si algo está mal, no haga push de la etiqueta: corríjalo, vuelva a empezar en el paso 1 y borre esa carpeta.
7. Haga push de la etiqueta, y solo de ella (`git push origin refs/tags/v0.3.1`): el borrador se crea con `--verify-tag`, que se detiene cuando la etiqueta no está en GitHub. Después ejecute `scripts/release.sh 0.3.1 --publicar --notas NOTAS.md` (con el mismo `--saida`, si usó uno). **No vuelve a compilar**: toma el `REau.apk` del paso 5, así que lo que va al Release es, byte a byte, el archivo que usted probó. Repite en él las comprobaciones del paso 5 (las variables de la clave se siguen pidiendo), se detiene si falta el APK o el `SHA256SUMS` o si los dos no coinciden, y crea el Release en GitHub como BORRADOR (`gh release create v0.3.1 --draft --verify-tag`), con esos dos archivos (`REau.apk`, `SHA256SUMS`: un Release publicado no acepta archivos nuevos).

Sin `--publicar`, el script solo imprime el comando que ejecutaría para crear el borrador. Otras dos formas de ejecutarlo:

- `--so-conferir --apk ARCHIVO` solo ejecuta las comprobaciones en un APK ya montado;
- `--ensaio` (o `--dry-run`) recorre el camino sin ningún efecto, así que puede ejecutarse antes de la etiqueta: las comprobaciones y la compilación se ejecutan de verdad (la compilación con la clave de depuración, `-PreauDebugSigned=true`, nunca la clave de release, así que el certificado del APK no es el del proyecto), también con `--publicar`, y lo que cambiaría el repositorio, la carpeta de salida o GitHub solo se imprime como `[ensaio] faria: <comando>`. Una comprobación que falla se vuelve pendiente, listada al final (la salida es 1), en lugar de detener el script, y termina con `Ensaio terminado: nada foi publicado.` (o `Ensaio interrompido: nada foi publicado.` cuando un paso como la compilación falla).

Lo que queda con el mantenedor, ya que el script no publica ni hace push:

- leer el borrador en GitHub (título, texto y los dos archivos) y publicarlo con `scripts/publicar_release.sh 0.3.1` (`--ensaio` solo comprueba), NO con el botón "Publish" del sitio: la opción "immutable releases" del repositorio queda apagada fuera de ese script, y un release publicado con el botón saldría mutable. El script comprueba que el borrador existe (borrador, no pre-release, con esos dos archivos y ningún otro), instala un trap que siempre apaga la opción al salir (éxito, error o Ctrl-C), enciende la opción y lo comprueba, publica el borrador como el "Latest" (`gh release edit v0.3.1 --draft=false --latest`), comprueba que el release salió inmutable (`isImmutable`; si no, falla en voz alta y dice qué hacer) y apaga la opción de nuevo y lo comprueba. Después comprueba que es el "Latest": el enlace fijo solo sigue al Latest; comprueba también `curl -sIL https://github.com/Murkiriel/reau/releases/latest/download/REau.apk`;
- descargar lo publicado (`gh release download v0.3.1`) y comprobarlo: `sha256sum -c SHA256SUMS`, y el certificado con `apksigner verify --print-certs`;
- el build es reproducible, y el CI lo prueba en cada pull request y en cada push a `main`: el job "Auditoria dos APKs" monta la release dos veces, la segunda desde cero en una copia del commit en otra ruta, y `scripts/apk_compare.py` falla si los dos difieren en algo más que la firma (lleva una sal aleatoria, así que cambia en cada build). Para comprobar que un APK publicado sale del código público, descargue la etiqueta, móntela con el JDK 21 (`./gradlew :app:assembleRelease -PreauDebugSigned=true`) y ejecute `python3 scripts/apk_compare.py REau.apk app/build/outputs/apk/release/app-release.apk`: los dos SHA-256 que muestra (de cada APK sin su firma) tienen que ser iguales;
- en `main`, adelantarla hasta la etiqueta (`git merge --ff-only v0.3.1`; solo funciona porque la etiqueta está en el commit único del paso 3) y hacer el push, para que la rama principal muestre el código que se publicó.

## Qué no cambiar sin una prueba en la moto

El protocolo de Android Auto y el protocolo del tablero (`aa/` y `dash/protocol/`), el handshake con el tablero y la ruta del video (el
codificador, el compositor, el ritmo de envío) solo se comprueban en un tablero real. Las pruebas unitarias no lo reemplazan: no
los cambies a menos que puedas decir qué probaste en el tablero, con su firmware. Se probó en un solo tablero;
en otro tablero o firmware no hay ninguna garantía.

## Datos personales

Los registros, las grabaciones y las fotos pueden contener lugares a los que fuiste, nombres de Wi-Fi, números de teléfono o nombres de contactos. Léelos
y recorta todo lo privado antes de adjuntarlos en cualquier parte, y nunca pongas datos personales en una prueba, en una muestra de registro ni en una
captura de pantalla que subas al repositorio. Si tienes dudas, descríbelo con palabras.

Un problema de seguridad no se informa en un issue público: sigue [SECURITY.es.md](SECURITY.es.md).

## Informar un error

Usa la plantilla de informe de errores: pide la versión de REau, la versión de Android Auto, el firmware del tablero y
el teléfono, e indica dónde la app comparte sus registros.
