# Rumb para Wear OS

Puedes dejar el móvil en casa. El reloj registra la actividad con su GPS, guarda una copia local y permite enviarla a **Registradas** en Rumb cuando recuperes la conexión. Para seguir un itinerario, pásalo antes al reloj o utiliza una actividad de su historial.

<table>
<tr>
<td><img src="wear/inicio.png" width="196" alt="Inicio de Rumb en el reloj con Correr seleccionado y botón de ajustes"></td>
<td><img src="wear/metricas.png" width="196" alt="Distancia, tiempo activo, ritmo y pulsaciones durante una carrera"></td>
<td><img src="wear/guardar.png" width="196" alt="Resumen de la actividad guardada con la opción Enviar a Rumb"></td>
</tr>
</table>

## Primera salida

1. Abre Rumb en un reloj con **Wear OS 3 o posterior** y GPS propio. Toca el deporte de la primera fila para cambiarlo. El botón de ajustes junto a **Empezar** configura ese deporte.
2. Pulsa **Empezar**. Concede ubicación precisa y activa la ubicación del reloj. El sensor de pulso y las notificaciones son opcionales. Puedes elegir **Empezar sin sensor**. El guion indica una medición que no está disponible.
3. Espera al aire libre hasta que el indicador GPS se ponga verde. El cronómetro empieza al iniciar la actividad. El reloj descarta posiciones imprecisas y espera a tener una señal estable para acumular distancia.
4. Desliza horizontalmente o gira la corona para cambiar de pantalla. La bandera marca una vuelta. El botón amarillo pausa. Puedes bajar la muñeca o salir de la aplicación y volver desde la notificación de actividad en curso.
5. Pulsa pausa y desliza hacia arriba. Elige **Reanudar**, **Guardar** o **Descartar**. Guardar requiere dos puntos GPS. Descartar pide confirmación.
6. Comprueba el resumen. Si quieres conservar la actividad solo en el reloj, ya has terminado. El resumen sigue disponible en **Historial**.

Si Android interrumpe el proceso, vuelve a abrir Rumb. Podrás continuar, guardar lo recuperado o descartarlo. Durante la grabación se escriben los puntos y totales en una misma transacción aproximadamente cada tres segundos, y al pausar. Pueden faltar los últimos segundos si se corta la alimentación. Al reanudar, el desplazamiento durante la pausa se excluye de la distancia.

## Configura cada deporte

El reloj guarda un perfil para correr, caminar, trail running, senderismo, bici de carretera, BTT, esquí, patines, kayak y natación. Cada perfil se configura en el reloj y es independiente del diseño del móvil. La medición de distancia es por GPS en exteriores. El perfil de natación no cuenta largos de piscina.

- **Pantallas de datos** admite de una a tres páginas, cada una con uno a cuatro campos. Elige una página, toca el número de campos y asigna cada posición. Si eliges una métrica que ya está en la página, ambas posiciones se intercambian.
- **Grabación** permite configurar el pulso, la pausa automática, las vueltas automáticas de 500 m a 10 km y el envío automático al móvil. Este último viene desactivado.
- **Audio y avisos** permite elegir voz, idioma, vibración, avisos de giro, distancia, tiempo y umbral de desvío. En **Qué se anuncia** puedes combinar distancia y tiempo, ritmo o velocidad, pulsaciones y desnivel positivo. En deportes de ritmo con avisos cada kilómetro puedes escuchar el ritmo del último kilómetro.
- **Restablecer** recupera los valores iniciales del deporte seleccionado.

| Grupo | Métricas que puedes colocar |
| --- | --- |
| Recorrido | Distancia, altitud, desnivel positivo y negativo, distancia restante y desvío |
| Tiempo | Tiempo activo, tiempo en movimiento y hora |
| Ritmo y velocidad | Ritmo actual y medio, velocidad actual, media y máxima |
| Frecuencia cardíaca | Actual, media y máxima |
| Vueltas | Tiempo, distancia, duración de la anterior y número de vuelta |

El reloj utiliza el barómetro cuando está disponible. Si pierde la señal de pulso o el GPS, deja de presentar la lectura instantánea antigua como si fuera actual.

## Sigue una ruta sin cobertura

<table>
<tr>
<td><img src="wear/avisos.png" width="196" alt="Selección de datos de los avisos hablados"></td>
<td><img src="wear/giro.png" width="196" alt="Aviso previo de giro a la derecha a 60 metros"></td>
<td><img src="wear/desvio.png" width="196" alt="Desvío de 52 metros con flecha hacia el este para regresar al trazado"></td>
</tr>
</table>

1. Abre la ficha de una ruta en el móvil y toca **Enviar al reloj**. En Google Play esta acción sigue el acceso de la función de seguimiento de rutas. La edición de GitHub incluye el seguimiento. Antes de salir, comprueba que la ruta aparece en **Rutas** del reloj.
2. Abre la ruta o un entrenamiento de **Historial** y pulsa **Seguir esta ruta**. Revisa el deporte y pulsa **Empezar**. Para salir sin guía, quita la ruta seleccionada en la pantalla de inicio.
3. La última pantalla de la grabación muestra el recorrido con el norte arriba. Toca el dibujo para alternar entre la vista completa y la zona cercana. El azul marca el itinerario, el verde marca lo recorrido, el punto blanco indica tu posición y el amarillo señala el destino.
4. El reloj anticipa los giros según la velocidad y vuelve a avisar al llegar al cruce. Si sales del trazado, la flecha roja y los grados indican la dirección hacia el punto más cercano de la ruta. Los metros indican la separación en línea recta. La guía se calcula sobre la geometría guardada, sin callejero, cálculo de caminos transitables ni recálculo de rutas.

| Aviso | Vibración |
| --- | --- |
| Izquierda | Corta y larga |
| Derecha | Larga y corta |
| Media vuelta | Dos largas |
| Desvío | Tres largas |
| Llegada | Dos cortas y una larga |
| Vuelta o intervalo | Dos cortas |

Puedes activar avisos cada 250 m, 500 m, 1, 2, 5 o 10 km y cada 1, 5, 10, 15, 30 o 60 minutos. Puedes desactivar cualquiera de los dos intervalos. Los giros tienen prioridad. El umbral de desvío admite 20, 40, 60, 100 o 150 m.

La interfaz tiene 18 idiomas. Para la voz hay frases en español, catalán, inglés, francés, alemán e italiano. Instala en el reloj una voz sin conexión del idioma elegido. Si el idioma del sistema carece de frases, el modo automático elige inglés. Los avisos visuales y la vibración siguen disponibles cuando falta la voz.

## Envía la actividad al móvil

Abre el resumen y toca **Enviar a Rumb**. También puedes hacerlo después desde **Historial**. Para pedir el envío al guardar cada actividad de ese deporte, activa **Grabación → Envío automático al móvil**.

| Estado del reloj | Qué significa |
| --- | --- |
| En este reloj | La actividad se conserva localmente. |
| Enviando… | Rumb prepara los datos y solicita la entrega. |
| Esperando al móvil | La capa de datos aceptó la actividad. Falta la confirmación del teléfono. |
| Guardado en el móvil | El móvil confirmó la importación. La copia del reloj se conserva. |
| No se pudo enviar | Revisa la conexión y los servicios de Google Play. Puedes pulsar **Reintentar**. |

El enlace requiere un **teléfono Android emparejado**, Google Play Services y las dos aplicaciones con el mismo identificador y certificado de firma. La edición F-Droid del teléfono queda fuera de este enlace. Si la actividad sigue en espera, abre ambas aplicaciones, comprueba el emparejamiento y la firma y vuelve a intentar el envío. El mismo identificador de transferencia se importa una sola vez. Si borraste deliberadamente el entrenamiento del teléfono, repetir el envío de ese identificador tampoco lo restaura.

<table>
<tr>
<td><img src="wear/cruce.png" width="162" alt="Giro a la derecha al llegar a la esquina"></td>
<td><img src="wear/meta.png" width="162" alt="Llegada a la meta con cero kilómetros restantes"></td>
<td><img src="wear/cola.png" width="162" alt="Actividad guardada y en espera del móvil"></td>
<td><img src="wear/confirmada.png" width="162" alt="Actividad de 190 metros ya confirmada por el teléfono"></td>
</tr>
</table>

La transferencia incluye el trazado con pausas, horas y pulsaciones disponibles, actividad, vueltas y totales. El envío de una ruta al reloj omite los tiempos y los datos de sensores personales del archivo. Cada transferencia admite entre 2 y 250.000 puntos y hasta 10.000 vueltas. La importación no solicita una subida a Endurain o WebDAV. Cada dispositivo administra su copia de forma independiente. Un envío ya en cola puede completarse aunque borres la copia local. Consulta la [política de privacidad](../PRIVACY.md) y la [documentación de la capa de datos](https://developer.android.com/training/wearables/data/overview).

## Instala una compilación local

Los dos APK de prueba que se generan en el mismo equipo comparten la firma local. Si ya tienes una instalación firmada por otra clave, Android impedirá actualizarla con estos APK. **Conserva esa instalación y sus datos**. Para una prueba, utiliza dispositivos de desarrollo o genera ambas aplicaciones con la clave de la instalación existente. Usa el APK del reloj únicamente en Wear OS.

Con JDK 17 y el SDK de Android 36, desde la raíz del proyecto puedes compilar e instalar mediante ADB. Sustituye `MOVIL` y `RELOJ` por los identificadores que muestra `adb devices`.

```sh
./gradlew :app:assembleGithubRelease :wear:assembleRelease
adb devices
adb -s MOVIL install -r app/build/outputs/apk/github/release/app-github-release.apk
adb -s RELOJ install -r wear/build/outputs/apk/release/wear-release.apk
```

En una publicación por Google Play, instala ambas ediciones desde la misma aplicación de la tienda. La firma de instalación de Play puede diferir de la del APK de GitHub. Consulta [DEPLOY.md](../DEPLOY.md) antes de publicar y la [guía de emparejamiento de Wear OS](https://developer.android.com/training/wearables/get-started/connect-phone) para preparar las pruebas.

## Verificación

Las capturas proceden de un emulador redondo con GPS y pulso simulados. Las pruebas automáticas cubren, entre otros casos, rutas con pocos puntos, cruces, ida y vuelta, interrupciones, pulsaciones caducadas, pausas, conservación de estadísticas e importaciones repetidas.

```sh
python3 scripts/check_i18n.py
./gradlew :app:testPlayDebugUnitTest :app:testGithubDebugUnitTest :app:testFdroidDebugUnitTest \
  :core:testDebugUnitTest :wearlink:testDebugUnitTest :wear:testDebugUnitTest
./gradlew :app:lintPlayDebug :app:lintGithubDebug :app:lintFdroidDebug \
  :core:lintDebug :wearlink:lintDebug :wear:lintDebug
```

Para las pruebas de integración usa un dispositivo de desarrollo por ejecución. Los dos clientes comparten identificador. Ejecuta `:app:connectedGithubDebugAndroidTest` con el móvil y `:wear:connectedDebugAndroidTest` con el reloj, cada uno por separado. Estas tareas instalan paquetes de prueba. Utiliza emuladores desechables o dispositivos sin datos personales.

### Lista de comprobación en una pareja real

- [ ] Instalar las dos aplicaciones con igual firma, emparejar y abrir ambas. Enviar una ruta del móvil y comprobar que aparece en el reloj.
- [ ] Desconectar el móvil. Personalizar dos deportes, salir de la aplicación y comprobar que los diseños se conservan.
- [ ] Grabar al aire libre, comparar distancia y pulso con una referencia, bajar la muñeca, pausar, marcar una vuelta y probar la corona.
- [ ] Comprobar la voz sin conexión, la vibración, el giro, el desvío y el regreso al trazado. Medir el consumo durante una salida larga.
- [ ] Guardar y enviar sin móvil. Reconectar y comprobar que aparece una sola entrada en **Registradas**, que sus vueltas y totales coinciden y que el reloj muestra **Guardado en el móvil**.
- [ ] Repetir con el envío automático y con el permiso de pulso denegado.

La prueba local de la capa de datos verificó la cola del reloj, la importación y la confirmación por separado. Para enlazar los emuladores se trasladaron los datos de prueba por ADB. La comunicación inalámbrica de extremo a extremo y las mediciones de hardware quedan pendientes de la prueba con una pareja real.
