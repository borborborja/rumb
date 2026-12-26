# Deploy — cómo se publica Rumb

Guía única del proceso de release. Si el proceso cambia, cambia ESTE fichero en el mismo
commit — `AGENTS.md` y cualquier agente remiten aquí.

## Descargar la app

- La [última versión estable](https://github.com/borborborja/rumb/releases/latest) ofrece
  `Rumb-vX.Y.Z.apk` para el móvil y `WearOS-Rumb-vX.Y.Z.apk` para el reloj. Instala cada
  una en el dispositivo correspondiente. Consulta la [guía del reloj](docs/wear-os.md).
- Todas las versiones: <https://github.com/borborborja/rumb/releases>.
- La APK se firma siempre con la misma clave (keystore en secrets de CI), así que las
  actualizaciones son in-place. Una APK compilada en local va firmada con la clave *debug*
  y **no** instalará sobre una release publicada.

## Publicar una release

1. **Verificar** (el workflow de APK no ejecuta tests):
   ```bash
   ./gradlew :app:testGithubDebugUnitTest :app:testPlayDebugUnitTest :app:testFdroidDebugUnitTest
   ./gradlew :core:testDebugUnitTest :wearlink:testDebugUnitTest :wear:testDebugUnitTest :wear:lintDebug
   python3 scripts/check_i18n.py        # si se tocaron strings
   ```
2. **Bump de versión** en `app/build.gradle.kts` — las DOS líneas, en el mismo commit que
   cierra el trabajo o en uno propio:
   - `versionCode`: +1 siempre (entero monótono; Android lo exige para actualizar).
   - `versionName`: `X.Y.Z` — mismo número que llevará el tag, sin la `v`.
   - Actualiza también `wear/build.gradle.kts` con el mismo `versionName` y un
     `versionCode` de 1.000.000 más el código del móvil. La comprobación de Play verifica ambos.
3. **Commit y push** a `main` (estilo `Módulo: descripción`).
4. **Tag y push del tag** — esto es lo que dispara la publicación:
   ```bash
   git tag -a vX.Y.Z -m "Rumb X.Y.Z"
   git push origin main vX.Y.Z
   ```
5. CI (`.github/workflows/release.yml`) compila `:app:assembleGithubRelease` y
   `:wear:assembleRelease` con la misma clave. `scripts/verify_release.sh` verifica las
   dos firmas contra la huella pública del certificado de GitHub, los requisitos de
   hardware, el paquete, los códigos de versión, el nombre de versión y el tag.
6. `scripts/publish_release.sh` crea un borrador y usa las notas de
   `.github/releases/vX.Y.Z.md` si existen. Sube primero `Rumb-vX.Y.Z.apk` y después
   `WearOS-Rumb-vX.Y.Z.apk`. Mantén este orden y estos prefijos. Las versiones hasta
   1.90.4 descargan el primer APK devuelto por la API. El script comprueba el orden,
   el estado y los SHA-256 devueltos por GitHub antes de publicar y al terminar.
   Si se interrumpe, revisa el borrador y los archivos antes de volver a publicar.
   Comprueba en [Actions](https://github.com/borborborja/rumb/actions) que ambos workflows
   del tag terminan bien y que la versión publicada tiene dos APK.

### Coherencia de versiones (la regla de oro)

El nombre de los archivos se obtiene del `versionName` del móvil. El workflow se
detiene si el valor del manifiesto del reloj o la etiqueta no coinciden. Antes de
crear el tag revisa las dos versiones.

```bash
grep -E 'versionName|versionCode' app/build.gradle.kts wear/build.gradle.kts
```

## Build de prueba (sin publicar release)

Una ejecución manual del mismo workflow deja los dos APK firmados y `SHA256SUMS`
como **artifact** privado de la ejecución, sin crear una release.

```bash
gh workflow run release.yml --ref main
# al acabar (~6 min):
gh run download --name Rumb-apk --dir downloads/candidate
(cd downloads/candidate && sha256sum --check SHA256SUMS)
```

Requiere `gh` autenticado con scopes `repo` + `workflow`.

## Preparar el Android App Bundle para Google Play

Google Play recibe el **AAB de la variante `play`**. La variante `github` conserva la
distribución directa por APK. Ambas usan `cat.rumb.app`: no añadas un sufijo al applicationId
si deben seguir siendo la misma app y actualizar sus datos existentes.

La primera versión subida con suscripciones fue **1.90.2 (versionCode 173)**. El proyecto
usa `compileSdk` y `targetSdk` 36, AGP 8.10.1 y MapLibre 11.7.0. La variante `play` no contiene el actualizador de APK de
GitHub ni el permiso `REQUEST_INSTALL_PACKAGES`; Google Play entrega sus actualizaciones.
También excluye el servidor LAN y la pantalla de modo escritorio, además de NanoHTTPD:
el escritorio actual transmite ubicación y datos de actividad/perfil por HTTP. Solo podrá
incorporarse a Play cuando su transporte esté cifrado. La variante `github` conserva esta
función y todos sus assets sin cambios.

El manifiesto exclusivo de Play fija `usesCleartextTraffic=false`, también para Android
8.0/8.1. Endurain/WebDAV deben configurarse con HTTPS. Comprueba el rechazo de HTTP en
dispositivo antes de declarar en Console que todos los datos se cifran en tránsito.

La instalación de Play es gratuita: grabación GPS, mapas básicos en línea y consulta/exportación
de actividades guardadas. `rumb_premium` desbloquea mapas offline, seguimiento de rutas,
edición de pantallas, sensores BLE, sincronización en la nube, análisis avanzado,
competiciones y el módulo de peso. Los planes autorrenovables son `monthly` (`P1M`) y
`annual` (`P1Y`); el precio de venta previsto en España es 2 €/mes y 20 €/año. Comprueba
el precio final con impuestos en Console. La pantalla de compra siempre utiliza el precio
localizado devuelto por Google Play, no una cantidad fija en el código.

`play-billing-public-key.txt` contiene la clave **pública** RSA de Licencias de esta ficha
de Play. Gradle permite sustituirla con `-PplayBillingPublicKey=...` o con
`RUMB_PLAY_BILLING_PUBLIC_KEY`. No es el keystore ni una credencial privada. El cliente
comprueba la firma y vuelve a consultar las compras en primer plano; no guarda un indicador
persistente de suscripción ni calcula la fecha de renovación a partir de `purchaseTime`.
La integración actual no tiene un servidor de validación/RTDN y puede necesitar conexión
para verificar o restaurar el acceso después de reiniciar el proceso. Los fallos transitorios
conservan el acceso ya verificado durante la sesión. Una grabación iniciada con Premium
conserva sus herramientas hasta terminar; la cancelación no borra datos ni ajustes.

Antes de ofrecer suscripciones, completa el perfil de pagos de comercio, publica una
compilación con Billing en un canal de prueba, crea y activa ambos planes y realiza compras
de prueba con testers de licencia de Google. Los tests JVM no verifican el cobro, la renovación,
la cancelación ni la restauración con una cuenta real de Play.

La pantalla Premium ofrece también acceso gratuito de demostración mediante código, visible
y separado de la suscripción. Permite revisar exactamente las mismas funciones sin cobrar
ni detectar cuentas de revisores. El código privado de revisión se conserva únicamente en
`play-store-preparation/private-review-access.json` (ignorado y fuera de los paquetes públicos);
solo su SHA-256 aparece en `play-access-code-sha256.txt` y en el binario. No publiques el
código en logs, PRs o artifacts. Proporciónalo en Console → Acceso a la aplicación junto a
instrucciones en inglés. La app revalida el código guardado en `noBackupFilesDir` en cada
arranque y permite retirarlo. Este acceso no crea ni renueva una compra de Google Play.

El workflow `.github/workflows/play-bundle.yml` se ejecuta manualmente o al pushear la rama
`codex/google-play-preparation`. No crea un tag, una GitHub Release ni publica en Google Play.

```bash
gh workflow run play-bundle.yml --ref main
# Selecciona el run correcto en Actions o descarga usando su ID:
gh run download RUN_ID --name Rumb-play-aab --dir dist/play
gh run download RUN_ID --name Rumb-play-unit-tests --dir dist/play-tests
```

El disparo manual con `--ref main` solo funciona cuando el workflow ya está en `main`.
Para preparar y verificar el primer bundle sin modificar `main`, pushea la rama indicada y
usa el run que genera ese push. No hace falta subir `versionCode` si ese código todavía no
se ha usado en Play; mantén el contador común con GitHub y usa un código mayor en cada
versión nueva, incluidos los bundles posteriores subidos a Play.

CI instala el SDK declarado en `compileSdk`, ejecuta las pruebas de `play`, `core`, `wearlink`
y `wear`, construye `:app:bundlePlayRelease` y `:wear:bundleRelease`, verifica ambas firmas y entrega
el artifact `Rumb-play-aab` con `Rumb-X.Y.Z-vcNNN.aab`, `Rumb-Wear-X.Y.Z-vc1000NNN.aab`
y `SHA256SUMS`. Los informes de tests
se guardan en `Rumb-play-unit-tests`, incluso si el build falla.

Sube el AAB del reloj a la pista de Wear OS de la misma aplicación. Verifica los
permisos de salud, ubicación y servicios en primer plano y la declaración de tratamiento
de datos en Play Console. Prueba la sincronización con instalaciones de la misma tienda
y firma. La [capa de datos de Wear OS](https://developer.android.com/training/wearables/data/overview)
comprueba el paquete y el certificado de ambas apps. Una instalación con Play App Signing
puede usar un certificado distinto al del APK de GitHub. Consulta las
[pruebas de instalación y enlace](docs/wear-os.md) antes de publicar.

### Firma y continuidad de las instalaciones

El AAB utiliza los secrets existentes `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` y
`KEY_PASSWORD`. El workflow falla si falta alguno: un bundle firmado con la clave debug no
es válido para publicar. El keystore se borra del runner al terminar y nunca se adjunta
como artifact. En local, Gradle sigue usando la clave debug cuando no se proporciona el
keystore de release; un build local de `bundlePlayRelease` no sustituye el artifact de CI.

El certificado que firma el AAB es la **clave de subida**. Play App Signing firma las APK
que reciben los usuarios con la **clave de firma de la app**, que puede ser distinta.
Al configurar la primera publicación, si las instalaciones de GitHub deben actualizarse
desde Play sin desinstalar, hay que importar a Play la clave de firma existente mediante
su proceso seguro de PEPK. Elegir una nueva clave generada por Google rompe esa continuidad,
aunque el AAB se haya firmado con el keystore de CI. Si la app ya existe en Play, compara
su certificado de subida con el del AAB y conserva la configuración existente.
Fuente: [Play App Signing](https://support.google.com/googleplay/android-developer/answer/9842756?hl=en).

### Requisitos que deben comprobarse antes de enviar a revisión

- **API de destino**: desde el 31 de agosto de 2026, las nuevas apps y actualizaciones de
  móvil deben usar `targetSdk` **36 o superior**. Esta preparación usa 36.
  `minSdk = 26` mantiene la compatibilidad desde Android 8.0 y no debe confundirse con
  la API de destino requerida para publicar.
  Fuente: [requisitos oficiales de API](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en-EN).
- **Páginas de memoria de 16 KB**: Rumb incluye código nativo de MapLibre. Esta preparación
  usa AGP 8.10.1 y MapLibre 11.7.0; las bibliotecas `.so` también deben ser compatibles.
  Comprueba el AAB en Play y prueba las funciones de mapa en un dispositivo/emulador de
  16 KB; una compilación y tests JVM correctos no demuestran esta compatibilidad.
  Fuente: [guía oficial de 16 KB](https://developer.android.com/guide/practices/page-sizes).
- **Publicación**: subir el artifact no equivale a publicar. Completa la ficha, política de
  privacidad, seguridad de datos, clasificación, declaraciones de permisos y cualquier
  requisito de pruebas de la cuenta; revisa el resultado en Play Console y envía la release
  a revisión cuando esté lista.

## Si el build del tag falla

El tag ya está pusheado pero no hay release: arregla el problema en `main`, borra y
re-crea el tag sobre el commit arreglado y vuelve a pushearlo:

```bash
git tag -d vX.Y.Z && git push origin :refs/tags/vX.Y.Z
git tag -a vX.Y.Z -m "Rumb X.Y.Z" && git push origin vX.Y.Z
```

(Es el único caso en que re-escribir un tag es aceptable: nunca sobre un release ya
publicado con la APK descargable.)

## Presentar y mantener la edición F-Droid

La primera edición propuesta es **1.90.4 (175)**. `fdroid` usa el mismo identificador
`cat.rumb.app`, con grabación, mapas online/offline, seguimiento, sensores, editores,
análisis, competiciones, peso y sincronización libres, sin compra ni código de acceso.
Comparte `PremiumManager` con GitHub en `src/libre`; la facturación permanece únicamente
en `src/play`. `src/store` contiene la sección informativa de versión/privacidad y la ruta
sin servidor LAN. F-Droid no incluye el actualizador de GitHub, su permiso de instalación,
NanoHTTPD, el servidor LAN ni el enlace de Wear OS. `usesCleartextTraffic=false` también se aplica a esta edición.

La receta del tag histórico `v1.90.4` sigue correspondiendo a ese código. Desde
`v1.91.0`, la receta añade a `rm` las rutas `wear`, `wearlink`,
`app/src/withWear`, `app/src/androidTestGithub` y `app/src/testGithub/java/cat/rumb/app/wear`.
En `prebuild` elimina también las declaraciones `play-services-wearable` y
`coroutines-play-services` de `../gradle/libs.versions.toml`. Mantén `core` en la copia.
El workflow de F-Droid comprueba esta compilación en un árbol separado sin esos módulos.

1. Ejecuta las tres suites JVM, `python3 scripts/check_i18n.py` y
   `./gradlew :app:assembleFdroidRelease`. El APK local sigue siendo una previsualización:
   la infraestructura oficial compila y firma la app después de aceptar su receta.
2. Revisa dependencias y licencias. La receta en `fdroid/cat.rumb.app.yml` elimina de la
   copia de compilación las fuentes de Play y las dos declaraciones de Billing;
   no oculta dependencias con `scanignore`. El escáner debe inspeccionar esa copia, nunca
   el árbol de trabajo: puede borrar archivos. Los datos cifrados de dependencias de AGP
   se desactivan con `dependenciesInfo`, para que F-Droid pueda inspeccionar el APK.
3. Mantén textos, icono y capturas reales en `fastlane/metadata/android/<idioma>/`.
   El changelog usa `changelogs/<versionCode>.txt`. Los textos de esta edición no deben
   anunciar suscripciones. Las capas opcionales Esri y Tracestrack se declaran como
   `NonFreeNet`; no se necesitan para usar los demás mapas o archivos MBTiles.
4. Tras verificar el cambio, publica un tag que coincida con ambas versiones de Gradle,
   según el proceso de release de este documento. El workflow de APK sigue publicando
   exclusivamente `github`; `fdroid-build.yml` entrega una previsualización y pruebas.
   No presentes un APK debug como si estuviera firmado por F-Droid.
5. En un fork de `https://gitlab.com/fdroid/fdroiddata`, crea una rama `cat.rumb.app` y
   añade únicamente `metadata/cat.rumb.app.yml`, copiando la receta y fijando `commit`
   al SHA completo del tag publicado. Ejecuta `fdroid rewritemeta cat.rumb.app`,
   `fdroid lint -f cat.rumb.app` y prueba la compilación de la receta. La construcción
   oficial retira las configuraciones de firma y aporta su propia clave.
6. Envía el merge request **New app: Rumb**, con validación y las advertencias reales.
   El envío necesita una cuenta GitLab del mantenedor. No es una publicación inmediata:
   F-Droid debe revisar, aceptar, compilar y publicar. Comprueba el MR y después
   `https://f-droid.org/packages/cat.rumb.app/` antes de afirmar que está en el catálogo.

No se ha configurado `Binaries` ni se afirma reproducibilidad binaria con el APK de
GitHub: hay código nativo y todavía no se ha comprobado igualdad entre entornos.
F-Droid usará su firma; no se puede actualizar una instalación de GitHub/Play con un APK
firmado con una clave distinta sin reinstalar. No subas la clave privada de CI a GitLab.

Fuentes: [guía oficial de incorporación](https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/),
[política de inclusión](https://f-droid.org/docs/Inclusion_Policy/) y
[referencia de recetas](https://f-droid.org/docs/Build_Metadata_Reference/).
